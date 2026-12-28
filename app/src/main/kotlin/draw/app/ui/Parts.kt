// Small parts that several screens use
package draw.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

val SidePadding = 20.dp

// Lines get too long to read on a tablet
fun Modifier.page() = this.widthIn(max = 720.dp).fillMaxWidth()

// Not under the camera when the phone is held sideways
@Composable
fun Modifier.besideCutout() = this.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))

@Composable
fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = 22.dp) {
    IconButton(onClick, modifier, enabled) {
        Icon(painterResource(icon), label, Modifier.size(size))
    }
}

@Composable
fun Caps(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelMedium, color: Color = Color.Unspecified) =
    // A screen reader gets the text as it was written: it may spell out capitals
    Text(text.uppercase(), modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }, color, style = style)

// An entry of a menu; checked: null = it can't be on or off
class Choice(@param:StringRes val text: Int, val checked: Boolean? = null, val divider: Boolean = false, val action: () -> Unit)

@Composable
fun MenuAction(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, choices: () -> List<Choice>) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconAction(icon, label, { open = true })
        ChoiceMenu(open, { open = false }, choices)
    }
}

@Composable
fun ChoiceMenu(open: Boolean, onClose: () -> Unit, choices: () -> List<Choice>) {
    DropdownMenu(
        open,
        onClose,
        containerColor = MaterialTheme.colorScheme.background,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        for (choice in if (open) choices() else emptyList()) {
            if (choice.divider) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
            // Not a DropdownMenuItem: that one has a least width, which leaves short menus empty on one side
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        onClose()
                        choice.action()
                    }
                    .semantics { if (choice.checked != null) toggleableState = ToggleableState(choice.checked) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 20.dp),
                Alignment.CenterStart,
            ) {
                Text(
                    stringResource(choice.text) + if (choice.checked == true) "  •" else "",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// Asks which one, with a line about each. Back or a tap beside it closes it.
@Composable
fun ChoiceBox(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onClose) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
        ) {
            Text(
                title,
                Modifier.padding(horizontal = SidePadding, vertical = 8.dp).semantics { heading() },
                MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
            )
            content()
        }
    }
}

// A short message at the bottom. The one of Material has more space on the right than on the left.
@Composable
fun Banner(data: SnackbarData) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.padding(12.dp).widthIn(max = 600.dp).fillMaxWidth(), color = colors.inverseSurface, contentColor = colors.inverseOnSurface) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.bodyMedium)
            data.visuals.actionLabel?.let { label ->
                Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { data.performAction() }.padding(horizontal = 16.dp), Alignment.Center) {
                    // The space between letters is for capitals
                    Text(label, style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 0.sp))
                }
            }
        }
    }
}

@Composable
fun TopRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}
