package draw.app

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import draw.app.data.Drawing
import draw.app.data.Kind
import draw.app.data.Page
import draw.app.data.Place
import draw.app.data.Store
import draw.app.data.Stroke
import draw.app.data.readPage
import draw.app.data.writePage
import draw.app.ui.CanvasView
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Not the Offset of Compose: Kotlin takes no variable number of those
private class Spot(val x: Float, val y: Float)

// Runs the real app without a phone, and saves pictures of it in build/screenshots
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-xhdpi")
class ScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = rule.activity.application as DrawApp
    private val drawing get() = app.drawing

    // What the app does in the background comes back to the main thread, which is this one: it must get its turn
    private fun waitFor(condition: () -> Boolean) {
        rule.waitUntil(20_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
        rule.waitForIdle()
    }

    private fun canvas(): CanvasView {
        fun find(view: View): CanvasView? = when (view) {
            is CanvasView -> view
            is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it)) }
            else -> null
        }
        return find(rule.activity.window.decorView)!!
    }

    private fun touch(action: Int, start: Long, time: Long, vararg fingers: Spot) {
        val properties = Array(fingers.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val places = Array(fingers.size) { MotionEvent.PointerCoords().apply { x = fingers[it].x; y = fingers[it].y; pressure = 1f; size = 1f } }
        val event = MotionEvent.obtain(start, start + time, action, fingers.size, properties, places, 0, 0, 1f, 1f, 0, 0, 0, 0)
        canvas().onTouchEvent(event)
        event.recycle()
    }

    private fun drag(vararg points: Spot) = rule.runOnUiThread {
        val start = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, start, 0, points.first())
        points.drop(1).forEachIndexed { step, point -> touch(MotionEvent.ACTION_MOVE, start, 16L * (step + 1), point) }
        touch(MotionEvent.ACTION_UP, start, 16L * points.size, points.last())
    }

    private val secondDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    private val secondUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    private fun label(text: String) = rule.onNodeWithContentDescription(text)

    private fun picture(): Bitmap {
        rule.waitForIdle()
        lateinit var bitmap: Bitmap
        rule.runOnUiThread {
            val view = WindowInspector.getGlobalWindowViews().last()
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun screenshot(name: String) {
        val folder = File(System.getProperty("screenshots") ?: return).apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun opened() = waitFor { drawing.ready && canvas().width > 0 }

    @Test
    fun `a finger draws and undo takes it back`() {
        opened()
        label("Undo").assertIsNotEnabled()
        drag(Spot(100f, 100f), Spot(200f, 300f), Spot(400f, 350f))
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
        assertEquals(Kind.Pen, drawing.strokes[0].kind)
        // 4 dp on a screen with two pixels for each
        assertEquals(8f, drawing.strokes[0].width, 0.01f)
        screenshot("line")
        label("Undo").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertTrue(drawing.isEmpty)
        label("Redo").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
    }

    @Test
    fun `icons can be seen on the dark bars`() {
        opened()
        val area = label("Menu").fetchSemanticsNode().boundsInRoot
        val bitmap = picture()
        val isBright = (area.left.toInt() until area.right.toInt()).any { x ->
            (area.top.toInt() until area.bottom.toInt()).any { y -> android.graphics.Color.red(bitmap.getPixel(x, y)) > 200 }
        }
        assertTrue(isBright)
    }

    // What is on the canvas, at a place that is counted from its corner
    private fun colorAt(x: Int, y: Int): Int {
        val bitmap = picture()
        val corner = IntArray(2)
        canvas().getLocationInWindow(corner)
        return bitmap.getPixel(corner[0] + x, corner[1] + y)
    }

    // Drawing the canvas is what starts making the picture, and a phone would do that by itself
    private fun settle() {
        rule.waitForIdle()
        val bitmap = Bitmap.createBitmap(canvas().width, canvas().height, Bitmap.Config.ARGB_8888)
        waitFor {
            canvas().draw(Canvas(bitmap))
            canvas().isSettled
        }
    }

    @Test
    fun `lines, undo, the eraser and the background can be seen`() {
        opened()
        val black = android.graphics.Color.BLACK
        val white = android.graphics.Color.WHITE
        val blue = android.graphics.Color.BLUE
        assertEquals(black, colorAt(200, 300))

        // At once, and also when it comes from the picture that is made in the background
        drag(Spot(100f, 300f), Spot(200f, 300f), Spot(400f, 300f))
        assertEquals(white, colorAt(200, 300))
        settle()
        assertEquals(white, colorAt(200, 300))

        label("Undo").performClick()
        settle()
        assertEquals(black, colorAt(200, 300))
        label("Redo").performClick()
        settle()
        assertEquals(white, colorAt(200, 300))

        // The eraser takes the line away and not the background
        rule.runOnUiThread { drawing.changeBackground(blue) }
        label("Eraser").performClick()
        rule.waitForIdle()
        drag(Spot(200f, 200f), Spot(200f, 300f), Spot(200f, 400f))
        assertEquals(blue, colorAt(200, 300))
        assertEquals(white, colorAt(350, 300))
        settle()
        assertEquals(blue, colorAt(200, 300))
        assertEquals(white, colorAt(350, 300))

        // Moved 100 to the right
        rule.runOnUiThread { drawing.place = drawing.place.copy(x = 100f) }
        settle()
        assertEquals(white, colorAt(450, 300))
        assertEquals(blue, colorAt(300, 300))
    }

    @Test
    fun `lines can be seen far zoomed out`() {
        opened()
        fun brightness() = maxOf(android.graphics.Color.red(colorAt(300, 299)), android.graphics.Color.red(colorAt(300, 300)))
        rule.runOnUiThread {
            // A normal line, a hundred screens long: at this zoom it is less than a tenth of a pixel thick
            drawing.add(Stroke(Kind.Pen, android.graphics.Color.WHITE, 8f, floatArrayOf(0f, 30_000f, 70_000f, 30_000f)))
            drawing.place = Place(0.01f, 0f, 0f)
        }
        settle()
        assertTrue(brightness() > 120)
        // What is erased stays away
        rule.runOnUiThread { drawing.add(Stroke(Kind.Eraser, 0, 48f, floatArrayOf(0f, 30_000f, 70_000f, 30_000f))) }
        settle()
        assertTrue(brightness() < 10)
    }

    @Test
    fun `two fingers move and zoom and leave no line`() {
        opened()
        rule.runOnUiThread {
            val start = SystemClock.uptimeMillis()
            val first = Spot(200f, 400f)
            touch(MotionEvent.ACTION_DOWN, start, 0, first)
            touch(secondDown, start, 30, first, Spot(400f, 400f))
            touch(MotionEvent.ACTION_MOVE, start, 60, Spot(100f, 400f), Spot(500f, 400f))
            touch(secondUp, start, 90, Spot(100f, 400f), Spot(500f, 400f))
            // The finger that is left doesn't draw
            touch(MotionEvent.ACTION_MOVE, start, 120, Spot(150f, 600f))
            touch(MotionEvent.ACTION_UP, start, 150, Spot(150f, 600f))
        }
        rule.waitForIdle()
        assertTrue(drawing.strokes.isEmpty())
        assertEquals(2f, drawing.place.scale, 0.01f)
        // The middle between the fingers did not move
        assertEquals(300f, drawing.place.canvasX(300f), 0.5f)
        // Zoomed in, a line gets finer on the canvas
        drag(Spot(100f, 100f), Spot(300f, 300f))
        assertEquals(4f, drawing.strokes.single().width, 0.01f)
    }

    private fun tap(fingers: Int, moved: Float = 0f, time: Long = 120) = rule.runOnUiThread {
        val start = SystemClock.uptimeMillis()
        val spots = Array(fingers) { Spot(200f + 150 * it, 400f) }
        touch(MotionEvent.ACTION_DOWN, start, 0, spots[0])
        for (at in 1 until fingers) {
            touch(MotionEvent.ACTION_POINTER_DOWN or (at shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), start, 10L * at, *spots.copyOf(at + 1).requireNoNulls())
        }
        val after = Array(fingers) { Spot(spots[it].x + moved, 400f) }
        touch(MotionEvent.ACTION_MOVE, start, time - 40, *after)
        for (at in fingers - 1 downTo 1) {
            touch(MotionEvent.ACTION_POINTER_UP or (at shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), start, time - at, *after.copyOf(at + 1).requireNoNulls())
        }
        touch(MotionEvent.ACTION_UP, start, time, after[0])
    }

    @Test
    fun `a tap with two fingers undoes and with three redoes`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        drag(Spot(100f, 300f), Spot(300f, 100f))
        // Fingers that shake a little are still a tap, and move nothing
        tap(2, moved = 3f)
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
        assertEquals(Place(), drawing.place)
        tap(3)
        rule.waitForIdle()
        assertEquals(2, drawing.strokes.size)
        // Too long, and too far
        tap(2, time = 900)
        rule.waitForIdle()
        assertEquals(2, drawing.strokes.size)
        tap(2, moved = 100f)
        rule.waitForIdle()
        assertEquals(2, drawing.strokes.size)
        assertEquals(100f, drawing.place.x, 1f)
    }

    private val thirdDown = MotionEvent.ACTION_POINTER_DOWN or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    private val thirdUp = MotionEvent.ACTION_POINTER_UP or (2 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    @Test
    fun `three fingers redo also when they are slow and uneven`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        drag(Spot(100f, 300f), Spot(300f, 100f))
        rule.runOnUiThread { drawing.undo() }
        val a = Spot(200f, 500f)
        val b = Spot(350f, 450f)
        val c = Spot(500f, 480f)
        val moved = Spot(520f, 490f)
        // One after the other, and one of them slides a little
        rule.runOnUiThread {
            val start = SystemClock.uptimeMillis()
            touch(MotionEvent.ACTION_DOWN, start, 0, a)
            touch(secondDown, start, 140, a, b)
            touch(thirdDown, start, 280, a, b, c)
            touch(MotionEvent.ACTION_MOVE, start, 400, a, b, moved)
            touch(thirdUp, start, 520, a, b, moved)
            touch(secondUp, start, 560, a, b)
            touch(MotionEvent.ACTION_UP, start, 600, a)
        }
        rule.waitForIdle()
        assertEquals(2, drawing.strokes.size)
        assertEquals(Place(), drawing.place)

        // The second one is up before the third comes: that is not a tap with two
        rule.runOnUiThread {
            drawing.undo()
            val start = SystemClock.uptimeMillis()
            touch(MotionEvent.ACTION_DOWN, start, 0, a)
            touch(secondDown, start, 40, a, b)
            touch(secondUp, start, 110, a, b)
            touch(secondDown, start, 130, a, c)
            touch(secondUp, start, 220, a, c)
            touch(MotionEvent.ACTION_UP, start, 240, a)
        }
        rule.waitForIdle()
        assertEquals(2, drawing.strokes.size)
    }

    @Test
    fun `the message about undo has a button to redo`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        tap(2)
        rule.waitForIdle()
        assertTrue(drawing.isEmpty)
        screenshot("undone")
        rule.onNodeWithText("Redo").performClick()
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
    }

    @Test
    fun `two changes while the picture is made are both seen`() {
        opened()
        val lines = List(4) { Stroke(Kind.Line, -1, 8f, floatArrayOf(100f, 200f + 100 * it, 600f, 200f + 100 * it)) }
        rule.runOnUiThread { lines.forEach(drawing::add) }
        settle()
        rule.runOnUiThread {
            drawing.remove(setOf(lines[1]))
            // This starts making the picture, and it can only end when this thread is free again
            canvas().draw(Canvas(Bitmap.createBitmap(canvas().width, canvas().height, Bitmap.Config.ARGB_8888)))
            drawing.undo()
            drawing.remove(setOf(lines[2]))
        }
        settle()
        assertEquals(android.graphics.Color.WHITE, colorAt(300, 300))
        assertEquals(android.graphics.Color.BLACK, colorAt(300, 400))
    }

    // A line with a rest of the finger before it ends
    private fun dragAndHold(rest: Long, vararg points: Spot, end: Spot) {
        val start = SystemClock.uptimeMillis()
        rule.runOnUiThread {
            touch(MotionEvent.ACTION_DOWN, start, 0, points.first())
            points.drop(1).forEachIndexed { step, point -> touch(MotionEvent.ACTION_MOVE, start, 16L * (step + 1), point) }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(rest))
        rule.runOnUiThread {
            touch(MotionEvent.ACTION_MOVE, start, rest + 200, end)
            touch(MotionEvent.ACTION_UP, start, rest + 210, end)
        }
    }

    @Test
    fun `a line becomes straight when the finger rests at its end`() {
        opened()
        dragAndHold(700, Spot(100f, 300f), Spot(200f, 310f), Spot(300f, 295f), Spot(500f, 300f), end = Spot(500f, 400f))
        val straight = drawing.strokes.single()
        assertEquals(Kind.Line, straight.kind)
        // The end still follows the finger
        assertEquals(listOf(100f, 300f, 500f, 400f), straight.points.toList())
        // Not after a short rest, and not a curve
        dragAndHold(200, Spot(100f, 300f), Spot(200f, 310f), Spot(500f, 300f), end = Spot(500f, 302f))
        assertEquals(Kind.Pen, drawing.strokes.last().kind)
        dragAndHold(700, Spot(100f, 300f), Spot(300f, 600f), Spot(500f, 300f), end = Spot(500f, 302f))
        assertEquals(Kind.Pen, drawing.strokes.last().kind)
        assertEquals(3, drawing.strokes.size)
    }

    @Test
    fun `full screen hides the bars and the corner brings them back`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        rule.waitForIdle()
        val before = canvas()
        label("Full screen").performClick()
        rule.waitForIdle()
        label("Menu").assertDoesNotExist()
        label("Pen").assertDoesNotExist()
        assertTrue(before === canvas())
        screenshot("full")
        label("Show the bars").performClick()
        rule.waitForIdle()
        label("Menu").assertExists()
        label("Pen").assertExists()
        assertEquals(1, drawing.strokes.size)
    }

    private fun waitForDisk(strokes: Int, hasLast: Boolean) {
        val file = File(app.filesDir, "drawing")
        waitFor {
            var last = 0
            val page = runCatching { readPage(file.inputStream(), file.length()) { last = it } }.getOrNull()
            page?.strokes?.size == strokes && (last != 0) == hasLast && lastFiles().size == if (hasLast) 1 else 0
        }
    }

    // What the app finds when it starts again. From copies: the app itself may still be writing.
    private fun startedAgain(): Drawing {
        val copies = File(app.cacheDir, "copies").apply { deleteRecursively() }
        app.filesDir.copyRecursively(copies)
        val again = Drawing()
        Store(File(copies, "drawing"), again, app.scope).start()
        waitFor { again.ready }
        return again
    }

    private fun lastFiles() = app.filesDir.list().orEmpty().filter { "-last-" in it }

    @Test
    fun `the last drawing is there after a new start`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        rule.waitForIdle()
        label("Menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Bring back last drawing").assertDoesNotExist()
        rule.onNodeWithText("New drawing").performClick()
        rule.waitForIdle()
        drag(Spot(100f, 100f), Spot(300f, 100f))
        drag(Spot(100f, 200f), Spot(300f, 200f))
        waitForDisk(2, hasLast = true)
        val first = startedAgain()
        assertEquals(2, first.strokes.size)
        assertEquals(1, first.last!!.strokes.size)

        label("Menu").performClick()
        rule.waitForIdle()
        screenshot("menu-last")
        rule.onNodeWithText("Bring back last drawing").performClick()
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
        waitForDisk(1, hasLast = true)
        val second = startedAgain()
        assertEquals(1, second.strokes.size)
        assertEquals(2, second.last!!.strokes.size)

        rule.runOnUiThread { repeat(4) { drawing.undo() } }
        waitForDisk(1, hasLast = false)
        assertNull(startedAgain().last)
    }

    @Test
    fun `the last drawing survives a drawing that can't be read`() {
        opened()
        val folder = File(app.cacheDir, "broken").apply { deleteRecursively(); mkdirs() }
        File(folder, "drawing").writeText("broken")
        File(folder, "drawing-last-3").outputStream().use {
            writePage(it, Page(listOf(Stroke(Kind.Pen, -1, 8f, floatArrayOf(1f, 2f, 3f, 4f))), 0, Place()))
        }
        // The app is stopped both times before it writes anything
        repeat(2) {
            val again = Drawing()
            Store(File(folder, "drawing"), again, app.scope).start()
            waitFor { again.ready }
            assertEquals(1, again.last!!.strokes.size)
        }
    }

    @Test
    fun `saving says when everything was erased`() {
        opened()
        drag(Spot(100f, 300f), Spot(300f, 300f))
        rule.runOnUiThread { drawing.add(Stroke(Kind.Eraser, 0, 200f, floatArrayOf(100f, 300f, 300f, 300f))) }
        rule.waitForIdle()
        for (entry in listOf("Picture", "SVG", "Drawing")) {
            label("Menu").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Save").performClick()
            rule.waitForIdle()
            rule.onNodeWithText(entry).performClick()
            waitFor { rule.onAllNodesWithText("There is nothing to save").fetchSemanticsNodes().isNotEmpty() }
            rule.runOnUiThread { drawing.place = Place() }
            // Goes away with the next line
            drag(Spot(600f, 600f), Spot(601f, 600f))
            rule.runOnUiThread { drawing.undo() }
            waitFor { rule.onAllNodesWithText("There is nothing to save").fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test
    fun `save asks what, and android asks where`() {
        opened()
        drag(Spot(100f, 300f), Spot(300f, 350f))
        rule.waitForIdle()
        for ((entry, ending) in listOf("SVG" to ".svg", "Drawing" to ".draw")) {
            label("Menu").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Save").performClick()
            rule.waitForIdle()
            if (entry == "SVG") screenshot("save")
            rule.onNodeWithText(entry).performClick()
            lateinit var asked: Intent
            waitFor {
                val next = shadowOf(rule.activity).nextStartedActivityForResult
                if (next != null) asked = next.intent
                next != null
            }
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.action)
            assertTrue(asked.getStringExtra(Intent.EXTRA_TITLE)!!.endsWith(ending))
            rule.runOnUiThread { shadowOf(rule.activity).receiveResult(asked, Activity.RESULT_CANCELED, null) }
        }
    }

    private fun openFile(bytes: ByteArray) {
        label("Menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Open drawing").performClick()
        rule.waitForIdle()
        val asked = shadowOf(rule.activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.action)
        val file = Uri.parse("content://draw.test/file")
        shadowOf(app.contentResolver).registerInputStream(file, bytes.inputStream())
        rule.runOnUiThread { shadowOf(rule.activity).receiveResult(asked, Activity.RESULT_OK, Intent().setData(file)) }
    }

    @Test
    fun `a saved drawing can be opened`() {
        opened()
        drag(Spot(100f, 300f), Spot(300f, 350f))
        rule.waitForIdle()
        openFile("not a drawing at all".toByteArray())
        waitFor { rule.onAllNodesWithText("This file could not be opened", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, drawing.strokes.size)

        val strokes = List(2) { Stroke(Kind.FilledCircle, -1, 8f, floatArrayOf(5000f, 5000f, 5100f, 5100f)) }
        openFile(ByteArrayOutputStream().also { writePage(it, Page(strokes, android.graphics.Color.BLUE, Place())) }.toByteArray())
        waitFor { drawing.strokes.size == 2 }
        assertEquals(android.graphics.Color.BLUE, drawing.background)
        assertEquals(1, drawing.last!!.strokes.size)
        // All of it is on the screen
        assertEquals(android.graphics.Color.WHITE, colorAt(canvas().width / 2, canvas().height / 2))
        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
        assertEquals(android.graphics.Color.BLACK, drawing.background)
    }

    @Test
    fun `the eraser can take whole lines`() {
        opened()
        drag(Spot(100f, 300f), Spot(300f, 300f), Spot(600f, 300f))
        drag(Spot(100f, 500f), Spot(300f, 500f), Spot(600f, 500f))
        drag(Spot(100f, 700f), Spot(300f, 700f), Spot(600f, 700f))
        settle()
        label("Eraser").performClick()
        rule.waitForIdle()
        label("Eraser").performClick()
        rule.waitForIdle()
        screenshot("eraser")
        rule.onNodeWithText("Erase whole lines").performClick()
        rule.waitForIdle()
        assertTrue(app.settings.wholeLines)

        // So quick that no point is on the lines
        drag(Spot(200f, 200f), Spot(200f, 600f))
        assertEquals(1, drawing.strokes.size)
        settle()
        assertEquals(android.graphics.Color.BLACK, colorAt(500, 300))
        assertEquals(android.graphics.Color.WHITE, colorAt(500, 700))
        rule.runOnUiThread { drawing.undo() }
        settle()
        assertEquals(3, drawing.strokes.size)
        assertEquals(android.graphics.Color.WHITE, colorAt(500, 300))

        // A tap takes one, and a tap beside it does nothing
        drag(Spot(400f, 500f))
        assertEquals(2, drawing.strokes.size)
        drag(Spot(400f, 600f))
        assertEquals(2, drawing.strokes.size)

        // Two fingers that zoom take nothing
        rule.runOnUiThread {
            val start = SystemClock.uptimeMillis()
            touch(MotionEvent.ACTION_DOWN, start, 0, Spot(300f, 680f))
            touch(MotionEvent.ACTION_MOVE, start, 50, Spot(300f, 720f))
            touch(secondDown, start, 100, Spot(300f, 720f), Spot(500f, 900f))
            touch(secondUp, start, 400, Spot(300f, 720f), Spot(500f, 900f))
            touch(MotionEvent.ACTION_UP, start, 420, Spot(300f, 720f))
        }
        assertEquals(2, drawing.strokes.size)
    }

    @Test
    fun `the grid is on the screen and moves with the drawing`() {
        opened()
        val black = android.graphics.Color.BLACK
        assertEquals(black, colorAt(64, 100))
        rule.runOnUiThread { app.settings.grid = true }
        rule.waitForIdle()
        // Every 32 dp
        assertTrue(colorAt(64, 100) != black)
        assertTrue(colorAt(100, 128) != black)
        assertEquals(black, colorAt(100, 100))
        rule.runOnUiThread { drawing.place = Place(1f, 10f, 0f) }
        assertEquals(black, colorAt(64, 100))
        assertTrue(colorAt(74, 100) != black)
        drag(Spot(100f, 300f), Spot(300f, 350f), Spot(600f, 300f))
        screenshot("grid")
    }

    @Test
    fun `a hand that touches later does not end the line`() {
        opened()
        rule.runOnUiThread {
            val start = SystemClock.uptimeMillis()
            touch(MotionEvent.ACTION_DOWN, start, 0, Spot(100f, 100f))
            touch(MotionEvent.ACTION_MOVE, start, 400, Spot(300f, 100f))
            touch(secondDown, start, 420, Spot(300f, 100f), Spot(600f, 900f))
            touch(MotionEvent.ACTION_MOVE, start, 440, Spot(400f, 100f), Spot(600f, 900f))
            touch(secondUp, start, 460, Spot(400f, 100f), Spot(600f, 900f))
            touch(MotionEvent.ACTION_UP, start, 480, Spot(400f, 100f))
        }
        assertEquals(400f, drawing.strokes.single().bounds.right, 5f)
        assertEquals(1f, drawing.place.scale, 0f)
    }

    @Test
    fun `shapes are chosen from the menu`() {
        opened()
        label("Shape, Line").performClick()
        rule.waitForIdle()
        screenshot("shapes")
        rule.onNodeWithText("Rectangle").performClick()
        rule.waitForIdle()
        label("Shape, Rectangle").assertIsSelected()
        // A tap is not a shape
        drag(Spot(100f, 100f), Spot(102f, 101f))
        assertTrue(drawing.isEmpty)
        drag(Spot(100f, 100f), Spot(300f, 250f), Spot(500f, 300f))
        assertEquals(Kind.Rectangle, drawing.strokes.single().kind)
        assertEquals(4, drawing.strokes.single().points.size)
    }

    @Test
    fun `a new drawing can be taken back`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        rule.waitForIdle()
        label("Menu").performClick()
        rule.waitForIdle()
        screenshot("menu")
        rule.onNodeWithText("New drawing").performClick()
        rule.waitForIdle()
        assertTrue(drawing.isEmpty)
        screenshot("new")
        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()
        assertEquals(1, drawing.strokes.size)
    }

    @Test
    fun `colors and thickness open above the tools`() {
        opened()
        label("Color").performClick()
        label("Red").performClick()
        rule.waitForIdle()
        assertEquals(0xFFE53935.toInt(), app.settings.color)
        label("Your own color").performClick()
        rule.waitForIdle()
        screenshot("colors")
        label("Thickness").performClick()
        rule.waitForIdle()
        screenshot("thickness")
        // Drawing closes it, with the color that was chosen
        drag(Spot(100f, 100f), Spot(300f, 300f))
        rule.waitForIdle()
        assertEquals(app.settings.ownColor, drawing.strokes.single().color)
        rule.onNodeWithContentDescription("Red").assertDoesNotExist()
    }

    @Test
    fun `a line in the color of the new background stays readable`() {
        opened()
        label("Menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Background color").performClick()
        rule.waitForIdle()
        label("White").performClick()
        rule.waitForIdle()
        assertEquals(android.graphics.Color.WHITE, drawing.background)
        assertEquals(android.graphics.Color.BLACK, app.settings.color)
        screenshot("background")
    }

    @Test
    fun `the drawing is on disk right after a line`() {
        opened()
        drag(Spot(100f, 100f), Spot(300f, 300f))
        val file = File(app.filesDir, "drawing")
        waitFor { file.exists() && file.length() > 0 && runCatching { readPage(file.inputStream(), file.length()) }.getOrNull()?.strokes?.size == 1 }
    }

    @Test
    fun `about opens the newest release and the source`() {
        opened()
        label("Menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle()
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        rule.onNodeWithText("Running version $version. Tap to see the latest release.").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("https://github.com/t0ma5/Draw/releases/latest", shadowOf(rule.activity).nextStartedActivity.dataString)
        rule.onNodeWithText("Source code on GitHub").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("https://github.com/t0ma5/Draw", shadowOf(rule.activity).nextStartedActivity.dataString)
    }

    @Test
    fun `settings in light and dark`() {
        opened()
        label("Menu").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Settings").performClick()
        rule.waitForIdle()
        screenshot("settings")
        rule.onNodeWithText("Light theme").performClick()
        rule.waitForIdle()
        assertTrue(app.settings.light)
        screenshot("settings-light")
        label("Back").performClick()
        rule.waitForIdle()
        screenshot("light")
        // The canvas stays black
        assertEquals(android.graphics.Color.BLACK, drawing.background)
    }
}
