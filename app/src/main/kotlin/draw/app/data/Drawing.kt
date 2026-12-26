package draw.app.data

import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.max
import kotlin.math.min

// 200 screens beside each other. Much farther out, numbers of this size are too coarse for clean lines at the largest zoom.
private const val SMALLEST = 0.005f
private const val LARGEST = 20f

// The canvas has no edges. What part of it is on the screen: on the screen = on the canvas * scale + x
data class Place(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    fun canvasX(screenX: Float) = (screenX - x) / scale
    fun canvasY(screenY: Float) = (screenY - y) / scale

    // What was under "from" is under "to" afterwards
    fun moved(zoom: Float, fromX: Float, fromY: Float, toX: Float, toY: Float): Place {
        // "Show all" may go beyond the limits. From there fingers can only go back.
        val new = (scale * zoom).coerceIn(min(SMALLEST, scale), max(LARGEST, scale))
        return Place(new, toX - canvasX(fromX) * new, toY - canvasY(fromY) * new)
    }
}

// Everything that is kept on disk
class Page(val strokes: List<Stroke>, val background: Int, val place: Place)

private sealed interface Step {
    class Add(val stroke: Stroke) : Step
    class New(val strokes: List<Stroke>, val place: Place) : Step
    class Background(val before: Int, val after: Int) : Step
}

// Used on the main thread only. The lists of strokes are never changed, only replaced, so other threads may read them.
class Drawing {
    var ready by mutableStateOf(false)
        private set
    var strokes by mutableStateOf<List<Stroke>>(emptyList())
        private set
    var background by mutableIntStateOf(Color.BLACK)
        private set
    var place by mutableStateOf(Place())

    private val done = mutableStateListOf<Step>()
    private val undone = mutableStateListOf<Step>()

    // Something that must be kept
    var onChange: () -> Unit = {}

    val canUndo get() = done.isNotEmpty()
    val canRedo get() = undone.isNotEmpty()
    val isEmpty get() = strokes.none { it.kind != Kind.Eraser }

    fun page() = Page(strokes, background, place)

    fun open(page: Page?) {
        if (page != null) {
            strokes = page.strokes
            background = page.background
            place = page.place
            done.clear()
            done.addAll(page.strokes.map { Step.Add(it) })
        }
        ready = true
    }

    fun add(stroke: Stroke) {
        strokes = strokes + stroke
        did(Step.Add(stroke))
    }

    // The background stays
    fun startNew() {
        val step = Step.New(strokes, place)
        strokes = emptyList()
        place = Place()
        did(step)
    }

    fun changeBackground(color: Int) {
        if (color == background) return
        // A slider gives many colors on its way: they are one step
        val last = done.lastOrNull() as? Step.Background
        if (last != null) done.removeAt(done.lastIndex)
        val before = last?.before ?: background
        background = color
        if (before != color) {
            did(Step.Background(before, color))
        } else {
            // Back where it began: nothing to undo
            undone.clear()
            onChange()
        }
    }

    fun undo() {
        val step = done.removeLastOrNull() ?: return
        when (step) {
            is Step.Add -> strokes = strokes.subList(0, strokes.size - 1).toList()
            is Step.New -> {
                strokes = step.strokes
                place = step.place
            }
            is Step.Background -> background = step.before
        }
        undone.add(step)
        onChange()
    }

    fun redo() {
        val step = undone.removeLastOrNull() ?: return
        when (step) {
            is Step.Add -> strokes = strokes + step.stroke
            is Step.New -> {
                strokes = emptyList()
                place = Place()
            }
            is Step.Background -> background = step.after
        }
        done.add(step)
        onChange()
    }

    // fineWidth: a drawing of thin lines comes closer until they are this thick
    fun showAll(width: Int, height: Int, fineWidth: Float) {
        val area = inkBounds(strokes) ?: return
        if (width == 0 || height == 0) return
        val fits = min(width * 0.88f / area.width(), height * 0.88f / area.height())
        val scale = min(fits, max(1f, fineWidth / (thinnest(strokes) ?: fineWidth)))
        place = Place(scale, width / 2f - area.centerX() * scale, height / 2f - area.centerY() * scale)
    }

    private fun did(step: Step) {
        done.add(step)
        undone.clear()
        onChange()
    }
}
