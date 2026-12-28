package draw.app.data

import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max

// How large other apps show it at first. It is sharp at any size.
private const val SHOWN_SIZE = 1024f

// The drawing as lines and not as dots, so it can be as wide as it wants. background: null = see-through.
// null: there is nothing to see
fun svg(strokes: List<Stroke>, background: Int?): String? {
    val area = seenArea(strokes) ?: return null
    val text = SvgText(area)
    // SVG has no eraser. Lines that were erased later get a mask with the eraser strokes in black.
    val erasers = strokes.withIndex().filter { it.value.kind == Kind.Eraser }
    val names = HashMap<Stroke, String>()
    val shared = StringBuilder()
    val body = StringBuilder()

    var masks = 0
    var group = ArrayList<Stroke>()

    // All strokes between two times of erasing share a mask. One for each stroke would be slow to show.
    fun finishGroup(end: Int) {
        if (group.isEmpty()) return
        val groupErasers = erasers.filter { eraser ->
            eraser.index >= end && group.any { RectF.intersects(it.bounds, eraser.value.bounds) }
        }.map { it.value }
        if (groupErasers.isEmpty()) {
            for (stroke in group) body.append(text.stroke(stroke)).append('\n')
        } else {
            for (eraser in groupErasers) {
                if (eraser in names) continue
                names[eraser] = "e${names.size + 1}"
                shared.append(text.stroke(eraser, "#000000", names[eraser])).append('\n')
            }
            masks++
            val bounds = inkBounds(group) ?: return
            val place = text.box(bounds)
            shared.append("<mask id=\"m$masks\" maskUnits=\"userSpaceOnUse\" $place><rect $place fill=\"#FFFFFF\"/>")
            for (eraser in groupErasers) shared.append("<use xlink:href=\"#${names[eraser]}\"/>")
            shared.append("</mask>\n")
            body.append("<g mask=\"url(#m$masks)\">\n")
            for (stroke in group) body.append(text.stroke(stroke)).append('\n')
            body.append("</g>\n")
        }
        group = ArrayList()
    }

    for ((at, stroke) in strokes.withIndex()) {
        if (stroke.kind == Kind.Eraser) finishGroup(at) else group.add(stroke)
    }
    finishGroup(strokes.size)

    val shrink = SHOWN_SIZE / max(area.width(), area.height())
    return buildString {
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
        append(" width=\"${number(area.width() * shrink)}\" height=\"${number(area.height() * shrink)}\"")
        append(" viewBox=\"0 0 ${number(area.width())} ${number(area.height())}\"")
        append(" fill=\"none\" stroke-linecap=\"round\" stroke-linejoin=\"round\">\n")
        if (shared.isNotEmpty()) append("<defs>\n").append(shared).append("</defs>\n")
        if (background != null) append("<rect width=\"100%\" height=\"100%\" fill=\"${colorText(background)}\"/>\n")
        append(body)
        append("</svg>\n")
    }
}

// Counts from the corner of the picture: far out the numbers would be long
private class SvgText(private val area: RectF) {
    private fun across(value: Float) = number(value - area.left)
    private fun down(value: Float) = number(value - area.top)

    fun box(bounds: RectF) = "x=\"${across(bounds.left)}\" y=\"${down(bounds.top)}\" width=\"${number(bounds.width())}\" height=\"${number(bounds.height())}\""

    fun stroke(stroke: Stroke, color: String = colorText(stroke.color), name: String? = null): String {
        val id = if (name == null) "" else " id=\"$name\""
        val fill = if (stroke.kind.isFilled) "fill=\"$color\" " else ""
        val look = "${fill}stroke=\"$color\" stroke-width=\"${number(stroke.width)}\"/>"
        val points = stroke.points
        // A flat one is only a line, and SVG doesn't show an ellipse without a height
        if (stroke.kind.isCircle && points[0] != points[2] && points[1] != points[3]) {
            val middle = "cx=\"${across((points[0] + points[2]) / 2)}\" cy=\"${down((points[1] + points[3]) / 2)}\""
            return "<ellipse$id $middle rx=\"${number(abs(points[2] - points[0]) / 2)}\" ry=\"${number(abs(points[3] - points[1]) / 2)}\" $look"
        }
        return "<path$id d=\"${way(stroke)}\" $look"
    }

    // The same way as linePath and shapePath in Stroke.kt
    private fun way(stroke: Stroke): String = buildString {
        val points = stroke.points
        append("M").point(points[0], points[1])
        when (stroke.kind) {
            Kind.Pen, Kind.Eraser -> {
                for (at in 2 until points.size step 2) {
                    if (at == 2) append("L") else append("Q").point(points[at - 2], points[at - 1]).append(" ")
                    point((points[at - 2] + points[at]) / 2, (points[at - 1] + points[at + 1]) / 2)
                }
                append("L").point(points[points.size - 2], points[points.size - 1])
            }
            Kind.Rectangle, Kind.FilledRectangle -> {
                append("L").point(points[2], points[1])
                append("L").point(points[2], points[3])
                append("L").point(points[0], points[3])
                append("Z")
            }
            Kind.Line, Kind.Circle, Kind.FilledCircle -> append("L").point(points[2], points[3])
            Kind.Arrow -> {
                append("L").point(points[2], points[3])
                val head = arrowHead(points, stroke.width)
                append("M").point(head[0], head[1])
                append("L").point(points[2], points[3])
                append("L").point(head[2], head[3])
            }
        }
    }

    private fun StringBuilder.point(x: Float, y: Float): StringBuilder = append(across(x)).append(' ').append(down(y))
}

private fun colorText(color: Int) = "#" + (color and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')

// At most three digits after the point, and always a point: not the comma of some languages
private fun number(value: Float): String {
    val rounded = Math.round(value * 1000.0) / 1000.0
    return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
}
