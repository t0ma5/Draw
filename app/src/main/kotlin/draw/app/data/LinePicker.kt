package draw.app.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// A circle made of so many straight pieces is less than half a percent off. For very large ones see onCircle.
private const val PIECES = 48

// Finds whole lines under a finger that erases. What counts is what could be seen when the finger came down: not a part that was
// rubbed out, and not what is under a filled shape, even when that shape goes in the same move.
class LinePicker(val strokes: List<Stroke>) {
    val gone = HashSet<Stroke>()

    // true: there are new ones
    fun touch(x: Float, y: Float, radius: Float): Boolean {
        val before = gone.size
        for ((at, stroke) in strokes.withIndex()) {
            if (stroke.kind == Kind.Eraser || stroke in gone || !stroke.isNear(x, y, radius)) continue
            if (stroke.isTouched(x, y, radius + stroke.width / 2) { toX, toY -> !isHidden(at, toX, toY) }) gone += stroke
        }
        return gone.size > before
    }

    private fun isHidden(at: Int, x: Float, y: Float): Boolean {
        for (later in at + 1 until strokes.size) {
            val stroke = strokes[later]
            if (stroke.kind != Kind.Eraser && !stroke.kind.isFilled) continue
            if (stroke.isNear(x, y, 0f) && stroke.isTouched(x, y, stroke.width / 2) { _, _ -> true }) return true
        }
        return false
    }
}

// Quick, to leave out most of them
private fun Stroke.isNear(x: Float, y: Float, radius: Float) =
    x >= bounds.left - radius && x <= bounds.right + radius && y >= bounds.top - radius && y <= bounds.bottom + radius

// counts: gets the places of the stroke that are close enough, until one of them counts
private inline fun Stroke.isTouched(x: Float, y: Float, reach: Float, counts: (Float, Float) -> Boolean): Boolean {
    if (kind.isFilled && isInside(x, y) && counts(x, y)) return true
    if (kind.isCircle) {
        val near = onCircle(x, y)
        if (near != null && hypot(x - near[0], y - near[1]) <= reach && counts(near[0], near[1])) return true
    }
    for (line in lines()) {
        // A dot has only one point
        for (at in 0 until max(2, line.size - 2) step 2) {
            val to = min(at + 2, line.size - 2)
            val across = line[to] - line[at]
            val down = line[to + 1] - line[at + 1]
            val square = across * across + down * down
            // The nearest place on this piece
            val part = if (square == 0f) 0f else (((x - line[at]) * across + (y - line[at + 1]) * down) / square).coerceIn(0f, 1f)
            val nearX = line[at] + across * part
            val nearY = line[at + 1] + down * part
            if (hypot(x - nearX, y - nearY) <= reach && counts(nearX, nearY)) return true
        }
    }
    return false
}

// Where the way from the middle to this place crosses the line. Exact for a place that is close to the line.
private fun Stroke.onCircle(x: Float, y: Float): FloatArray? {
    val (fromX, fromY, toX, toY) = points
    val wide = (toX - fromX) / 2
    val high = (toY - fromY) / 2
    if (wide == 0f || high == 0f) return null
    val across = x - fromX - wide
    val down = y - fromY - high
    val part = hypot(across / wide, down / high)
    return if (part == 0f) null else floatArrayOf(fromX + wide + across / part, fromY + high + down / part)
}

private fun Stroke.isInside(x: Float, y: Float): Boolean {
    val (fromX, fromY, toX, toY) = points
    if (kind.isRectangle) return x in min(fromX, toX)..max(fromX, toX) && y in min(fromY, toY)..max(fromY, toY)
    val wide = (toX - fromX) / 2
    val high = (toY - fromY) / 2
    if (wide == 0f || high == 0f) return false
    return hypot((x - fromX - wide) / wide, (y - fromY - high) / high) <= 1f
}

// What is drawn, as straight pieces from point to point
private fun Stroke.lines(): List<FloatArray> {
    if (!kind.isShape || kind == Kind.Line) return listOf(points)
    val (x, y, endX, endY) = points
    return when {
        kind == Kind.Arrow -> {
            val head = arrowHead(points, width)
            listOf(points, floatArrayOf(head[0], head[1], endX, endY, head[2], head[3]))
        }
        kind.isRectangle -> listOf(floatArrayOf(x, y, endX, y, endX, endY, x, endY, x, y))
        else -> {
            val round = FloatArray((PIECES + 1) * 2)
            for (at in 0..PIECES) {
                val angle = (2 * PI * at / PIECES).toFloat()
                round[at * 2] = (x + endX) / 2 + (endX - x) / 2 * cos(angle)
                round[at * 2 + 1] = (y + endY) / 2 + (endY - y) / 2 * sin(angle)
            }
            listOf(round)
        }
    }
}
