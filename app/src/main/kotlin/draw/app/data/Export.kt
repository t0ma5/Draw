package draw.app.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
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

private const val ONE_DAY = 24 * 60 * 60 * 1000L

// Makes PNG pictures. background: null = see-through
class Export(private val context: Context) {
    // To Pictures/Draw. Android 11 and up need no permission for an app's own pictures.
    suspend fun save(strokes: List<Stroke>, background: Int?): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var uri: Uri? = null
        attempt {
            val bitmap = picture(strokes, background) ?: return@attempt false
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName())
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Draw")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val new = resolver.insert(collection, values) ?: return@attempt false
            uri = new
            val stream = resolver.openOutputStream(new) ?: throw IOException("No stream")
            stream.use { write(bitmap, it) }
            // Other apps see it from here on
            resolver.update(new, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri = null
            true
        } ?: false.also { uri?.let { half -> attempt { resolver.delete(half, null, null) } } }
    }

    // A file that another app may read
    suspend fun share(strokes: List<Stroke>, background: Int?): Uri? = withContext(Dispatchers.IO) {
        attempt {
            val bitmap = picture(strokes, background) ?: return@attempt null
            val folder = File(context.cacheDir, "share").apply { mkdirs() }
            // Not at once: the other app may still be reading the last one
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - ONE_DAY }?.forEach { it.delete() }
            val file = File(folder, fileName())
            file.outputStream().use { write(bitmap, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
    }

    private fun write(bitmap: Bitmap, stream: OutputStream) {
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw IOException("Can't write the picture")
        bitmap.recycle()
    }

    private fun fileName() = "Drawing " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", Locale.ROOT)) + ".png"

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

// The drawing with a margin around it. null: there is nothing to see
fun picture(strokes: List<Stroke>, background: Int?): Bitmap? {
    val area = inkBounds(strokes) ?: return null
    val margin = max(area.width(), area.height()) * MARGIN
    area.inset(-margin, -margin)
    val wanted = max(2f, THINNEST_LINE / (thinnest(strokes) ?: 1f))
    val scale = min(wanted, LONGEST_SIDE / max(area.width(), area.height()))
    val width = (area.width() * scale).roundToInt().coerceIn(1, LONGEST_SIDE)
    val height = (area.height() * scale).roundToInt().coerceIn(1, LONGEST_SIDE)

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)
    canvas.translate(-area.left, -area.top)
    val brush = Brush()
    for (stroke in strokes) brush.draw(canvas, stroke)

    val erased = strokes.any { it.kind == Kind.Eraser }
    if (!erased) {
        if (background != null) Canvas(bitmap).drawColor(background, BlendMode.DST_OVER)
        return bitmap
    }

    // What was erased at the edges must not leave an empty part there
    val left = visible(bitmap) ?: return null.also { bitmap.recycle() }
    val space = (margin * scale).roundToInt()
    left.inset(-space, -space)
    if (!left.intersect(0, 0, width, height)) return null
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
