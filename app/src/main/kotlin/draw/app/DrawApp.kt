package draw.app

import android.app.Application
import draw.app.data.Drawing
import draw.app.data.Export
import draw.app.data.Settings
import draw.app.data.Store
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class DrawApp : Application() {
    // Work that goes on when a page is left
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val drawing = Drawing()
    lateinit var settings: Settings
        private set
    lateinit var store: Store
        private set
    lateinit var export: Export
        private set

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        export = Export(this)
        store = Store(File(filesDir, "drawing"), drawing, scope)
        store.start()
    }
}
