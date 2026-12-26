package draw.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import draw.app.ui.AppTheme
import draw.app.ui.Screens

class MainActivity : ComponentActivity() {
    private val app get() = application as DrawApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setBars(app.settings.light)
        setContent {
            LaunchedEffect(app.settings.light) { setBars(app.settings.light) }
            AppTheme(app.settings.light) { Screens(app) }
        }
    }

    // Strokes are kept as they are drawn, but moving and zooming are not a change of the drawing
    override fun onStop() {
        super.onStop()
        app.store.keep()
    }

    private fun setBars(light: Boolean) {
        val transparent = Color.TRANSPARENT
        val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
        enableEdgeToEdge(style, style)
    }
}
