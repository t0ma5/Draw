package draw.app.data

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Lines snap when they are less than three degrees off: this is the tangent
private const val SNAP = 0.0524f

// The file with the drawing keeps the place in this list: add new ones only at the end
enum class Kind { Pen, Eraser, Line, Arrow, Rectangle, Circle, FilledRectangle, FilledCircle }

val Kind.isShape get() = this != Kind.Pen && this != Kind.Eraser
val Kind.isRectangle get() = this == Kind.Rectangle || this == Kind.FilledRectangle
val Kind.isCircle get() = this == Kind.Circle || this == Kind.FilledCircle

// They have the line around them too, so they are as large as the ones that are not filled
val Kind.isFilled get() = this == Kind.FilledRectangle || this == Kind.FilledCircle

// One line or shape. It never changes, so other threads may read it.
// points: x and y in turn. A shape has two of them, where the finger came down and where it left.
class Stroke(val kind: Kind, val color: Int, val width: Float, val points: FloatArray) {
    val path: Path by lazy { if (kind.isShape) shapePath(kind, width, points) else linePath(points) }

    val bounds: RectF by lazy {
        RectF().also {
            @Suppress("DEPRECATION")
            path.computeBounds(it, true)
            it.inset(-width / 2, -width / 2)
        }
    }
}

// The one under the finger
class LiveStroke(val kind: Kind, val color: Int, val width: Float, x: Float, y: Float) {
    private var values = FloatArray(256)
    private var size = 2

    // Up to the middle between the last two points. The rest follows when the next point is known.
    private val line = Path()
    private val shown = Path()

    init {
        values[0] = x
        values[1] = y
        line.moveTo(x, y)
    }

    fun add(x: Float, y: Float) {
        if (kind.isShape) {
            values[2] = x
            values[3] = y
            if (kind.isRectangle || kind.isCircle) evenSides() else snap()
            size = 4
            return
        }
        if (size == values.size) values = values.copyOf(size * 2)
        values[size] = x
        values[size + 1] = y
        line.follow(values, size)
        size += 2
    }

    fun path(): Path {
        if (kind.isShape) return if (size < 4) shown else shapePath(kind, width, values)
        shown.set(line)
        shown.lineTo(values[size - 2], values[size - 1])
        return shown
    }

    // null: a shape that was never pulled open
    fun finished(): Stroke? = if (kind.isShape && size < 4) null else Stroke(kind, color, width, values.copyOf(size))

    // The straight line that was meant, or null: it is too short for that (least), or too far from straight
    fun straightened(least: Float): LiveStroke? {
        if (kind != Kind.Pen || size < 4) return null
        val endX = values[size - 2]
        val endY = values[size - 1]
        val across = endX - values[0]
        val down = endY - values[1]
        val length = hypot(across, down)
        if (length < least) return null
        for (at in 2 until size - 2 step 2) {
            val x = values[at] - values[0]
            val y = values[at + 1] - values[1]
            // The nearest place on the straight line
            val part = ((x * across + y * down) / (length * length)).coerceIn(0f, 1f)
            if (hypot(x - across * part, y - down * part) > length * 0.08f) return null
        }
        return LiveStroke(Kind.Line, color, width, values[0], values[1]).also { it.add(endX, endY) }
    }

    // Almost level, upright or halfway between becomes exactly that
    private fun snap() {
        val across = values[2] - values[0]
        val down = values[3] - values[1]
        val wide = abs(across)
        val high = abs(down)
        if (high <= wide * SNAP) {
            values[3] = values[1]
        } else if (wide <= high * SNAP) {
            values[2] = values[0]
        } else if (abs(wide - high) <= (wide + high) * SNAP) {
            val both = (wide + high) / 2
            values[2] = values[0] + if (across < 0) -both else both
            values[3] = values[1] + if (down < 0) -both else both
        }
    }

    // Almost a square or a circle becomes one: by hand nobody hits it exactly
    private fun evenSides() {
        val across = values[2] - values[0]
        val down = values[3] - values[1]
        val longest = max(abs(across), abs(down))
        if (abs(abs(across) - abs(down)) > longest * 0.06f) return
        values[2] = values[0] + if (across < 0) -longest else longest
        values[3] = values[1] + if (down < 0) -longest else longest
    }
}

// Curves through the middles between the points: no corners where the finger was fast
private fun Path.follow(points: FloatArray, at: Int) {
    val fromX = points[at - 2]
    val fromY = points[at - 1]
    val middleX = (fromX + points[at]) / 2
    val middleY = (fromY + points[at + 1]) / 2
    if (at == 2) lineTo(middleX, middleY) else quadTo(fromX, fromY, middleX, middleY)
}

private fun linePath(points: FloatArray) = Path().apply {
    moveTo(points[0], points[1])
    for (at in 2 until points.size step 2) follow(points, at)
    // With only one point this makes a dot, because the ends are round
    lineTo(points[points.size - 2], points[points.size - 1])
}

// The two loose ends of the head: x and y in turn
fun arrowHead(points: FloatArray, width: Float): FloatArray {
    val (x, y, endX, endY) = points
    val head = min(width * 5, hypot(endX - x, endY - y) / 2)
    val angle = atan2(endY - y, endX - x)
    val open = (PI / 6).toFloat()
    return floatArrayOf(
        endX - head * cos(angle - open), endY - head * sin(angle - open),
        endX - head * cos(angle + open), endY - head * sin(angle + open),
    )
}

private fun shapePath(kind: Kind, width: Float, points: FloatArray) = Path().apply {
    val (x, y, endX, endY) = points
    when (kind) {
        Kind.Rectangle, Kind.FilledRectangle -> addRect(min(x, endX), min(y, endY), max(x, endX), max(y, endY), Path.Direction.CW)
        Kind.Circle, Kind.FilledCircle -> addOval(min(x, endX), min(y, endY), max(x, endX), max(y, endY), Path.Direction.CW)
        else -> {
            moveTo(x, y)
            lineTo(endX, endY)
            if (kind == Kind.Arrow) {
                val head = arrowHead(points, width)
                moveTo(head[0], head[1])
                lineTo(endX, endY)
                lineTo(head[2], head[3])
            }
        }
    }
}

// Each thread needs its own
class Brush {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // No line is drawn thinner than this. For the screen: far zoomed out, lines would fade away.
    // The eraser is twice that, or an erased line would leave a gray trace at its soft edges.
    var thinnest = 0f
    var widensEraser = true

    // The eraser takes away what is there, so the canvas must not have the background on it yet
    fun draw(canvas: Canvas, path: Path, kind: Kind, color: Int, width: Float) {
        paint.style = if (kind.isFilled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = max(width, if (kind != Kind.Eraser) thinnest else if (widensEraser) thinnest * 2 else 0f)
        paint.blendMode = if (kind == Kind.Eraser) BlendMode.CLEAR else null
        canvas.drawPath(path, paint)
    }

    fun draw(canvas: Canvas, stroke: Stroke) = draw(canvas, stroke.path, stroke.kind, stroke.color, stroke.width)
}

// null: nothing was drawn
fun inkBounds(strokes: List<Stroke>): RectF? {
    var all: RectF? = null
    for (stroke in strokes) {
        if (stroke.kind == Kind.Eraser) continue
        val area = all
        if (area == null) all = RectF(stroke.bounds) else area.union(stroke.bounds)
    }
    return all
}

fun thinnest(strokes: List<Stroke>): Float? = strokes.filter { it.kind != Kind.Eraser }.minOfOrNull { it.width }
