// What opens above the tools: thickness and colors
package draw.app.ui

import android.graphics.Color as Colors
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as Outline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import draw.app.R
import draw.app.data.Settings
import kotlin.math.roundToInt
import kotlin.math.sqrt

private const val PEN_LARGEST = 40f
private const val ERASER_LARGEST = 80f

private val colors = listOf(
    R.string.white to Colors.WHITE,
    R.string.gray to 0xFF9E9E9E.toInt(),
    R.string.black to Colors.BLACK,
    R.string.red to 0xFFE53935.toInt(),
    R.string.orange to 0xFFFB8C00.toInt(),
    R.string.yellow to 0xFFFDD835.toInt(),
    R.string.green to 0xFF43A047.toInt(),
    R.string.blue to 0xFF1E88E5.toInt(),
    R.string.purple to 0xFF8E24AA.toInt(),
    R.string.pink to 0xFFEC407A.toInt(),
)

fun readableOn(background: Int) = if (Color(background).luminance() < 0.4f) Colors.WHITE else Colors.BLACK

@Composable
fun ThicknessPanel(settings: Settings, isEraser: Boolean) = Column(Modifier.page()) {
    val largest = if (isEraser) ERASER_LARGEST else PEN_LARGEST
    val width = if (isEraser) settings.eraserWidth else settings.penWidth
    val strong = MaterialTheme.colorScheme.onSurface
    Row(Modifier.padding(horizontal = SidePadding, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // As large as it will be
        Canvas(Modifier.size(if (isEraser) 80.dp else 48.dp)) {
            val radius = width.dp.toPx() / 2
            if (isEraser) drawCircle(strong, radius, style = Outline(1.dp.toPx())) else drawCircle(strong, radius)
        }
        SeekLine(
            // Thin lines need the finer steps
            sqrt((width - 1) / (largest - 1)),
            {
                val new = (1 + it * it * (largest - 1)).roundToInt().toFloat()
                if (isEraser) settings.eraserWidth = new else settings.penWidth = new
            },
            stringResource(R.string.thickness),
            Modifier.weight(1f).padding(horizontal = 12.dp),
            width.roundToInt().toString(),
        )
        Text(width.roundToInt().toString(), Modifier.widthIn(min = 28.dp), strong, textAlign = TextAlign.End, style = MaterialTheme.typography.bodyLarge)
    }
    if (isEraser) Setting(R.string.whole_lines, R.string.whole_lines_note, settings.wholeLines) { settings.wholeLines = it }
}

@Composable
fun ColorPanel(title: String, settings: Settings, chosen: Int, onChoose: (Int) -> Unit) {
    val isOwn = colors.none { it.second == chosen }
    var isOpen by remember(title) { mutableStateOf(false) }
    Column(Modifier.page().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
        Caps(title, Modifier.padding(horizontal = SidePadding).padding(bottom = 4.dp), MaterialTheme.typography.labelSmall, MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.padding(horizontal = SidePadding - 10.dp)) {
            for ((name, color) in colors) {
                ColorSquare(stringResource(name), color, color == chosen) {
                    isOpen = false
                    onChoose(color)
                }
            }
            ColorSquare(stringResource(R.string.own_color), settings.ownColor, isOwn, hasSliders = true) {
                isOpen = !(isOpen && isOwn)
                onChoose(settings.ownColor)
            }
        }
        if (isOpen) {
            OwnColor(settings.ownColor) {
                settings.ownColor = it
                onChoose(it)
            }
        }
    }
}

@Composable
private fun ColorSquare(name: String, color: Int, isChosen: Boolean, hasSliders: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .selectable(isChosen, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .size(48.dp)
            .drawBehindLine(isChosen),
        Alignment.Center,
    ) {
        // The border shows black on a dark page and white on a light one
        Box(Modifier.size(28.dp).background(Color(color)).border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant), Alignment.Center) {
            if (hasSliders) Icon(painterResource(R.drawable.ic_tune), null, Modifier.size(18.dp), Color(readableOn(color)))
        }
    }
}

@Composable
private fun OwnColor(start: Int, onChange: (Int) -> Unit) {
    // Kept apart from the color: black and gray don't know their color any more
    var parts by remember { mutableStateOf(FloatArray(3).also { Colors.colorToHSV(start, it) }.toList()) }

    fun change(at: Int, value: Float) {
        parts = parts.mapIndexed { index, old -> if (index == at) value else old }
        onChange(Colors.HSVToColor(parts.toFloatArray()))
    }

    ColorLine(R.string.color, parts[0] / 360) { change(0, it * 360) }
    ColorLine(R.string.strength, parts[1]) { change(1, it) }
    ColorLine(R.string.brightness, parts[2]) { change(2, it) }
}

@Composable
private fun ColorLine(name: Int, value: Float, onChange: (Float) -> Unit) {
    val label = stringResource(name)
    Row(Modifier.heightIn(min = 48.dp).padding(horizontal = SidePadding), verticalAlignment = Alignment.CenterVertically) {
        Caps(label, Modifier.widthIn(min = 112.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        SeekLine(value, onChange, label, Modifier.weight(1f))
    }
}
