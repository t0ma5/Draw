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

// Everything about one drawing that is kept on disk
class Page(val strokes: List<Stroke>, val background: Int, val place: Place) {
    val isEmpty get() = strokes.none { it.kind != Kind.Eraser }
}

// The drawing on the canvas, and the one before it
private class Pages(val now: Page, val last: Page?)

private sealed interface Step {
    class Add(val stroke: Stroke) : Step
    class Remove(val before: List<Stroke>, val after: List<Stroke>) : Step
    class Switch(val before: Pages, val after: Pages) : Step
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

    // The one that was there before "New drawing". Only one is kept.
    var last by mutableStateOf<Page?>(null)
        private set

    private val done = mutableStateListOf<Step>()
    private val undone = mutableStateListOf<Step>()

    // Something that must be kept
    var onChange: () -> Unit = {}

    val canUndo get() = done.isNotEmpty()
    val canRedo get() = undone.isNotEmpty()
    val isEmpty get() = strokes.none { it.kind != Kind.Eraser }

    fun page() = Page(strokes, background, place)

    fun open(page: Page?, last: Page? = null) {
        if (page != null) {
            strokes = page.strokes
            background = page.background
            place = page.place
            done.clear()
            done.addAll(page.strokes.map { Step.Add(it) })
        }
        this.last = last
        ready = true
    }

    fun add(stroke: Stroke) {
        strokes = strokes + stroke
        did(Step.Add(stroke))
    }

    // Whole lines, all of them in one step
    fun remove(gone: Set<Stroke>) {
        val after = strokes.filter { it !in gone }
        if (after.size == strokes.size) return
        val step = Step.Remove(strokes, after)
        strokes = after
        did(step)
    }

    // next: from a file, or an empty one with the same background. isBlank: all of it was erased, so it isn't worth the place of the last drawing
    fun startNew(isBlank: Boolean = false, next: Page = Page(emptyList(), background, Place())) {
        val now = page()
        switchTo(Pages(next, if (isBlank || now.isEmpty) last else now))
    }

    // They change places, so the one that was on the canvas isn't lost either
    fun bringBack() {
        val old = last ?: return
        switchTo(Pages(old, page().takeIf { !it.isEmpty }))
    }

    private fun switchTo(after: Pages) {
        val step = Step.Switch(Pages(page(), last), after)
        show(after)
        did(step)
    }

    private fun show(pages: Pages) {
        strokes = pages.now.strokes
        background = pages.now.background
        place = pages.now.place
        last = pages.last
    }

    fun changeBackground(color: Int) {
        if (color == background) return
        // A slider gives many colors on its way: they are one step
        val step = done.lastOrNull() as? Step.Background
        if (step != null) done.removeAt(done.lastIndex)
        val before = step?.before ?: background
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
            is Step.Remove -> strokes = step.before
            is Step.Switch -> show(step.before)
            is Step.Background -> background = step.before
        }
        undone.add(step)
        onChange()
    }

    fun redo() {
        val step = undone.removeLastOrNull() ?: return
        when (step) {
            is Step.Add -> strokes = strokes + step.stroke
            is Step.Remove -> strokes = step.after
            is Step.Switch -> show(step.after)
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
        if (!scale.isFinite() || scale <= 0f) return
        place = Place(scale, width / 2f - area.centerX() * scale, height / 2f - area.centerY() * scale)
    }

    private fun did(step: Step) {
        done.add(step)
        undone.clear()
        onChange()
    }
}
