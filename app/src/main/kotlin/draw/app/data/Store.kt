package draw.app.data

import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Keeps the drawing in one small file, and the last one in another. scope: on the main thread
//
// The file of the drawing has the number of the file with the last one in it. A last one always gets a new file, and the old
// file goes only after the drawing points to the new one. So whenever the app is stopped, both drawings are there.
class Store(private val file: File, private val drawing: Drawing, private val scope: CoroutineScope) {
    // Changes that come while it is writing are one more round, not one each
    private val wanted = Channel<Unit>(Channel.CONFLATED)

    // What is on disk. Only the one round that is running uses them.
    private var keptLast: Page? = null
    private var lastNumber = 0

    var openFailed by mutableStateOf(false)
    var keepFailed by mutableStateOf(false)
        private set

    fun start() {
        drawing.onChange = ::keep
        scope.launch {
            val page = withContext(Dispatchers.IO) { open() }
            drawing.open(page, keptLast)
            for (round in wanted) {
                val now = drawing.page()
                val last = drawing.last
                keepFailed = !withContext(Dispatchers.IO) { write(now, last) }
            }
        }
    }

    fun keep() {
        // Before that there is nothing to keep, only something to lose
        if (drawing.ready) wanted.trySend(Unit)
    }

    private fun open(): Page? {
        val page = try {
            read(file) { lastNumber = it }
        } catch (_: FileNotFoundException) {
            // The first start, or the drawing was set aside the last time. Then there can still be a last one.
            lastNumber = lastFiles().keys.maxOrNull() ?: 0
            null
        } catch (e: IOException) {
            setAside(file, e)
            openFailed = true
            lastNumber = lastFiles().keys.maxOrNull() ?: 0
            null
        }
        if (lastNumber != 0) {
            keptLast = try {
                read(lastFile(lastNumber)) {}
            } catch (e: IOException) {
                setAside(lastFile(lastNumber), e)
                null
            }
        }
        return page
    }

    private fun write(now: Page, last: Page?): Boolean {
        var number = if (last == null) 0 else lastNumber
        if (last != null && last !== keptLast) {
            number = lastNumber + 1
            if (!write(lastFile(number)) { writePage(it, last) }) return false
        }
        if (!write(file) { writePage(it, now, number) }) return false
        if (last !== keptLast) {
            keptLast = last
            if (number != 0) lastNumber = number
            lastFiles().filterKeys { it != number }.values.forEach { it.delete() }
        }
        return true
    }

    private fun lastFile(number: Int) = File(file.path + "-last-" + number)

    private fun lastFiles(): Map<Int, File> {
        val start = file.name + "-last-"
        return file.parentFile?.listFiles().orEmpty().filter { it.name.startsWith(start) }
            .mapNotNull { found -> found.name.removePrefix(start).toIntOrNull()?.let { it to found } }.toMap()
    }

    private fun read(from: File, onLast: (Int) -> Unit): Page =
        AtomicFile(from).openRead().buffered().use { readPage(it, from.length(), onLast) }

    // Not deleted: maybe a later version can read it
    private fun setAside(broken: File, why: IOException) {
        Log.w("Draw", "Can't read the drawing", why)
        broken.renameTo(File(broken.path + ".broken"))
    }

    // First to a new file, so a crash can't leave half a drawing
    private fun write(to: File, content: (OutputStream) -> Unit): Boolean {
        val target = AtomicFile(to)
        val stream = try {
            target.startWrite()
        } catch (e: IOException) {
            Log.w("Draw", "Can't keep the drawing", e)
            return false
        }
        return try {
            val buffered = stream.buffered()
            content(buffered)
            buffered.flush()
            target.finishWrite(stream)
            true
        } catch (e: IOException) {
            Log.w("Draw", "Can't keep the drawing", e)
            target.failWrite(stream)
            false
        }
    }
}

// "DRAW" and the version of the format. Version 1 knew no last drawing.
private const val MARK = 0x44524157
private const val VERSION = 2

// Nobody gets there by moving the canvas. Larger numbers can only come from a broken file, and sums of them would be endless.
private const val FARTHEST = 1e12f

// last: the number of the file with the last drawing, 0 = there is none
fun writePage(stream: OutputStream, page: Page, last: Int = 0) {
    val out = DataOutputStream(stream)
    out.writeInt(MARK)
    out.writeInt(VERSION)
    out.writeInt(last)
    out.writeInt(page.background)
    out.writeFloat(page.place.scale)
    out.writeFloat(page.place.x)
    out.writeFloat(page.place.y)
    out.writeInt(page.strokes.size)
    for (stroke in page.strokes) {
        out.writeByte(stroke.kind.ordinal)
        out.writeInt(stroke.color)
        out.writeFloat(stroke.width)
        out.writeInt(stroke.points.size)
        for (value in stroke.points) out.writeFloat(value)
    }
    out.flush()
}

// size: of the file in bytes, so a broken one can't ask for all the memory
fun readPage(stream: InputStream, size: Long, onLast: (Int) -> Unit = {}): Page {
    val input = DataInputStream(stream)
    if (input.readInt() != MARK) throw IOException("Not a drawing")
    val version = input.readInt()
    if (version !in 1..VERSION) throw IOException("Unknown version")
    val last = if (version >= 2) input.readInt() else 0
    if (last < 0) throw IOException("Broken number of the last drawing")
    val background = input.readInt()
    val place = Place(input.number(), input.number(), input.number())
    if (place.scale <= 0) throw IOException("Broken place")
    val count = input.readInt()
    if (count !in 0..size) throw IOException("Broken count")
    val strokes = ArrayList<Stroke>()
    repeat(count) {
        val kind = Kind.entries.getOrNull(input.readByte().toInt()) ?: throw IOException("Unknown kind")
        val color = input.readInt()
        val width = input.number()
        val numbers = input.readInt()
        val isRight = if (kind.isShape) numbers == 4 else numbers >= 2 && numbers % 2 == 0 && numbers <= size / 4
        if (width <= 0 || !isRight) throw IOException("Broken stroke")
        strokes.add(Stroke(kind, color, width, FloatArray(numbers) { input.number() }))
    }
    onLast(last)
    return Page(strokes, background, place)
}

private fun DataInputStream.number() = readFloat().also { if (!(abs(it) <= FARTHEST)) throw IOException("Broken number") }
