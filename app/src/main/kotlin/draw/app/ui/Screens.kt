package draw.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import draw.app.DrawApp
import draw.app.R
import draw.app.data.Kind
import draw.app.data.Settings

@Composable
fun Screens(app: DrawApp) {
    val messages = rememberMessages()
    var kind by rememberSaveable { mutableStateOf(Kind.Pen) }
    var isInSettings by rememberSaveable { mutableStateOf(false) }

    val openFailed = stringResource(R.string.open_failed)
    LaunchedEffect(app.store.openFailed) {
        if (app.store.openFailed) {
            app.store.openFailed = false
            messages.show(openFailed)
        }
    }

    if (isInSettings) {
        SettingsPage(app.settings, messages) {
            messages.clear()
            isInSettings = false
        }
    } else {
        DrawPage(app, messages, kind, { kind = it }) {
            messages.clear()
            isInSettings = true
        }
    }
}

@Composable
private fun SettingsPage(settings: Settings, messages: Messages, onClose: () -> Unit) {
    val context = LocalContext.current
    val link = stringResource(R.string.source_link)
    val noBrowser = stringResource(R.string.no_browser)
    Box(Modifier.fillMaxSize()) {
        ToolScreen(stringResource(R.string.settings), onClose) {
            Column(Modifier.page().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                Setting(R.string.light_theme, R.string.light_theme_note, settings.light) { settings.light = it }
                Setting(R.string.keep_screen_on, R.string.keep_screen_on_note, settings.keepScreenOn) { settings.keepScreenOn = it }
                Setting(R.string.without_background, R.string.without_background_note, settings.withoutBackground) { settings.withoutBackground = it }
                Press(stringResource(R.string.source_code), link.removePrefix("https://")) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        messages.show(noBrowser)
                    }
                }
            }
        }
        MessageBar(messages, Modifier.align(Alignment.BottomCenter))
    }
}
