package draw.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// A canvas without edges could ask for more memory than the phone has
private const val LONGEST_SIDE = 4096
private const val MARGIN = 0.06f

// Lines that were drawn zoomed in get enough pixels too
private const val THINNEST_LINE = 8f

// In bytes, about a million lines
private const val LARGEST_FILE = 64_000_000L

private const val ONE_DAY = 24 * 60 * 60 * 1000L

sealed interface Exported {
    class Done(val uri: Uri) : Exported

    // Nothing was drawn, or all of it was erased
    data object Empty : Exported
    data object Failed : Exported
}

// Makes files of the drawing. background: null = see-through
class Export(private val context: Context) {
    // A PNG in Pictures/Draw. Android 11 and up need no permission for an app's own pictures.
    suspend fun save(strokes: List<Stroke>, background: Int?): Exported = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var half: Uri? = null
        val result = attempt<Exported> {
            val bitmap = picture(strokes, background) ?: return@attempt Exported.Empty
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName("png"))
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Draw")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val new = resolver.insert(collection, values) ?: throw IOException("No place for the picture")
            half = new
            val stream = resolver.openOutputStream(new) ?: throw IOException("No stream")
            stream.use { write(bitmap, it) }
            // Other apps see it from here on
            resolver.update(new, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            Exported.Done(new)
        }
        if (result == null) half?.let { uri -> attempt { resolver.delete(uri, null, null) } }
        result ?: Exported.Failed
    }

    // A PNG that another app may read
    suspend fun share(strokes: List<Stroke>, background: Int?): Exported = withContext(Dispatchers.IO) {
        attempt<Exported> {
            val bitmap = picture(strokes, background) ?: return@attempt Exported.Empty
            val folder = File(context.cacheDir, "share").apply { mkdirs() }
            // Not at once: the other app may still be reading the last one
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - ONE_DAY }?.forEach { it.delete() }
            val file = File(folder, fileName("png"))
            file.outputStream().use { write(bitmap, it) }
            Exported.Done(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
        } ?: Exported.Failed
    }

    // Before someone is asked where to put a file that would be empty
    suspend fun isBlank(strokes: List<Stroke>): Boolean = withContext(Dispatchers.Default) {
        // When it can't be found out, trying to save tells more
        attempt { seenArea(strokes) == null } ?: false
    }

    // An SVG, into the file that was chosen in the window of Android
    suspend fun saveSvg(strokes: List<Stroke>, background: Int?, to: Uri): Exported = write(to) { svg(strokes, background)?.toByteArray() }

    // The drawing itself, which can be opened again
    suspend fun saveDrawing(page: Page, to: Uri): Exported = write(to) {
        ByteArrayOutputStream().also { writePage(it, page) }.toByteArray()
    }

    // null: it is no drawing, or it can't be read
    suspend fun read(from: Uri): Page? = withContext(Dispatchers.IO) {
        attempt {
            val resolver = context.contentResolver
            // Not every app tells how large its files are
            val size = attempt { resolver.openFileDescriptor(from, "r")?.use { it.statSize } }?.takeIf { it > 0 } ?: LARGEST_FILE
            val stream = resolver.openInputStream(from) ?: throw IOException("No stream")
            stream.buffered().use { readPage(it, size) }
        }
    }

    // content: null = there is nothing to see
    private suspend fun write(to: Uri, content: () -> ByteArray?): Exported = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var isTouched = false
        val result = attempt<Exported> {
            val bytes = content() ?: return@attempt Exported.Empty
            isTouched = true
            val stream = resolver.openOutputStream(to, "wt") ?: throw IOException("No stream")
            stream.use { it.write(bytes) }
            Exported.Done(to)
        } ?: Exported.Failed
        if (result !is Exported.Done) {
            // Android has already made the file, and an empty or half one is of no use. But it can also be an older one that was
            // chosen to be replaced: that stays when nothing was written to it.
            val isEmpty = attempt { resolver.openFileDescriptor(to, "r")?.use { it.statSize == 0L } } ?: false
            if (isTouched || isEmpty) attempt { DocumentsContract.deleteDocument(resolver, to) }
        }
        result
    }

    private fun write(bitmap: Bitmap, stream: OutputStream) {
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("Can't write the picture")
        bitmap.recycle()
    }

    // null: it failed. Storage can be full, gone or refused by the phone, and there can be too little memory.
    private inline fun <T> attempt(work: () -> T): T? = try {
        work()
    } catch (e: Exception) {
        Log.w("Draw", "No picture", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("Draw", "No picture", e)
        null
    }
}

fun fileName(ending: String) = "Drawing " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT)) + "." + ending

// The strokes on a see-through picture. area: the part of the canvas that is on it
private class Drawn(val bitmap: Bitmap, val area: RectF, val scale: Float, val margin: Float)

private fun inkArea(strokes: List<Stroke>): RectF? = inkBounds(strokes)?.also { area ->
    val margin = marginOf(area)
    area.inset(-margin, -margin)
}

private fun marginOf(area: RectF) = max(area.width(), area.height()) * MARGIN

// least: in pixels, no line is drawn thinner than that
private fun drawn(strokes: List<Stroke>, least: Float): Drawn? {
    val margin = marginOf(inkBounds(strokes) ?: return null)
    val area = inkArea(strokes) ?: return null
    val wanted = max(2f, THINNEST_LINE / (thinnest(strokes) ?: 1f))
    val scale = min(wanted, LONGEST_SIDE / max(area.width(), area.height()))
    val width = (area.width() * scale).roundToInt().coerceIn(1, LONGEST_SIDE)
    val height = (area.height() * scale).roundToInt().coerceIn(1, LONGEST_SIDE)

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    canvas.translate(-area.left, -area.top)
    val brush = Brush()
    brush.thinnest = least / scale
    // Rather too much on the picture than ink that is there and doesn't count
    brush.widensEraser = false
    for (stroke in strokes) brush.draw(canvas, stroke)
    return Drawn(bitmap, area, scale, margin)
}

// What was erased at the edges must not leave an empty part there. null: all of it was erased
private fun crop(drawn: Drawn): Rect? {
    val left = visible(drawn.bitmap) ?: return null
    val space = (drawn.margin * drawn.scale).roundToInt()
    left.inset(-space, -space)
    return left.takeIf { it.intersect(0, 0, drawn.bitmap.width, drawn.bitmap.height) }
}

private fun List<Stroke>.haveEraser() = any { it.kind == Kind.Eraser }

// The part of the canvas that belongs on a picture, with a margin. null: there is nothing to see
fun seenArea(strokes: List<Stroke>): RectF? {
    if (!strokes.haveEraser()) return inkArea(strokes)
    // Thin lines in a wide drawing must count too
    val drawn = drawn(strokes, 1.5f) ?: return null
    val left = crop(drawn)
    drawn.bitmap.recycle()
    if (left == null) return null
    val scale = drawn.scale
    val area = drawn.area
    return RectF(area.left + left.left / scale, area.top + left.top / scale, area.left + left.right / scale, area.top + left.bottom / scale)
}

// The drawing with a margin around it. null: there is nothing to see
fun picture(strokes: List<Stroke>, background: Int?): Bitmap? {
    val drawn = drawn(strokes, 0f) ?: return null
    val bitmap = drawn.bitmap
    if (!strokes.haveEraser()) {
        if (background != null) Canvas(bitmap).drawColor(background, BlendMode.DST_OVER)
        return bitmap
    }
    val left = crop(drawn) ?: return null.also { bitmap.recycle() }
    val result = Bitmap.createBitmap(left.width(), left.height(), Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        if (background != null) drawColor(background)
        drawBitmap(bitmap, -left.left.toFloat(), -left.top.toFloat(), null)
    }
    bitmap.recycle()
    return result
}

private fun visible(bitmap: Bitmap): Rect? {
    val found = Rect(bitmap.width, bitmap.height, 0, 0)
    val row = IntArray(bitmap.width)
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(row, 0, row.size, 0, y, row.size, 1)
        val first = row.indexOfFirst { Color.alpha(it) != 0 }
        if (first < 0) continue
        found.left = min(found.left, first)
        found.right = max(found.right, row.indexOfLast { Color.alpha(it) != 0 } + 1)
        found.top = min(found.top, y)
        found.bottom = y + 1
    }
    return found.takeIf { it.bottom > 0 }
}
