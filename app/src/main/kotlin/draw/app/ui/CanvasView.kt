package draw.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import draw.app.data.Brush
import draw.app.data.Drawing
import draw.app.data.Kind
import draw.app.data.LiveStroke
import draw.app.data.Place
import draw.app.data.Stroke
import draw.app.data.isShape
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A second finger that comes this soon after the first means moving, not drawing
private const val SECOND_FINGER_TIME = 250L

// Longer is not a tap any more
private const val TAP_TIME = 300L

// The fingers of a tap come down together. Dots drawn quickly with two fingers don't.
private const val TOGETHER_TIME = 120L

// So long the finger rests at the end of a line until it becomes straight
private const val HOLD_TIME = 500L

// In pixels, for lines that were drawn much closer
private const val THINNEST_ON_SCREEN = 1.5f

// So many new strokes can be added to the picture without a pause that is felt
private const val FEW = 8

// The canvas without edges: one finger draws, two move and zoom.
// A View and not a Compose Canvas: it gets the points between two frames, and all of them at once.
@SuppressLint("ViewConstructor")
class CanvasView(context: Context, private val drawing: Drawing, private val scope: CoroutineScope) : View(context) {
    // What the next line is like. thickness: in pixels on the screen
    var kind = Kind.Pen
    var color = 0
    var thickness = 1f
    var onTouch: () -> Unit = {}
    var onDrawn: () -> Unit = {}

    // A short tap with two or three fingers
    var onTap: (Int) -> Unit = {}

    // The finished strokes as a see-through picture. Only what changed since is drawn again for each frame.
    private class Kept(val bitmap: Bitmap, val place: Place, val count: Int, val first: Stroke?, val last: Stroke?) {
        // Strokes are only added and taken away at the end, so the same one at the same place means all before are the same too
        fun isStartOf(strokes: List<Stroke>) = count == 0 || (strokes.size >= count && strokes[count - 1] === last)
    }

    private var kept: Kept? = null
    private var spare: Bitmap? = null
    private var isMaking = false

    // For tests: everything that was drawn is in the picture
    internal val isSettled get() = !isMaking && kept?.count == drawing.strokes.size

    private val brush = Brush()
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val toNow = Matrix()

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        // What was in the middle stays there when the phone is turned
        if (oldWidth > 0 && oldHeight > 0) {
            val place = drawing.place
            drawing.place = place.copy(x = place.x + (width - oldWidth) / 2f, y = place.y + (height - oldHeight) / 2f)
        }
    }

    override fun onDraw(canvas: Canvas) {
        // Compose doesn't cut off what a View draws outside of itself
        canvas.clipRect(0, 0, width, height)
        canvas.drawColor(drawing.background)
        val strokes = drawing.strokes
        val place = drawing.place
        brush.thinnest = THINNEST_ON_SCREEN / place.scale

        var now = kept
        if (now != null && now.place == place && now.isStartOf(strokes) && strokes.size - now.count in 1..FEW) {
            val bitmapCanvas = Canvas(now.bitmap)
            bitmapCanvas.enter(place)
            for (at in now.count until strokes.size) brush.draw(bitmapCanvas, strokes[at])
            now = Kept(now.bitmap, place, strokes.size, strokes.first(), strokes.last())
            kept = now
        }

        val live = live
        // Not after "New drawing" or "Bring back last drawing"
        val isSameDrawing = now != null && now.first === strokes.firstOrNull()
        val added = when {
            // The first picture isn't made yet, or it shows another drawing
            now == null || !isSameDrawing -> strokes
            now.isStartOf(strokes) -> strokes.subList(now.count, strokes.size)
            // After undo: the old picture stays for the moment it takes to make a new one
            else -> emptyList()
        }
        // On a layer of its own the eraser takes away lines and not the background
        val hasEraser = live?.kind == Kind.Eraser || added.any { it.kind == Kind.Eraser }
        val saved = if (hasEraser) canvas.saveLayer(null, null) else canvas.save()
        if (now != null && isSameDrawing) {
            val zoom = place.scale / now.place.scale
            toNow.setScale(zoom, zoom)
            toNow.postTranslate(place.x - now.place.x * zoom, place.y - now.place.y * zoom)
            canvas.drawBitmap(now.bitmap, toNow, smooth)
        }
        canvas.enter(place)
        for (stroke in added) brush.draw(canvas, stroke)
        if (live != null) brush.draw(canvas, live.path(), live.kind, live.color, live.width)
        canvas.restoreToCount(saved)

        val isFresh = now != null && now.place == place && now.count == strokes.size && now.isStartOf(strokes) &&
            now.bitmap.width == width && now.bitmap.height == height
        if (!isFresh) make(strokes, place)
    }

    private fun Canvas.enter(place: Place) {
        translate(place.x, place.y)
        scale(place.scale, place.scale)
    }

    // Draws all strokes away from the main thread. Only onDraw calls it: by then the spare picture is no longer on the screen.
    private fun make(strokes: List<Stroke>, place: Place) {
        if (isMaking || width == 0 || height == 0) return
        isMaking = true
        val target = spare?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { density = Bitmap.DENSITY_NONE }
        spare = null
        scope.launch {
            withContext(Dispatchers.Default) {
                target.eraseColor(0)
                val canvas = Canvas(target)
                val seen = RectF(place.canvasX(0f), place.canvasY(0f), place.canvasX(target.width.toFloat()), place.canvasY(target.height.toFloat()))
                canvas.enter(place)
                val brush = Brush().apply { thinnest = THINNEST_ON_SCREEN / place.scale }
                for (stroke in strokes) {
                    if (RectF.intersects(seen, stroke.bounds)) brush.draw(canvas, stroke)
                }
            }
            spare = kept?.bitmap
            kept = Kept(target, place, strokes.size, strokes.firstOrNull(), strokes.lastOrNull())
            isMaking = false
            invalidate()
        }
    }

    // Wait: until all fingers are up, or two are down again
    private enum class Doing { Nothing, Drawing, Moving, Wait }

    private var doing = Doing.Nothing
    private var live: LiveStroke? = null
    private var finger = 0
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpread = 0f

    // Farther than a finger that wanted to stay where it is
    private var isPulled = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    // To tell a tap with several fingers from moving: where each one came down, by its number
    private val downs = SparseArray<PointF>()
    private var isTap = false
    private var mostFingers = 0
    private var placeBefore = Place()

    // Where the finger rests, to make the line straight
    private var restX = 0f
    private var restY = 0f
    private val shortest = 48 * resources.displayMetrics.density
    private val straighten = Runnable {
        val straight = live?.straightened(shortest / drawing.place.scale) ?: return@Runnable
        live = straight
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private fun dropLive() {
        live = null
        removeCallbacks(straighten)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        dropLive()
        doing = Doing.Nothing
    }

    private fun watchForTap(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downs.clear()
                downs.put(event.getPointerId(0), PointF(event.x, event.y))
                isTap = drawing.ready
                mostFingers = 1
                placeBefore = drawing.place
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val at = event.actionIndex
                downs.put(event.getPointerId(at), PointF(event.getX(at), event.getY(at)))
                mostFingers = maxOf(mostFingers, event.pointerCount)
                if (event.eventTime - event.downTime > TOGETHER_TIME) isTap = false
            }
        }
        if (event.eventTime - event.downTime > TAP_TIME || event.flags and MotionEvent.FLAG_CANCELED != 0) isTap = false
        for (at in 0 until event.pointerCount) {
            val down = downs.get(event.getPointerId(at)) ?: continue
            if (hypot(event.getX(at) - down.x, event.getY(at) - down.y) > slop) isTap = false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        watchForTap(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onTouch()
                // Not only once for each frame
                requestUnbufferedDispatch(event)
                if (drawing.ready) startDrawing(event) else doing = Doing.Wait
            }

            MotionEvent.ACTION_POINTER_DOWN -> when (doing) {
                Doing.Drawing -> if (!isPulled || event.eventTime - event.downTime < SECOND_FINGER_TIME) {
                    dropLive()
                    startMoving(event)
                }
                // Otherwise it is a hand that rests on the screen
                Doing.Moving, Doing.Wait -> startMoving(event)
                Doing.Nothing -> Unit
            }

            MotionEvent.ACTION_MOVE -> when (doing) {
                Doing.Drawing -> follow(event)
                Doing.Moving -> move(event)
                else -> Unit
            }

            MotionEvent.ACTION_POINTER_UP -> when (doing) {
                Doing.Drawing -> if (event.getPointerId(event.actionIndex) == finger) {
                    finish(event)
                    doing = Doing.Wait
                }
                Doing.Moving -> if (event.pointerCount > 2) startMoving(event, event.actionIndex) else doing = Doing.Wait
                else -> Unit
            }

            MotionEvent.ACTION_UP -> {
                if (doing == Doing.Drawing) {
                    finish(event)
                } else if (isTap && mostFingers in 2..3) {
                    // Fingers are never quite still
                    drawing.place = placeBefore
                    onTap(mostFingers)
                }
                doing = Doing.Nothing
            }

            MotionEvent.ACTION_CANCEL -> {
                dropLive()
                doing = Doing.Nothing
            }
        }
        invalidate()
        return true
    }

    private fun startDrawing(event: MotionEvent) {
        doing = Doing.Drawing
        finger = event.getPointerId(0)
        isPulled = false
        startX = event.x
        startY = event.y
        restX = event.x
        restY = event.y
        lastX = event.x
        lastY = event.y
        val place = drawing.place
        live = LiveStroke(kind, color, thickness / place.scale, place.canvasX(event.x), place.canvasY(event.y))
    }

    private fun follow(event: MotionEvent) {
        val at = event.findPointerIndex(finger)
        if (at < 0) return
        for (past in 0 until event.historySize) addPoint(event.getHistoricalX(at, past), event.getHistoricalY(at, past))
        addPoint(event.getX(at), event.getY(at))
    }

    private fun addPoint(x: Float, y: Float) {
        val live = live ?: return
        if (hypot(x - startX, y - startY) > slop) isPulled = true
        if (hypot(x - restX, y - restY) > slop / 2f) {
            restX = x
            restY = y
            removeCallbacks(straighten)
            if (live.kind == Kind.Pen) postDelayed(straighten, HOLD_TIME)
        }
        // A tap is a dot, never a tiny shape
        if (live.kind.isShape && !isPulled) return
        if (hypot(x - lastX, y - lastY) < 1f) return
        lastX = x
        lastY = y
        val place = drawing.place
        live.add(place.canvasX(x), place.canvasY(y))
    }

    private fun finish(event: MotionEvent) {
        follow(event)
        val stroke = live?.finished()
        dropLive()
        // Android found out that it was the palm of the hand
        if (stroke == null || event.flags and MotionEvent.FLAG_CANCELED != 0) return
        drawing.add(stroke)
        onDrawn()
    }

    // without: the finger that is just leaving
    private fun startMoving(event: MotionEvent, without: Int = -1) {
        doing = Doing.Moving
        lookAtFingers(event, without)
    }

    private fun move(event: MotionEvent) {
        val oldX = lastX
        val oldY = lastY
        val oldSpread = lastSpread
        lookAtFingers(event)
        // Fingers side by side say nothing about zooming
        val zoom = if (oldSpread > slop && lastSpread > slop) lastSpread / oldSpread else 1f
        drawing.place = drawing.place.moved(zoom, oldX, oldY, lastX, lastY)
    }

    // The middle between the fingers, and how far they are from it
    private fun lookAtFingers(event: MotionEvent, without: Int = -1) {
        val fingers = (0 until event.pointerCount).filter { it != without }
        lastX = fingers.sumOf { event.getX(it).toDouble() }.toFloat() / fingers.size
        lastY = fingers.sumOf { event.getY(it).toDouble() }.toFloat() / fingers.size
        lastSpread = fingers.sumOf { hypot(event.getX(it) - lastX, event.getY(it) - lastY).toDouble() }.toFloat() / fingers.size
    }
}
