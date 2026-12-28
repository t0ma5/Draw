// Short messages at the bottom, with "Undo" for what can be taken back
package draw.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import draw.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val UNDO_TIME = 5_000L

// A new message replaces the one before at once. They never wait in a line: "Undo" would belong to something long ago.
class Messages(private val scope: CoroutineScope, val host: SnackbarHostState, private val undoLabel: String, private val accessibility: AccessibilityManager?) {
    private var job: Job? = null

    // When what "Undo" would bring back is gone for good
    fun clear() {
        job?.cancel()
    }

    // label: what the button says. Without an action there is none.
    fun show(text: String, label: String = undoLabel, action: (() -> Unit)? = null) {
        job?.cancel()
        job = scope.launch {
            if (action == null) {
                host.showSnackbar(text)
                return@launch
            }
            // Android gives more time to those who asked for it in its settings
            val time = accessibility?.calculateRecommendedTimeoutMillis(UNDO_TIME, containsText = true, containsControls = true) ?: UNDO_TIME
            val result = withTimeoutOrNull(time) { host.showSnackbar(text, label, duration = SnackbarDuration.Indefinite) }
            if (result == SnackbarResult.ActionPerformed) {
                action()
            }
        }
    }
}

// Once, at the top of the app, so a message stays when the page changes
@Composable
fun rememberMessages(): Messages {
    val scope = rememberCoroutineScope()
    val undo = stringResource(R.string.undo)
    val accessibility = LocalAccessibilityManager.current
    return remember(scope, undo, accessibility) { Messages(scope, SnackbarHostState(), undo, accessibility) }
}

// What stays below the top row until its reason is gone
@Composable
fun Notice(text: String) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.page().padding(horizontal = SidePadding, vertical = 6.dp).border(1.dp, colors.outline).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(text, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}

// Last in the Box around all pages, with Modifier.align(Alignment.BottomCenter)
@Composable
fun MessageBar(messages: Messages, modifier: Modifier = Modifier) =
    SnackbarHost(messages.host, modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) { Banner(it) }
