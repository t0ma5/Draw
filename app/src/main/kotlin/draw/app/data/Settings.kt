package draw.app.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

// Kept on disk; the screens that read a value are drawn again when it changes
class Settings(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var light by Saved(store, "light", false)
    var keepScreenOn by Saved(store, "keepScreenOn", false)
    var withoutBackground by Saved(store, "withoutBackground", false)

    // Squares on the screen, never in a picture
    var grid by Saved(store, "grid", false)

    // The eraser takes whole lines, not only what is under it
    var wholeLines by Saved(store, "wholeLines", false)

    var color by Saved(store, "color", Color.WHITE)
    var ownColor by Saved(store, "ownColor", 0xFF4DB6AC.toInt())

    // In dp on the screen, however far it is zoomed
    var penWidth by Saved(store, "penWidth", 4f)
    var eraserWidth by Saved(store, "eraserWidth", 24f)
}

class Saved<T : Any>(private val store: SharedPreferences, private val name: String, default: T) : ReadWriteProperty<Any?, T> {
    private var value by mutableStateOf(read(default))

    override fun getValue(thisRef: Any?, property: KProperty<*>): T = value

    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
        this.value = value
        store.edit {
            when (value) {
                is Boolean -> putBoolean(name, value)
                is Int -> putInt(name, value)
                is Float -> putFloat(name, value)
                else -> error("Can't save $name")
            }
        }
    }

    // A value of another type can only come from another version of the app: it counts as missing
    @Suppress("UNCHECKED_CAST")
    private fun read(default: T): T = try {
        when (default) {
            is Boolean -> store.getBoolean(name, default)
            is Int -> store.getInt(name, default)
            is Float -> store.getFloat(name, default)
            else -> error("Can't read $name")
        } as T
    } catch (_: ClassCastException) {
        default
    }
}
