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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Keeps the drawing in one small file. scope: on the main thread
class Store(private val file: File, private val drawing: Drawing, private val scope: CoroutineScope) {
    // Changes that come while it is writing are one more round, not one each
    private val wanted = Channel<Unit>(Channel.CONFLATED)

    var openFailed by mutableStateOf(false)
    var keepFailed by mutableStateOf(false)
        private set

    fun start() {
        drawing.onChange = ::keep
        scope.launch {
            val page = withContext(Dispatchers.IO) { open() }
            drawing.open(page)
            for (round in wanted) {
                val now = drawing.page()
                keepFailed = !withContext(Dispatchers.IO) { write(now) }
            }
        }
    }

    fun keep() {
        // Before that there is nothing to keep, only something to lose
        if (drawing.ready) wanted.trySend(Unit)
    }

    private fun open(): Page? = try {
        AtomicFile(file).openRead().buffered().use { readPage(it, file.length()) }
    } catch (_: FileNotFoundException) {
        null
    } catch (e: IOException) {
        Log.w("Draw", "Can't read the drawing", e)
        // Not deleted: maybe a later version can read it
        file.renameTo(File(file.path + ".broken"))
        openFailed = true
        null
    }

    // First to a new file, so a crash can't leave half a drawing
    private fun write(page: Page): Boolean {
        val target = AtomicFile(file)
        val stream = try {
            target.startWrite()
        } catch (e: IOException) {
            Log.w("Draw", "Can't keep the drawing", e)
            return false
        }
        return try {
            val buffered = stream.buffered()
            writePage(buffered, page)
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

// "DRAW" and the version of the format
private const val MARK = 0x44524157
private const val VERSION = 1

fun writePage(stream: OutputStream, page: Page) {
    val out = DataOutputStream(stream)
    out.writeInt(MARK)
    out.writeInt(VERSION)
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
fun readPage(stream: InputStream, size: Long): Page {
    val input = DataInputStream(stream)
    if (input.readInt() != MARK || input.readInt() != VERSION) throw IOException("Not a drawing")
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
    return Page(strokes, background, place)
}

private fun DataInputStream.number() = readFloat().also { if (!it.isFinite()) throw IOException("Broken number") }
