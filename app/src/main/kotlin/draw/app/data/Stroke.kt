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

// The file with the drawing keeps the place in this list: add new ones only at the end
enum class Kind { Pen, Eraser, Line, Arrow, Rectangle, Circle }

val Kind.isShape get() = this != Kind.Pen && this != Kind.Eraser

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
            if (kind == Kind.Rectangle || kind == Kind.Circle) evenSides()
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

private fun shapePath(kind: Kind, width: Float, points: FloatArray) = Path().apply {
    val (x, y, endX, endY) = points
    when (kind) {
        Kind.Rectangle -> addRect(min(x, endX), min(y, endY), max(x, endX), max(y, endY), Path.Direction.CW)
        Kind.Circle -> addOval(min(x, endX), min(y, endY), max(x, endX), max(y, endY), Path.Direction.CW)
        else -> {
            moveTo(x, y)
            lineTo(endX, endY)
            if (kind == Kind.Arrow) {
                val head = min(width * 5, hypot(endX - x, endY - y) / 2)
                val angle = atan2(endY - y, endX - x)
                val open = (PI / 6).toFloat()
                moveTo(endX - head * cos(angle - open), endY - head * sin(angle - open))
                lineTo(endX, endY)
                lineTo(endX - head * cos(angle + open), endY - head * sin(angle + open))
            }
        }
    }
}

// Each thread needs its own
class Brush {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // No line is drawn thinner than this. For the screen: far zoomed out, lines would fade away.
    // The eraser is twice that, or an erased line would leave a gray trace at its soft edges.
    var thinnest = 0f

    // The eraser takes away what is there, so the canvas must not have the background on it yet
    fun draw(canvas: Canvas, path: Path, kind: Kind, color: Int, width: Float) {
        paint.color = color
        paint.strokeWidth = max(width, if (kind == Kind.Eraser) thinnest * 2 else thinnest)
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
