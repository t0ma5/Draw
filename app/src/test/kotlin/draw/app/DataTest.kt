package draw.app

import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import draw.app.data.Drawing
import draw.app.data.Kind
import draw.app.data.LinePicker
import draw.app.data.LiveStroke
import draw.app.data.Page
import draw.app.data.Place
import draw.app.data.Stroke
import draw.app.data.inkBounds
import draw.app.data.picture
import draw.app.data.readPage
import draw.app.data.svg
import draw.app.data.writePage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class DataTest {
    private fun line(vararg points: Float, kind: Kind = Kind.Pen, color: Int = Color.WHITE, width: Float = 10f) =
        Stroke(kind, color, width, points)

    private fun drawing() = Drawing().apply { open(null) }

    @Test
    fun `undo and redo go through lines, a new drawing and the background`() {
        val drawing = drawing()
        val first = line(0f, 0f, 10f, 10f)
        val second = line(5f, 5f, 20f, 20f)
        drawing.add(first)
        drawing.changeBackground(Color.RED)
        drawing.place = Place(2f, 3f, 4f)
        drawing.startNew()
        assertTrue(drawing.isEmpty)
        assertEquals(Color.RED, drawing.background)
        assertEquals(Place(), drawing.place)
        drawing.add(second)

        drawing.undo()
        assertTrue(drawing.isEmpty)
        drawing.undo()
        assertEquals(listOf(first), drawing.strokes)
        assertEquals(Place(2f, 3f, 4f), drawing.place)
        drawing.undo()
        assertEquals(Color.BLACK, drawing.background)
        drawing.undo()
        assertFalse(drawing.canUndo)

        repeat(4) { drawing.redo() }
        assertEquals(listOf(second), drawing.strokes)
        assertEquals(Color.RED, drawing.background)
        assertFalse(drawing.canRedo)
    }

    @Test
    fun `the last drawing and the one on the canvas change places`() {
        val drawing = drawing()
        val first = line(0f, 0f, 10f, 10f)
        val second = line(5f, 5f, 20f, 20f)
        drawing.changeBackground(Color.RED)
        drawing.add(first)
        drawing.place = Place(2f, 3f, 4f)
        assertNull(drawing.last)
        drawing.startNew()
        assertEquals(listOf(first), drawing.last!!.strokes)
        drawing.changeBackground(Color.BLUE)
        drawing.add(second)

        drawing.bringBack()
        assertEquals(listOf(first), drawing.strokes)
        assertEquals(Color.RED, drawing.background)
        assertEquals(Place(2f, 3f, 4f), drawing.place)
        assertEquals(listOf(second), drawing.last!!.strokes)

        drawing.undo()
        assertEquals(listOf(second), drawing.strokes)
        assertEquals(Color.BLUE, drawing.background)
        assertEquals(listOf(first), drawing.last!!.strokes)
        drawing.redo()
        assertEquals(listOf(first), drawing.strokes)

        repeat(4) { drawing.undo() }
        assertEquals(listOf(first), drawing.strokes)
        assertNull(drawing.last)
    }

    @Test
    fun `an empty canvas never takes the place of the last drawing`() {
        val drawing = drawing()
        val first = line(0f, 0f, 10f, 10f)
        drawing.add(first)
        drawing.startNew()
        drawing.add(line(0f, 0f, 10f, 10f, kind = Kind.Eraser))
        drawing.startNew()
        assertEquals(listOf(first), drawing.last!!.strokes)
        drawing.bringBack()
        assertEquals(listOf(first), drawing.strokes)
        assertNull(drawing.last)
    }

    @Test
    fun `a drawing that was erased doesn't take the place of the last one`() {
        val drawing = drawing()
        val first = line(0f, 0f, 10f, 10f)
        drawing.add(first)
        drawing.startNew()
        drawing.add(line(5f, 5f, 20f, 20f))
        drawing.startNew(isBlank = true)
        assertEquals(listOf(first), drawing.last!!.strokes)
    }

    @Test
    fun `many strokes and erasers share few masks`() {
        val strokes = List(100) { at ->
            val y = at * 10f
            if (at % 10 == 9) line(50f, 0f, 50f, y, kind = Kind.Eraser) else line(0f, y, 100f + at, y)
        }
        assertEquals(10, parsed(svg(strokes, null)!!).getElementsByTagName("mask").length)
    }

    @Test
    fun `lines snap when they are almost level, upright or halfway`() {
        fun end(kind: Kind, x: Float, y: Float) =
            LiveStroke(kind, Color.WHITE, 8f, 100f, 100f).also { it.add(100 + x, 100 + y) }.finished()!!.points.drop(2).map { it - 100 }
        assertEquals(listOf(300f, 0f), end(Kind.Line, 300f, 10f))
        assertEquals(listOf(0f, -300f), end(Kind.Arrow, -10f, -300f))
        assertEquals(listOf(-300f, 300f), end(Kind.Line, -310f, 290f))
        // Five degrees off is meant
        assertEquals(listOf(300f, 27f), end(Kind.Line, 300f, 27f))
        assertEquals(listOf(300f, 250f), end(Kind.Arrow, 300f, 250f))
    }

    private fun touched(strokes: List<Stroke>, x: Float, y: Float) =
        LinePicker(strokes).also { it.touch(x, y, 10f) }.gone.map { strokes.indexOf(it) }.sorted()

    @Test
    fun `a whole line is found where it can be seen`() {
        val strokes = listOf(
            line(0f, 0f, 100f, 0f, 200f, 0f),
            line(0f, 100f, 200f, 200f, kind = Kind.Rectangle),
            line(0f, 300f, 200f, 400f, kind = Kind.Circle),
            line(0f, 500f, 200f, 500f, kind = Kind.Arrow),
            line(300f, 300f),
        )
        assertEquals(listOf(0), touched(strokes, 100f, 14f))
        assertEquals(emptyList<Int>(), touched(strokes, 100f, 17f))
        // On the line around a shape and not inside of it
        assertEquals(listOf(1), touched(strokes, 200f, 150f))
        assertEquals(emptyList<Int>(), touched(strokes, 100f, 150f))
        assertEquals(listOf(2), touched(strokes, 100f, 300f))
        assertEquals(emptyList<Int>(), touched(strokes, 100f, 350f))
        assertEquals(emptyList<Int>(), touched(strokes, 3f, 303f))
        // The head of the arrow, and a dot
        assertEquals(listOf(3), touched(strokes, 165f, 520f))
        assertEquals(listOf(4), touched(strokes, 310f, 300f))
    }

    @Test
    fun `a whole line is not found where it is erased or covered`() {
        val strokes = listOf(
            line(0f, 0f, 100f, 0f, 200f, 0f, 300f, 0f, 400f, 0f),
            line(100f, -50f, 100f, 50f, kind = Kind.Eraser, width = 60f),
            line(250f, -50f, 350f, 50f, kind = Kind.FilledRectangle),
            line(300f, -80f, 300f, 80f),
        )
        assertEquals(emptyList<Int>(), touched(strokes, 100f, 0f))
        assertEquals(listOf(0), touched(strokes, 200f, 0f))
        // Inside a filled shape the shape goes, and what is on it, but not what is under it
        assertEquals(listOf(2), touched(strokes, 325f, 0f))
        assertEquals(listOf(2, 3), touched(strokes, 300f, 0f))
        val picker = LinePicker(strokes)
        repeat(3) { picker.touch(325f, 0f, 10f) }
        assertEquals(1, picker.gone.size)
    }

    @Test
    fun `a circle much larger than the screen is found on its line`() {
        val circle = listOf(line(-2000f, -2000f, 2000f, 2000f, kind = Kind.Circle, width = 0.4f))
        // Between two corners of the 48 pieces, and as far inside as they would be
        val angle = Math.PI / 48
        fun at(radius: Double) = LinePicker(circle).touch((radius * Math.cos(angle)).toFloat(), (radius * Math.sin(angle)).toFloat(), 1.2f)
        assertTrue(at(2000.0))
        assertTrue(at(2001.0))
        assertFalse(at(2002.0))
    }

    @Test
    fun `a file with numbers no finger makes is refused`() {
        val far = line(-3e38f, 0f, 3e38f, 0f)
        val bytes = ByteArrayOutputStream().also { writePage(it, Page(listOf(far), Color.BLACK, Place())) }.toByteArray()
        assertThrows(IOException::class.java) { readPage(ByteArrayInputStream(bytes), bytes.size.toLong()) }
        // And one that got in some other way doesn't break the place
        val drawing = drawing()
        drawing.add(far)
        drawing.showAll(1000, 1000, 4f)
        assertEquals(Place(), drawing.place)
    }

    @Test
    fun `whole lines go and come back in one step`() {
        val drawing = drawing()
        val lines = List(3) { line(0f, it * 10f, 10f, it * 10f) }
        lines.forEach(drawing::add)
        drawing.remove(setOf(lines[0], lines[1]))
        assertEquals(listOf(lines[2]), drawing.strokes)
        drawing.undo()
        assertEquals(lines, drawing.strokes)
        drawing.redo()
        assertEquals(listOf(lines[2]), drawing.strokes)
        repeat(4) { drawing.undo() }
        assertTrue(drawing.isEmpty)
        assertFalse(drawing.canUndo)
        // Nothing of it is there any more
        drawing.remove(setOf(lines[0]))
        assertFalse(drawing.canUndo)
    }

    @Test
    fun `filled shapes are filled in pictures, svg and files`() {
        val strokes = listOf(
            line(0f, 0f, 200f, 200f, kind = Kind.FilledRectangle, color = Color.RED),
            line(300f, 0f, 500f, 200f, kind = Kind.FilledCircle, color = Color.BLUE),
        )
        val picture = picture(strokes, null)!!
        val middle = picture.height / 2
        assertEquals(Color.RED, picture.getPixel(picture.width / 4, middle))
        assertEquals(Color.BLUE, picture.getPixel(picture.width * 3 / 4, middle))
        assertEquals(0, picture.getPixel(picture.width / 2, middle))

        val root = parsed(svg(strokes, null)!!)
        assertEquals("#FF0000", root.getElementsByTagName("path").item(0).attributes.getNamedItem("fill").nodeValue)
        assertEquals("#0000FF", root.getElementsByTagName("ellipse").item(0).attributes.getNamedItem("fill").nodeValue)

        val bytes = ByteArrayOutputStream().also { writePage(it, Page(strokes, Color.BLACK, Place())) }.toByteArray()
        assertEquals(listOf(Kind.FilledRectangle, Kind.FilledCircle), readPage(ByteArrayInputStream(bytes), bytes.size.toLong()).strokes.map { it.kind })
    }

    @Test
    fun `an opened drawing makes the one on the canvas the last one`() {
        val drawing = drawing()
        val first = line(0f, 0f, 10f, 10f)
        val opened = line(5f, 5f, 20f, 20f)
        drawing.add(first)
        drawing.startNew(next = Page(listOf(opened), Color.BLUE, Place(2f, 3f, 4f)))
        assertEquals(listOf(opened), drawing.strokes)
        assertEquals(Color.BLUE, drawing.background)
        assertEquals(listOf(first), drawing.last!!.strokes)
        drawing.undo()
        assertEquals(listOf(first), drawing.strokes)
        assertEquals(Color.BLACK, drawing.background)
        assertNull(drawing.last)
    }

    @Test
    fun `a file of the first version can still be read`() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeInt(0x44524157)
            writeInt(1)
            writeInt(Color.BLUE)
            for (value in listOf(2f, 3f, 4f)) writeFloat(value)
            writeInt(1)
            writeByte(0)
            writeInt(Color.WHITE)
            writeFloat(8f)
            writeInt(4)
            for (value in listOf(1f, 2f, 3f, 4f)) writeFloat(value)
        }
        var last = -1
        val page = readPage(ByteArrayInputStream(bytes.toByteArray()), bytes.size().toLong()) { last = it }
        assertEquals(0, last)
        assertEquals(Color.BLUE, page.background)
        assertEquals(Place(2f, 3f, 4f), page.place)
        assertArrayEquals(floatArrayOf(1f, 2f, 3f, 4f), page.strokes.single().points, 0f)
    }

    @Test
    fun `only an almost straight line becomes straight`() {
        fun live(vararg points: Float) = LiveStroke(Kind.Pen, Color.RED, 8f, points[0], points[1]).also {
            for (at in 2 until points.size step 2) it.add(points[at], points[at + 1])
        }
        val straight = live(0f, 0f, 100f, 6f, 200f, -5f, 300f, 0f).straightened(96f)!!.finished()!!
        assertEquals(Kind.Line, straight.kind)
        assertEquals(Color.RED, straight.color)
        assertArrayEquals(floatArrayOf(0f, 0f, 300f, 0f), straight.points, 0f)
        // A bow, a line that comes back, a short one, a dot
        assertNull(live(0f, 0f, 150f, 80f, 300f, 0f).straightened(96f))
        assertNull(live(0f, 0f, 400f, 0f, 200f, 0f).straightened(96f))
        assertNull(live(0f, 0f, 50f, 0f).straightened(96f))
        assertNull(live(0f, 0f).straightened(96f))
    }

    private fun parsed(text: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(text.byteInputStream()).documentElement

    @Test
    fun `an svg has every stroke`() {
        val text = svg(
            listOf(
                line(1000f, 1000f, 1100f, 1000f, 1200f, 1100f),
                line(1000f, 1000f, 1200f, 1200f, kind = Kind.Rectangle, color = Color.RED),
                line(1000f, 1000f, 1200f, 1100f, kind = Kind.Circle),
                line(1000f, 1000f, 1200f, 1200f, kind = Kind.Arrow),
                line(1100f, 1100f),
            ),
            Color.BLACK,
        )!!
        val root = parsed(text)
        assertEquals("svg", root.tagName)
        assertEquals(4, root.getElementsByTagName("path").length)
        assertEquals(1, root.getElementsByTagName("ellipse").length)
        assertEquals(0, root.getElementsByTagName("mask").length)
        assertTrue(text.contains("fill=\"#000000\""))
        assertTrue(text.contains("stroke=\"#FF0000\""))
        // 200 wide, and around that half the thickness of the lines and the margin. Counted from the corner.
        assertTrue(text, text.contains("viewBox=\"0 0 235.2 235.2\""))
        assertTrue(text, text.contains("M17.6 17.6L67.6 17.6Q117.6 17.6 167.6 67.6L217.6 117.6"))
        assertFalse(svg(listOf(line(0f, 0f, 9f, 9f)), null)!!.contains("<rect"))
    }

    @Test
    fun `the eraser is a mask in an svg, only for lines before it`() {
        val text = svg(
            listOf(
                line(0f, 0f, 200f, 0f),
                line(0f, 500f, 200f, 500f),
                line(100f, -50f, 100f, 50f, kind = Kind.Eraser, width = 40f),
                line(0f, 10f, 200f, 10f, color = Color.RED),
            ),
            null,
        )!!
        val root = parsed(text)
        assertEquals(1, root.getElementsByTagName("mask").length)
        val masked = root.getElementsByTagName("g")
        assertEquals(1, masked.length)
        assertEquals("url(#m1)", masked.item(0).attributes.getNamedItem("mask").nodeValue)
        assertEquals(2, (masked.item(0) as Element).getElementsByTagName("path").length)
        assertEquals(1, root.getElementsByTagName("use").length)

        assertNull(svg(emptyList(), Color.BLACK))
        assertNull(svg(listOf(line(0f, 0f, 10f, 0f), line(0f, 0f, 10f, 0f, kind = Kind.Eraser, width = 60f)), null))
    }

    @Test
    fun `a new line ends redo`() {
        val drawing = drawing()
        drawing.add(line(0f, 0f))
        drawing.undo()
        assertTrue(drawing.canRedo)
        drawing.add(line(1f, 1f))
        assertFalse(drawing.canRedo)
    }

    @Test
    fun `all colors of a slider are one step`() {
        val drawing = drawing()
        drawing.changeBackground(Color.RED)
        drawing.changeBackground(Color.GREEN)
        drawing.changeBackground(Color.BLUE)
        drawing.undo()
        assertEquals(Color.BLACK, drawing.background)
        assertFalse(drawing.canUndo)
        drawing.redo()
        assertEquals(Color.BLUE, drawing.background)
        drawing.changeBackground(Color.BLACK)
        assertFalse(drawing.canUndo)
    }

    @Test
    fun `what was under the fingers stays there`() {
        val place = Place(1.5f, 20f, -30f)
        val moved = place.moved(2f, 100f, 200f, 140f, 180f)
        assertEquals(3f, moved.scale, 0.001f)
        assertEquals(place.canvasX(100f), moved.canvasX(140f), 0.01f)
        assertEquals(place.canvasY(200f), moved.canvasY(180f), 0.01f)
        assertEquals(20f, place.moved(1000f, 0f, 0f, 0f, 0f).scale, 0.001f)
        assertEquals(0.005f, place.moved(0.00001f, 0f, 0f, 0f, 0f).scale, 0.00001f)
    }

    @Test
    fun `show all brings the drawing to the middle`() {
        val drawing = drawing()
        drawing.add(line(5000f, 5000f, 9000f, 5000f))
        drawing.showAll(1000, 2000, 10f)
        val place = drawing.place
        assertEquals(500f, 7000f * place.scale + place.x, 0.5f)
        assertEquals(1000f, 5000f * place.scale + place.y, 0.5f)
        assertTrue(4000f * place.scale < 1000f)
    }

    @Test
    fun `a file brings everything back`() {
        val strokes = listOf(line(1f, 2f, 3f, 4f, 5f, 6f), line(0f, 0f, 9f, 9f, kind = Kind.Circle, color = Color.RED, width = 2.5f), line(7f, 8f, kind = Kind.Eraser))
        val bytes = ByteArrayOutputStream().also { writePage(it, Page(strokes, Color.BLUE, Place(2f, 3f, 4f))) }.toByteArray()
        val page = readPage(ByteArrayInputStream(bytes), bytes.size.toLong())
        assertEquals(Color.BLUE, page.background)
        assertEquals(Place(2f, 3f, 4f), page.place)
        assertEquals(strokes.map { it.kind }, page.strokes.map { it.kind })
        assertEquals(strokes.map { it.color }, page.strokes.map { it.color })
        strokes.zip(page.strokes).forEach { (old, new) ->
            assertEquals(old.width, new.width, 0f)
            assertArrayEquals(old.points, new.points, 0f)
        }
    }

    @Test
    fun `a broken file is refused`() {
        val bytes = ByteArrayOutputStream().also { writePage(it, Page(listOf(line(1f, 2f, 3f, 4f)), 0, Place())) }.toByteArray()
        fun refused(broken: ByteArray) {
            assertThrows(IOException::class.java) { readPage(ByteArrayInputStream(broken), broken.size.toLong()) }
        }
        for (length in bytes.indices) refused(bytes.copyOf(length))
        refused("Something else entirely, not a drawing".toByteArray())
        // The count of points, far too high
        refused(bytes.copyOf().also { it[bytes.size - 4 * 4 - 4] = 0x7F })
    }

    @Test
    fun `a line follows the finger and a tap is a dot`() {
        val live = LiveStroke(Kind.Pen, Color.WHITE, 10f, 50f, 50f)
        assertArrayEquals(floatArrayOf(50f, 50f), live.finished()!!.points, 0f)
        assertEquals(10f, live.finished()!!.bounds.width(), 0.1f)
        // More than there was room for at first
        for (step in 1..500) live.add(50f + step, 50f)
        val stroke = live.finished()!!
        assertEquals(1002, stroke.points.size)
        assertEquals(510f, stroke.bounds.width(), 0.5f)
    }

    @Test
    fun `an almost even shape becomes even`() {
        val live = LiveStroke(Kind.Circle, Color.WHITE, 2f, 0f, 0f)
        assertNull(live.finished())
        live.add(-100f, 97f)
        assertArrayEquals(floatArrayOf(0f, 0f, -100f, 100f), live.finished()!!.points, 0f)
        live.add(-100f, 60f)
        assertArrayEquals(floatArrayOf(0f, 0f, -100f, 60f), live.finished()!!.points, 0f)
    }

    @Test
    fun `a picture has the drawing, a margin and the background`() {
        val bitmap = picture(listOf(line(1000f, 1000f, 1100f, 1000f)), Color.BLACK)!!
        assertEquals(Color.WHITE, bitmap.getPixel(bitmap.width / 2, bitmap.height / 2))
        assertEquals(Color.BLACK, bitmap.getPixel(0, 0))
        val clear = picture(listOf(line(1000f, 1000f, 1100f, 1000f)), null)!!
        assertEquals(0, clear.getPixel(0, 0))
        assertNull(picture(emptyList(), Color.BLACK))
    }

    @Test
    fun `a picture of a huge drawing stays small enough`() {
        val bitmap = picture(listOf(line(-500_000f, 0f, 500_000f, 1000f, width = 100f)), Color.BLACK)!!
        assertTrue(bitmap.width <= 4096 && bitmap.height <= 4096)
    }

    @Test
    fun `erased parts are cut off and show the background`() {
        val strokes = listOf(
            line(0f, 0f, 100f, 0f),
            line(1000f, 0f, 1100f, 0f),
            line(950f, 0f, 1150f, 0f, kind = Kind.Eraser, width = 40f),
        )
        assertEquals(1110f, inkBounds(strokes)!!.width(), 0.5f)
        val bitmap = picture(strokes, Color.BLUE)!!
        // Two pixels for each one: without cutting it would be more than 2,000 wide
        assertTrue("${bitmap.width}", bitmap.width < 700)
        assertEquals(Color.BLUE, bitmap.getPixel(0, 0))
        assertNull(picture(listOf(line(0f, 0f, 10f, 0f), line(0f, 0f, 10f, 0f, kind = Kind.Eraser, width = 60f)), Color.BLUE))
    }

    @Test
    fun `the app asks for nothing`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val asked = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions
        // androidx adds one that only the app itself has
        assertNotNull(app.packageName)
        assertTrue(asked.orEmpty().all { it.startsWith(app.packageName) || it == "android.permission.REORDER_TASKS" })
    }
}
