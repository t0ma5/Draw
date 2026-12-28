package draw.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import draw.app.DrawApp
import draw.app.R
import draw.app.data.Exported
import draw.app.data.Kind
import draw.app.data.Page
import draw.app.data.fileName
import draw.app.data.isShape
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class Panel { Thickness, Color, Background }

private val shapes = listOf(Kind.Line, Kind.Arrow, Kind.Rectangle, Kind.Circle, Kind.FilledRectangle, Kind.FilledCircle)

private val Kind.icon
    get() = when (this) {
        Kind.Pen -> R.drawable.ic_draw
        Kind.Eraser -> R.drawable.ic_eraser
        Kind.Line -> R.drawable.ic_line
        Kind.Arrow -> R.drawable.ic_arrow
        Kind.Rectangle -> R.drawable.ic_rectangle
        Kind.Circle -> R.drawable.ic_circle
        Kind.FilledRectangle -> R.drawable.ic_filled_rectangle
        Kind.FilledCircle -> R.drawable.ic_filled_circle
    }

private val Kind.text
    get() = when (this) {
        Kind.Pen -> R.string.pen
        Kind.Eraser -> R.string.eraser
        Kind.Line -> R.string.line
        Kind.Arrow -> R.string.arrow
        Kind.Rectangle -> R.string.rectangle
        Kind.Circle -> R.string.circle
        Kind.FilledRectangle -> R.string.filled_rectangle
        Kind.FilledCircle -> R.string.filled_circle
    }

@Composable
fun DrawPage(app: DrawApp, messages: Messages, kind: Kind, onKind: (Kind) -> Unit, onSettings: () -> Unit) {
    val drawing = app.drawing
    val settings = app.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    var lastShape by rememberSaveable { mutableStateOf(if (kind.isShape) kind else Kind.Line) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var isBusy by remember { mutableStateOf(false) }
    var asksSave by rememberSaveable { mutableStateOf(false) }
    var isFull by rememberSaveable { mutableStateOf(false) }

    val newText = stringResource(R.string.new_drawing_started)
    val broughtBackText = stringResource(R.string.brought_back)
    val undoneText = stringResource(R.string.undone)
    val redoLabel = stringResource(R.string.redo)
    val redoneText = stringResource(R.string.redone)
    val fullText = stringResource(R.string.full_screen_note)
    val savingText = stringResource(R.string.saving)
    val savedText = stringResource(R.string.saved)
    val saveFailedText = stringResource(R.string.save_failed)
    val shareFailedText = stringResource(R.string.share_failed)
    val savedSvgText = stringResource(R.string.saved_svg)
    val savedDrawingText = stringResource(R.string.saved_drawing)
    val openedText = stringResource(R.string.drawing_opened)
    val notOpenedText = stringResource(R.string.not_opened)
    val emptyText = stringResource(R.string.nothing_to_save)
    val emptyShareText = stringResource(R.string.nothing_to_share)

    fun background() = if (settings.withoutBackground) null else drawing.background

    fun tell(result: Exported, done: String) = messages.show(
        when (result) {
            is Exported.Done -> done
            Exported.Empty -> emptyText
            Exported.Failed -> saveFailedText
        },
    )

    fun savePicture() {
        if (isBusy) return
        isBusy = true
        messages.show(savingText)
        // Goes on when the page is left
        app.scope.launch {
            val result = app.export.save(drawing.strokes, background())
            isBusy = false
            tell(result, savedText)
        }
    }

    // Android asks where to put a file and which one to open, so the app needs no access to files.
    // It may close the app while its window is open. Then the drawing is read again first.
    val chooseSvg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/svg+xml")) { file ->
        if (file == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            snapshotFlow { drawing.ready }.first { it }
            tell(app.export.saveSvg(drawing.strokes, background(), file), savedSvgText)
        }
    }

    // Android knows no type for these files. With this one it leaves the name as it is.
    val chooseDrawing = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { file ->
        if (file == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            snapshotFlow { drawing.ready }.first { it }
            tell(app.export.saveDrawing(drawing.page(), file), savedDrawingText)
        }
    }

    // Before Android asks where to put a file that would be empty
    fun chooseFile(chooser: ActivityResultLauncher<String>, ending: String) {
        if (isBusy) return
        isBusy = true
        scope.launch {
            try {
                if (app.export.isBlank(drawing.strokes)) messages.show(emptyText) else chooser.launch(fileName(ending))
            } catch (_: ActivityNotFoundException) {
                messages.show(saveFailedText)
            } finally {
                isBusy = false
            }
        }
    }

    // next: null = an empty one
    fun start(next: Page?, isBlank: Boolean) {
        panel = null
        if (next == null) {
            drawing.startNew(isBlank)
        } else {
            drawing.startNew(isBlank, next)
            // It can come from a phone with another screen
            drawing.showAll(canvasSize.width, canvasSize.height, 4 * density)
            if (settings.color == drawing.background) settings.color = readableOn(drawing.background)
        }
        messages.show(if (next == null) newText else openedText) { drawing.undo() }
    }

    fun startNew() {
        val strokes = drawing.strokes
        // Only the eraser can make a drawing blank, and looking for that takes a moment
        if (strokes.none { it.kind == Kind.Eraser }) return start(null, false)
        if (isBusy) return
        isBusy = true
        scope.launch {
            try {
                val isBlank = app.export.isBlank(strokes)
                start(null, isBlank && drawing.strokes === strokes)
            } finally {
                isBusy = false
            }
        }
    }

    val chooseToOpen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file == null) return@rememberLauncherForActivityResult
        app.scope.launch {
            snapshotFlow { drawing.ready }.first { it }
            val next = app.export.read(file)
            if (next == null) {
                messages.show(notOpenedText)
                return@launch
            }
            val strokes = drawing.strokes
            val isBlank = strokes.any { it.kind == Kind.Eraser } && app.export.isBlank(strokes)
            start(next, isBlank && drawing.strokes === strokes)
        }
    }

    fun openDrawing() = try {
        chooseToOpen.launch(arrayOf("*/*"))
    } catch (_: ActivityNotFoundException) {
        messages.show(notOpenedText)
    }

    fun share() {
        if (isBusy) return
        isBusy = true
        scope.launch {
            try {
                val result = app.export.share(drawing.strokes, background())
                if (result !is Exported.Done) {
                    messages.show(if (result == Exported.Empty) emptyShareText else shareFailedText)
                    return@launch
                }
                val send = Intent(Intent.ACTION_SEND)
                    .setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, result.uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // So the list of apps can show the picture
                send.clipData = ClipData.newRawUri(null, result.uri)
                context.startActivity(Intent.createChooser(send, null))
            } catch (_: ActivityNotFoundException) {
                messages.show(shareFailedText)
            } finally {
                isBusy = false
            }
        }
    }

    // The one that is asked first is the last one here
    BackHandler(isFull) { isFull = false }
    BackHandler(panel != null) { panel = null }

    if (isFull) {
        val window = LocalActivity.current?.window
        DisposableEffect(window) {
            val bars = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    if (asksSave) {
        ChoiceBox(stringResource(R.string.save), { asksSave = false }) {
            Press(stringResource(R.string.save_picture), stringResource(R.string.save_picture_note)) { asksSave = false; savePicture() }
            Press(stringResource(R.string.save_svg), stringResource(R.string.save_svg_note)) { asksSave = false; chooseFile(chooseSvg, "svg") }
            Press(stringResource(R.string.drawing), stringResource(R.string.save_drawing_note)) { asksSave = false; chooseFile(chooseDrawing, "draw") }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        if (!isFull) TopRow {
            // What "Undo" in a message would bring back can be another step by then
            IconAction(R.drawable.ic_undo, stringResource(R.string.undo), { messages.clear(); drawing.undo() }, Modifier.padding(start = 6.dp), drawing.canUndo)
            IconAction(R.drawable.ic_redo, stringResource(R.string.redo), { messages.clear(); drawing.redo() }, enabled = drawing.canRedo)
            Spacer(Modifier.weight(1f))
            IconAction(R.drawable.ic_full_screen, stringResource(R.string.full_screen), {
                panel = null
                isFull = true
                messages.show(fullText)
            })
            IconAction(R.drawable.ic_share, stringResource(R.string.share), { share() }, enabled = !drawing.isEmpty)
            MenuAction(R.drawable.ic_more, stringResource(R.string.menu)) {
                buildList {
                    val hasInk = !drawing.isEmpty
                    if (hasInk) {
                        add(Choice(R.string.new_drawing) { startNew() })
                    }
                    if (drawing.last != null) {
                        add(Choice(R.string.bring_back) {
                            panel = null
                            drawing.bringBack()
                            if (settings.color == drawing.background) settings.color = readableOn(drawing.background)
                            messages.show(broughtBackText) { drawing.undo() }
                        })
                    }
                    if (hasInk) add(Choice(R.string.save) { asksSave = true })
                    add(Choice(R.string.open_drawing) { openDrawing() })
                    if (hasInk) {
                        add(Choice(R.string.show_all) { drawing.showAll(canvasSize.width, canvasSize.height, 4 * density) })
                    }
                    add(Choice(R.string.background_color) { panel = Panel.Background })
                    add(Choice(R.string.settings, action = onSettings))
                }
            }
        }
        // Stays until a later line could be kept
        if (app.store.keepFailed) Notice(stringResource(R.string.keep_failed))
        if (!isFull) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { canvasSize = it }) {
            val canvasLabel = stringResource(R.string.canvas)
            AndroidView(
                factory = { CanvasView(it, drawing, app.scope) },
                modifier = Modifier.fillMaxSize(),
                update = {
                    it.contentDescription = canvasLabel
                    it.onTouch = { panel = null }
                    it.onDrawn = { messages.clear() }
                    it.onTap = { fingers ->
                        // Said in words, or a tap that wasn't meant could take a line away unseen
                        if (fingers == 2 && drawing.canUndo) {
                            drawing.undo()
                            messages.show(undoneText, redoLabel) { drawing.redo() }
                        } else if (fingers == 3 && drawing.canRedo) {
                            drawing.redo()
                            messages.show(redoneText)
                        }
                    }
                    it.kind = kind
                    it.color = settings.color
                    it.thickness = (if (kind == Kind.Eraser) settings.eraserWidth else settings.penWidth) * density
                    it.keepScreenOn = settings.keepScreenOn
                    it.wholeLines = settings.wholeLines
                    it.hasGrid = settings.grid
                    // Reading them here is what makes this run again when they change
                    drawing.strokes
                    drawing.background
                    drawing.place
                    it.invalidate()
                },
            )
            val open = panel
            if (open != null) {
                // Touches between the parts must not draw on the canvas below
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(MaterialTheme.colorScheme.background).pointerInput(Unit) {}) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    when (open) {
                        Panel.Thickness -> ThicknessPanel(settings, kind == Kind.Eraser)
                        Panel.Color -> ColorPanel(stringResource(R.string.line_color), settings, settings.color) { settings.color = it }
                        Panel.Background -> ColorPanel(stringResource(R.string.background_color), settings, drawing.background) { new ->
                            messages.clear()
                            drawing.changeBackground(new)
                            // Lines that can't be seen would look like a broken app
                            if (settings.color == new) settings.color = readableOn(new)
                        }
                    }
                }
            }
            if (isFull) ShowBars(Modifier.align(Alignment.TopEnd)) { isFull = false }
            MessageBar(messages, Modifier.align(Alignment.BottomCenter))
        }
        if (isFull) return@Column
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth()) {
            fun toggle(which: Panel) {
                panel = if (panel == which) null else which
            }

            // The tool that is already chosen opens its thickness
            fun choose(new: Kind) {
                if (kind == new) toggle(Panel.Thickness) else panel = null
                onKind(new)
            }

            BarButton(stringResource(R.string.pen), { choose(Kind.Pen) }, kind == Kind.Pen) { BarIcon(Kind.Pen.icon) }
            BarButton(stringResource(R.string.eraser), { choose(Kind.Eraser) }, kind == Kind.Eraser) { BarIcon(Kind.Eraser.icon) }

            var choosesShape by remember { mutableStateOf(false) }
            val shapeLabel = stringResource(R.string.shape) + ", " + stringResource(lastShape.text)
            BarButton(shapeLabel, { panel = null; choosesShape = true }, kind.isShape) {
                BarIcon(lastShape.icon)
                ChoiceMenu(choosesShape, { choosesShape = false }) {
                    shapes.map { shape ->
                        Choice(shape.text, shape == kind) {
                            lastShape = shape
                            onKind(shape)
                        }
                    }
                }
            }
            BarButton(stringResource(R.string.thickness), { toggle(Panel.Thickness) }) { BarIcon(R.drawable.ic_thickness) }
            BarButton(stringResource(R.string.color), { toggle(Panel.Color) }) {
                Box(Modifier.size(22.dp).background(Color(settings.color)).border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant))
            }
        }
    }
}

// On the canvas, so it has the colors for marks on pictures: they can be seen on any background
@Composable
private fun ShowBars(modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(R.string.show_bars)
    Box(
        modifier.clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.size(56.dp),
        Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).background(Color(0x99111111)), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_full_screen_exit), null, Modifier.size(22.dp), Color(0xFFE6E6E6))
        }
    }
}

@Composable
private fun BarIcon(icon: Int) = Icon(painterResource(icon), null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurface)

// chosen: null = it isn't a tool, it opens something
@Composable
private fun RowScope.BarButton(label: String, onClick: () -> Unit, chosen: Boolean? = null, content: @Composable () -> Unit) {
    val press = if (chosen == null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(chosen, role = Role.Tab, onClick = onClick)
    }
    Row(
        Modifier.weight(1f).then(press).semantics { contentDescription = label }.heightIn(min = 60.dp).drawBehindLine(chosen == true),
        Arrangement.Center,
        Alignment.CenterVertically,
    ) { content() }
}
