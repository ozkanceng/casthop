package io.github.ozkanceng.yansit.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.ozkanceng.yansit.R
import io.github.ozkanceng.yansit.whiteboard.Tool
import io.github.ozkanceng.yansit.whiteboard.ToolChoice
import io.github.ozkanceng.yansit.whiteboard.Whiteboard
import io.github.ozkanceng.yansit.whiteboard.WhiteboardView
import io.github.ozkanceng.yansit.whiteboard.WhiteboardViewModel
import io.github.ozkanceng.yansit.whiteboard.Work
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Whiteboards on the tablet: the list, or the open one. It reaches the board through the usual screen mirroring. */
@Composable
fun WhiteboardScreen(onBack: () -> Unit, model: WhiteboardViewModel = viewModel()) {
    val context = LocalContext.current
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::importPdf)
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(model::importPhoto)
    }
    val openPdf = { pickPdf.launch(arrayOf("application/pdf")) }
    val openPhoto = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.save() }
    LaunchedEffect(model.shared) {
        model.shared?.let {
            model.shared = null
            sharePdf(context, it)
        }
    }

    val board = model.board
    if (board == null) {
        BackHandler(onBack = onBack)
        WhiteboardList(
            boards = model.boards,
            thumbnail = model::thumbnail,
            onBack = onBack,
            onNew = model::createBlank,
            onPdf = openPdf,
            onPhoto = openPhoto,
            onOpen = { model.open(it.id) },
            onDelete = { model.delete(it.id) },
        )
    } else {
        BackHandler(onBack = model::close)
        WhiteboardEditor(model, board, openPdf, openPhoto)
    }

    model.work?.let { WorkDialog(it, model::cancelWork) }
    model.problem?.let { text ->
        AlertDialog(
            onDismissRequest = { model.problem = null },
            confirmButton = { TextButton({ model.problem = null }) { Text(stringResource(R.string.action_ok)) } },
            text = { Text(stringResource(text), style = MaterialTheme.typography.bodyLarge) },
        )
    }
}

private fun sharePdf(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The preview of the share sheet needs the permission too.
    send.clipData = ClipData.newRawUri(file.name, uri)
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
private fun WorkDialog(work: Work, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = { },
        confirmButton = {
            if (work.cancellable) TextButton(onCancel) { Text(stringResource(R.string.action_cancel)) }
        },
        title = { Text(stringResource(work.label)) },
        text = {
            if (work.total > 0) {
                LinearProgressIndicator({ work.done / work.total.toFloat() }, Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
    )
}

// --- List ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhiteboardList(
    boards: List<Whiteboard>?,
    thumbnail: (Whiteboard) -> File,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onPdf: () -> Unit,
    onPhoto: () -> Unit,
    onOpen: (Whiteboard) -> Unit,
    onDelete: (Whiteboard) -> Unit,
) {
    var deleting by remember { mutableStateOf<Whiteboard?>(null) }
    deleting?.let { board ->
        ConfirmDialog(
            title = stringResource(R.string.whiteboard_delete_title, board.title),
            text = stringResource(R.string.whiteboard_delete_body),
            action = stringResource(R.string.whiteboard_delete),
            onConfirm = { onDelete(board) },
            onClose = { deleting = null },
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.whiteboard)) },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(220.dp),
                modifier = Modifier.widthIn(max = 1120.dp).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { NewWhiteboard(onNew, onPdf, onPhoto) }
                if (boards == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else {
                    if (boards.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(R.string.whiteboard_empty),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            )
                        }
                    }
                    items(boards, key = { it.id }) { board ->
                        WhiteboardCard(board, thumbnail(board), { onOpen(board) }, { deleting = board })
                    }
                }
            }
        }
    }
}

@Composable
private fun NewWhiteboard(onNew: () -> Unit, onPdf: () -> Unit, onPhoto: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onNew, Modifier.fillMaxWidth().heightIn(min = 72.dp)) {
            Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(
                stringResource(R.string.whiteboard_new),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val each = Modifier.weight(1f).heightIn(min = 56.dp)
            OutlinedButton(onPdf, each) {
                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null)
                Text(stringResource(R.string.whiteboard_open_pdf), Modifier.padding(start = 8.dp))
            }
            OutlinedButton(onPhoto, each) {
                Icon(Icons.Rounded.Image, contentDescription = null)
                Text(stringResource(R.string.whiteboard_open_photo), Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun WhiteboardCard(board: Whiteboard, thumbnail: File, onOpen: () -> Unit, onDelete: () -> Unit) {
    val picture by produceState<ImageBitmap?>(null, board.id, board.modifiedMs) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(thumbnail.path)?.asImageBitmap() }
    }
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        // Paper is white in the dark theme too.
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).background(Color.White)) {
            picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    board.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(
                        R.string.whiteboard_info,
                        pluralStringResource(R.plurals.whiteboard_pages, board.pages.size, board.pages.size),
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(board.modifiedMs)),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onDelete, Modifier.size(48.dp)) {
                Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.whiteboard_delete_desc, board.title))
            }
        }
    }
}

@Composable
private fun ConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton({
                onConfirm()
                onClose()
            }) { Text(action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

// --- Editor ---

@Composable
private fun WhiteboardEditor(model: WhiteboardViewModel, board: Whiteboard, onPdf: () -> Unit, onPhoto: () -> Unit) {
    val page = board.pages[board.currentPage]
    val ink = model.ink
    val pageText = stringResource(R.string.whiteboard_page_desc, board.currentPage + 1, board.pages.size)
    // The lines are not observable; this makes the buttons and the page follow them.
    val changes = model.changes
    val actions = EditorActions(
        canUndo = changes >= 0 && ink?.canUndo == true,
        canRedo = changes >= 0 && ink?.canRedo == true,
        canClear = changes >= 0 && ink?.strokes?.isNotEmpty() == true,
        onClose = model::close,
        onUndo = model::undo,
        onRedo = model::redo,
        onClear = model::clearPage,
        onPage = model::goTo,
        onAddPage = model::addPage,
        onDeletePage = model::deletePage,
        onPdf = onPdf,
        onPhoto = onPhoto,
        onShare = model::share,
        onPenOnly = model::choosePenOnly,
    )
    EditorFrame(board, model.tools, model.penOnly, model::choose, actions) { modifier ->
        AndroidView(
            factory = { WhiteboardView(it) },
            modifier = modifier.semantics { contentDescription = pageText },
            update = { view ->
                view.brush = model.tools.brush
                view.penOnly = model.penOnly
                view.onChanged = model::inkChanged
                view.onSettled = model::settled
                view.onSize = model::viewSize
                view.onStylus = model::stylusUsed
                if (changes >= 0) view.show(page, ink, model.backgrounds[page.id], model.detail)
            },
        )
    }
}

class EditorActions(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val canClear: Boolean = false,
    val onClose: () -> Unit = {},
    val onUndo: () -> Unit = {},
    val onRedo: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onPage: (Int) -> Unit = {},
    val onAddPage: () -> Unit = {},
    val onDeletePage: () -> Unit = {},
    val onPdf: () -> Unit = {},
    val onPhoto: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onPenOnly: (Boolean) -> Unit = {},
)

/** The tools around the page. One row where it fits, so that the page gets the height; else the pages have their own. */
@Composable
fun EditorFrame(
    board: Whiteboard,
    tools: ToolChoice,
    penOnly: Boolean,
    onTools: (ToolChoice) -> Unit,
    actions: EditorActions,
    canvas: @Composable (Modifier) -> Unit,
) {
    Scaffold { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val oneRow = maxWidth >= OneRowWidth
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(BarHeight), verticalAlignment = Alignment.CenterVertically) {
                    BarButton(R.string.action_back, Icons.AutoMirrored.Rounded.ArrowBack, onClick = actions.onClose)
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { ToolButtons(tools, onTools) }
                    if (oneRow) {
                        UndoButtons(actions)
                        BarDivider()
                        PageButtons(board, actions)
                    }
                    EditorMenu(board, penOnly, actions)
                }
                canvas(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        // A zoomed page would run over the tools.
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                if (!oneRow) {
                    Row(
                        Modifier.fillMaxWidth().height(BarHeight),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row { UndoButtons(actions) }
                        Row { PageButtons(board, actions) }
                    }
                }
            }
        }
    }
}

private val BarHeight = 56.dp

/** Tools, pages and menu side by side. */
private val OneRowWidth = 960.dp

@Composable
private fun BarButton(@StringRes label: Int, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(48.dp), enabled) { Icon(icon, stringResource(label)) }
}

@Composable
private fun BarDivider() {
    VerticalDivider(Modifier.height(32.dp).padding(horizontal = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun ToolButtons(tools: ToolChoice, onTools: (ToolChoice) -> Unit) {
    for ((tool, label, icon) in listOf(
        Triple(Tool.PEN, R.string.whiteboard_pen, Icons.Rounded.Edit),
        Triple(Tool.HIGHLIGHTER, R.string.whiteboard_highlighter, Icons.Rounded.BorderColor),
        Triple(Tool.ERASER, R.string.whiteboard_eraser, EraserIcon),
    )) {
        Choice(tools.tool == tool, stringResource(label), { onTools(tools.copy(tool = tool)) }) {
            Icon(icon, contentDescription = null)
        }
    }
    if (tools.tool != Tool.ERASER) {
        BarDivider()
        val names = if (tools.tool == Tool.HIGHLIGHTER) MarkerColorNames else PenColorNames
        tools.colors.forEachIndexed { i, color ->
            Choice(tools.color == i, stringResource(names[i]), { onTools(tools.withColor(i)) }) {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), CircleShape),
                )
            }
        }
    }
    BarDivider()
    WidthNames.forEachIndexed { i, name ->
        Choice(tools.width == i, stringResource(name), { onTools(tools.withWidth(i)) }) {
            Box(Modifier.size((7 + 6 * i).dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
        }
    }
}

private val PenColorNames = listOf(R.string.color_red, R.string.color_blue, R.string.color_green, R.string.color_black)
private val MarkerColorNames = listOf(R.string.color_yellow, R.string.color_green, R.string.color_pink, R.string.color_blue)
private val WidthNames = listOf(R.string.width_thin, R.string.width_medium, R.string.width_thick)

/** One of several: a ring and a tint show the chosen one, not the colour alone. */
@Composable
private fun Choice(selected: Boolean, label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .padding(3.dp)
            .clip(MaterialTheme.shapes.small)
            .then(
                if (selected) {
                    Modifier
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                } else {
                    Modifier
                },
            )
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun UndoButtons(actions: EditorActions) {
    BarButton(R.string.whiteboard_undo, Icons.AutoMirrored.Rounded.Undo, actions.canUndo, actions.onUndo)
    BarButton(R.string.whiteboard_redo, Icons.AutoMirrored.Rounded.Redo, actions.canRedo, actions.onRedo)
}

@Composable
private fun PageButtons(board: Whiteboard, actions: EditorActions) {
    var choosing by remember { mutableStateOf(false) }
    val at = board.currentPage
    if (choosing) PageDialog(board, actions.onPage) { choosing = false }
    BarButton(R.string.whiteboard_previous, Icons.AutoMirrored.Rounded.KeyboardArrowLeft, at > 0) { actions.onPage(at - 1) }
    val label = stringResource(R.string.whiteboard_page_desc, at + 1, board.pages.size)
    TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp), enabled = board.pages.size > 1) {
        Text(
            stringResource(R.string.whiteboard_page, at + 1, board.pages.size),
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
    BarButton(R.string.whiteboard_next, Icons.AutoMirrored.Rounded.KeyboardArrowRight, at < board.pages.lastIndex) {
        actions.onPage(at + 1)
    }
    BarButton(R.string.whiteboard_add_page, Icons.AutoMirrored.Rounded.NoteAdd, onClick = actions.onAddPage)
}

@Composable
private fun PageDialog(board: Whiteboard, onPage: (Int) -> Unit, onClose: () -> Unit) {
    var value by remember { mutableFloatStateOf(board.currentPage.toFloat()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.whiteboard_page_desc, value.roundToInt() + 1, board.pages.size)) },
        text = { Slider(value, { value = it }, valueRange = 0f..board.pages.lastIndex.toFloat()) },
        confirmButton = {
            TextButton({
                onPage(value.roundToInt())
                onClose()
            }) { Text(stringResource(R.string.whiteboard_go)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun EditorMenu(board: Whiteboard, penOnly: Boolean, actions: EditorActions) {
    var open by remember { mutableStateOf(false) }
    var deletingPage by remember { mutableStateOf(false) }
    if (deletingPage) {
        ConfirmDialog(
            title = stringResource(R.string.whiteboard_delete_page_title, board.currentPage + 1),
            text = stringResource(R.string.whiteboard_delete_body),
            action = stringResource(R.string.whiteboard_delete),
            onConfirm = actions.onDeletePage,
            onClose = { deletingPage = false },
        )
    }
    Box {
        BarButton(R.string.whiteboard_more, Icons.Rounded.MoreVert) { open = true }
        DropdownMenu(open, { open = false }) {
            val item: @Composable (Int, ImageVector, Boolean, () -> Unit) -> Unit = { label, icon, enabled, onClick ->
                DropdownMenuItem(
                    text = { Text(stringResource(label), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    enabled = enabled,
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            }
            item(R.string.whiteboard_add_pdf, Icons.Rounded.PictureAsPdf, true, actions.onPdf)
            item(R.string.whiteboard_add_photo, Icons.Rounded.Image, true, actions.onPhoto)
            item(R.string.whiteboard_share, Icons.Rounded.Share, true, actions.onShare)
            HorizontalDivider()
            item(R.string.whiteboard_clear_page, Icons.Rounded.LayersClear, actions.canClear, actions.onClear)
            item(R.string.whiteboard_delete_page, Icons.Rounded.DeleteOutline, board.pages.size > 1) { deletingPage = true }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.whiteboard_pen_only), style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(Icons.Rounded.Gesture, contentDescription = null) },
                trailingIcon = { if (penOnly) Icon(Icons.Rounded.Check, contentDescription = null) },
                modifier = Modifier.semantics { selected = penOnly },
                onClick = {
                    open = false
                    actions.onPenOnly(!penOnly)
                },
            )
        }
    }
}

/** The icon set has no eraser. */
private val EraserIcon: ImageVector by lazy {
    ImageVector.Builder("Eraser", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            // The body, tilted.
            moveTo(14.1f, 3.6f)
            lineTo(20.4f, 9.9f)
            curveTo(21.2f, 10.7f, 21.2f, 11.9f, 20.4f, 12.7f)
            lineTo(13.1f, 20f)
            lineTo(8.1f, 20f)
            lineTo(3.6f, 15.5f)
            curveTo(2.8f, 14.7f, 2.8f, 13.5f, 3.6f, 12.7f)
            lineTo(11.3f, 3.6f)
            curveTo(12.1f, 2.8f, 13.3f, 2.8f, 14.1f, 3.6f)
            close()
            // The rubber end is hollow.
            moveTo(8.9f, 18f)
            lineTo(12.3f, 18f)
            lineTo(14.2f, 16.1f)
            lineTo(8.2f, 10.1f)
            lineTo(5f, 14.1f)
            close()
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(15f, 18.2f)
            lineTo(21f, 18.2f)
            lineTo(21f, 20f)
            lineTo(13.2f, 20f)
            close()
        }
    }.build()
}
