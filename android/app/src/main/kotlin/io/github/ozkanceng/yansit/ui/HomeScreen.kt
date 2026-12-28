package io.github.ozkanceng.yansit.ui

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.ScreenShare
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.ozkanceng.yansit.R
import io.github.ozkanceng.yansit.data.AppSettings
import io.github.ozkanceng.yansit.data.BoardIdentity
import io.github.ozkanceng.yansit.data.RememberedBoard
import io.github.ozkanceng.yansit.data.UpdateBannerInfo
import io.github.ozkanceng.yansit.protocol.Bytes
import io.github.ozkanceng.yansit.sender.ConnectionQuality
import io.github.ozkanceng.yansit.sender.MirrorStats
import io.github.ozkanceng.yansit.stream.AudioState
import io.github.ozkanceng.yansit.stream.MirrorController
import io.github.ozkanceng.yansit.stream.MirrorError
import io.github.ozkanceng.yansit.stream.MirrorState
import io.github.ozkanceng.yansit.stream.NetworkDiagnostics
import io.github.ozkanceng.yansit.ui.theme.YansitTheme

/** Taps this soon after another board took the big card were meant for the one before. */
private const val SWAP_GUARD_MS = 600L

private const val LARGE_FONT_SCALE = 1.5f

/** Ana ekran eylemleri. */
class HomeActions(
    val onScan: () -> Unit,
    val onCode: () -> Unit,
    val onManualIp: () -> Unit,
    val onBoard: (RememberedBoard) -> Unit,
    val onToggleFavorite: (RememberedBoard) -> Unit,
    val onRename: (RememberedBoard, String?) -> Unit,
    val onForget: (RememberedBoard) -> Unit,
    val onRetry: () -> Unit,
    val onStop: () -> Unit,
    val onPause: () -> Unit,
    val onResume: () -> Unit,
    val onDismiss: () -> Unit,
    val onSettings: () -> Unit,
    val onGuide: () -> Unit,
    val onWhiteboard: () -> Unit,
)

/**
 * Ana ekran. Boştayken son tahta büyük kartta ve tek dokunuşla yansıtma; kayıtlı tahta yoksa ilk bağlantı adımları.
 * Bağlantı sürerken tek bir durum sütunu gösterilir. Geniş ekranda (yatay tablet) boş görünüm iki sütuna ayrılır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: MirrorState,
    boards: List<RememberedBoard>,
    versionName: String,
    actions: HomeActions,
    onlineFingerprints: Set<Bytes> = emptySet(),
    updateInfo: UpdateBannerInfo? = null,
    onUpdateNow: () -> Unit = {},
    onUpdateSkip: () -> Unit = {},
    onUpdateDismiss: () -> Unit = {},
) {
    val idle = state is MirrorState.Idle || state is MirrorState.Ended
    var renaming by remember { mutableStateOf<RememberedBoard?>(null) }
    var showingUpdateSheet by remember { mutableStateOf(false) }

    if (showingUpdateSheet && updateInfo != null) {
        UpdateDetailsSheet(
            info = updateInfo,
            onUpdateNow = {
                showingUpdateSheet = false
                onUpdateNow()
            },
            onSkipVersion = {
                showingUpdateSheet = false
                onUpdateSkip()
            },
            onDismiss = { showingUpdateSheet = false },
        )
    }

    renaming?.let { board ->
        RenameBoardDialog(
            rawName = board.name,
            currentNickname = board.nickname,
            onSave = { newName ->
                actions.onRename(board, newName)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(32.dp))
                        Text(stringResource(R.string.app_name), color = MaterialTheme.colorScheme.primary)
                    }
                },
                actions = {
                    if (idle) {
                        IconButton(onClick = actions.onGuide) {
                            Icon(Icons.AutoMirrored.Rounded.HelpOutline, stringResource(R.string.action_guide))
                        }
                        IconButton(onClick = actions.onSettings) {
                            Icon(Icons.Rounded.Settings, stringResource(R.string.action_settings))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (idle) {
                ConnectView(
                    state = state,
                    boards = boards,
                    onlineFingerprints = onlineFingerprints,
                    versionName = versionName,
                    actions = actions,
                    onRequestRename = { renaming = it },
                    wide = maxWidth >= WideLayoutWidth,
                    updateInfo = updateInfo,
                    onOpenUpdateDetails = { showingUpdateSheet = true },
                    onUpdateNow = onUpdateNow,
                    onUpdateDismiss = onUpdateDismiss,
                )
            } else {
                SessionView(state, actions)
            }
        }
    }
}

/** Bağlantı yokken gösterilen görünüm: hata kartı, son tahta, diğer tahtalar ve yeni tahta yolları. */
@Composable
private fun ConnectView(
    state: MirrorState,
    boards: List<RememberedBoard>,
    onlineFingerprints: Set<Bytes>,
    versionName: String,
    actions: HomeActions,
    onRequestRename: (RememberedBoard) -> Unit,
    wide: Boolean,
    updateInfo: UpdateBannerInfo? = null,
    onOpenUpdateDetails: () -> Unit = {},
    onUpdateNow: () -> Unit = {},
    onUpdateDismiss: () -> Unit = {},
) {
    val ended = state as? MirrorState.Ended
    val notices: @Composable () -> Unit = {
        UpdateBanner(
            info = updateInfo,
            onOpenDetails = onOpenUpdateDetails,
            onUpdateNow = onUpdateNow,
            onDismiss = onUpdateDismiss,
        )
        // An error comes first, with the way out.
        if (ended != null) {
            ConnectionErrorCard(
                error = ended.error,
                detail = ended.detail,
                onRetry = actions.onRetry,
                onGuide = actions.onGuide,
                onManualIp = actions.onManualIp,
                onDismiss = actions.onDismiss,
            )
            if (ended.error != null) {
                TextButton(onClick = actions.onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        }
    }
    val version: @Composable () -> Unit = {
        Text(
            text = stringResource(R.string.home_version, versionName),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val primary = boards.firstOrNull()
    val first: @Composable () -> Unit = {
        notices()
        if (primary == null) {
            Welcome(actions, showIllustration = ended?.error == null)
        } else {
            PrimaryBoardCard(
                board = primary,
                online = primary.fingerprint in onlineFingerprints,
                actions = actions,
                onRename = { onRequestRename(primary) },
            )
        }
    }
    val whiteboard: @Composable () -> Unit = {
        NavigationCard(
            title = stringResource(R.string.whiteboard),
            subtitle = stringResource(R.string.whiteboard_link_desc),
            icon = Icons.Rounded.Draw,
            onClick = actions.onWhiteboard,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val second: @Composable () -> Unit = {
        if (primary == null) {
            SectionCard(stringResource(R.string.guide_quick_title), Modifier.fillMaxWidth()) {
                StepList(GuideSteps.qr)
            }
            whiteboard()
            NavigationCard(
                title = stringResource(R.string.action_guide),
                subtitle = stringResource(R.string.guide_link_desc),
                icon = Icons.AutoMirrored.Rounded.HelpOutline,
                onClick = actions.onGuide,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            if (boards.size > 1) {
                SectionTitle(R.string.home_other_boards)
                for (b in boards.drop(1)) {
                    // Rows keep their identity (an open menu) when a board that came online changes the order.
                    key(b.fingerprint) {
                        BoardRow(
                            board = b,
                            online = b.fingerprint in onlineFingerprints,
                            actions = actions,
                            onRename = { onRequestRename(b) },
                        )
                    }
                }
            }
            SectionTitle(R.string.home_new_board)
            NewBoardButtons(actions, withQr = true)
            whiteboard()
        }
        version()
    }
    if (wide) {
        Row(Modifier.widthIn(max = 1120.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            for (column in listOf(first, second)) {
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) { column() }
            }
        }
    } else {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            first()
            second()
        }
    }
}

@Composable
private fun SectionTitle(@StringRes title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).semantics { heading() },
    )
}

/** No board yet: what the app does and the one button to begin with. */
@Composable
private fun Welcome(actions: HomeActions, showIllustration: Boolean) {
    if (showIllustration) {
        MirrorIllustration(Modifier.widthIn(max = 260.dp).fillMaxWidth())
        Text(
            stringResource(R.string.home_tagline),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    BigButton(R.string.action_connect, Icons.Rounded.QrCodeScanner, actions.onScan, Modifier.fillMaxWidth())
    NewBoardButtons(actions, withQr = false)
    ContentChoice()
}

/** The ways to a board that is not remembered, equally wide. */
@Composable
private fun NewBoardButtons(actions: HomeActions, withQr: Boolean) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val each = Modifier.weight(1f).fillMaxHeight()
        if (withQr) {
            WayButton(R.string.home_way_qr, R.string.action_scan_qr, Icons.Rounded.QrCodeScanner, actions.onScan, each)
        }
        WayButton(R.string.home_way_code, R.string.action_code, ImageVector.vectorResource(R.drawable.ic_board_code), actions.onCode, each)
        WayButton(R.string.home_way_ip, R.string.action_manual_ip, Icons.Rounded.Lan, actions.onManualIp, each)
    }
}

@Composable
private fun WayButton(
    @StringRes label: Int,
    @StringRes description: Int,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val spoken = stringResource(description)
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 80.dp).semantics { contentDescription = spoken },
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(8.dp),
    ) {
        Column(
            Modifier.clearAndSetSemantics { },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        }
    }
}

/** What the next connection sends, whichever way it is made. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContentChoice() {
    val context = LocalContext.current
    val settings = remember(context) { AppSettings(context) }
    var camera by remember { mutableStateOf(settings.cameraMode) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.home_content_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            for ((index, isCamera) in listOf(false, true).withIndex()) {
                SegmentedButton(
                    selected = camera == isCamera,
                    onClick = {
                        camera = isCamera
                        settings.cameraMode = isCamera
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    modifier = Modifier.heightIn(min = 52.dp),
                    icon = {
                        Icon(
                            if (isCamera) Icons.Rounded.PhotoCamera else Icons.AutoMirrored.Rounded.ScreenShare,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    label = {
                        Text(
                            stringResource(if (isCamera) R.string.home_content_camera else R.string.home_content_screen),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                )
            }
        }
        if (camera) {
            Text(stringResource(R.string.camera_mode_desc), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The board of this lesson: the one on this network, else the favourite or last used one. */
@Composable
private fun PrimaryBoardCard(
    board: RememberedBoard,
    online: Boolean,
    actions: HomeActions,
    onRename: () -> Unit,
) {
    // A board that comes online takes this place, maybe under a finger already on its way: that tap must not mirror
    // to another classroom.
    val shownSince = remember(board.fingerprint) { SystemClock.uptimeMillis() }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    boardKindIcon(board.kind),
                    contentDescription = null,
                    modifier = Modifier.padding(top = 4.dp).size(36.dp),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        board.displayName,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    BoardSubtitle(board, MaterialTheme.colorScheme.onPrimaryContainer)
                    if (online) OnlineBadge()
                }
                BoardMenu(board, actions, onRename)
            }
            ContentChoice()
            BigButton(
                R.string.home_mirror,
                Icons.Rounded.PlayArrow,
                { if (SystemClock.uptimeMillis() - shownSince >= SWAP_GUARD_MS) actions.onBoard(board) },
                Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Another remembered board: one tap mirrors to it, the rest is in its menu. */
@Composable
private fun BoardRow(board: RememberedBoard, online: Boolean, actions: HomeActions, onRename: () -> Unit) {
    // Large text needs the width for the name.
    val largeText = LocalDensity.current.fontScale >= LARGE_FONT_SCALE
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClickLabel = stringResource(R.string.home_mirror)) { actions.onBoard(board) }
                    .heightIn(min = 64.dp)
                    .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    boardKindIcon(board.kind),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        board.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = if (largeText) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    BoardSubtitle(board, MaterialTheme.colorScheme.onSurfaceVariant)
                    if (online && largeText) OnlineBadge()
                }
                if (online && !largeText) OnlineBadge()
            }
            BoardMenu(board, actions, onRename)
        }
    }
}

/** Address and short id: boards of one school often share a name. */
@Composable
private fun BoardSubtitle(board: RememberedBoard, color: Color) {
    val text = remember(board) { BoardIdentity.subtitle(board.hosts, board.fingerprint, board.name, board.nickname) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (board.favorite) {
            Icon(
                Icons.Rounded.Star,
                contentDescription = stringResource(R.string.board_favorite_tag),
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = color,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OnlineBadge() {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary))
            Text(stringResource(R.string.board_online_badge), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun BoardMenu(board: RememberedBoard, actions: HomeActions, onRename: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.board_menu_desc, board.displayName))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val item: @Composable (Int, ImageVector, () -> Unit) -> Unit = { label, icon, onClick ->
                DropdownMenuItem(
                    text = { Text(stringResource(label), style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = {
                        open = false
                        onClick()
                    },
                )
            }
            if (board.favorite) {
                item(R.string.board_menu_unfavorite, Icons.Rounded.StarOutline) { actions.onToggleFavorite(board) }
            } else {
                item(R.string.board_menu_favorite, Icons.Rounded.Star) { actions.onToggleFavorite(board) }
            }
            item(R.string.action_rename, Icons.Rounded.Edit, onRename)
            item(R.string.board_forget, Icons.Rounded.DeleteOutline) { actions.onForget(board) }
        }
    }
}

/** Bağlantı kurulurken ve yansıtma sürerken gösterilen sütun. */
@Composable
private fun SessionView(state: MirrorState, actions: HomeActions) {
    val context = LocalContext.current
    var batteryBannerDismissed by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.widthIn(max = 560.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val width = Modifier.fillMaxWidth()
        when (state) {
            is MirrorState.Connecting,
            is MirrorState.WaitingApproval,
            is MirrorState.AwaitingConsent,
            is MirrorState.Starting,
            -> ConnectionStepperCard(state = state, onCancel = actions.onStop, modifier = width)

            is MirrorState.Mirroring -> {
                MirroringCard(state, width)
                if (state.paused) {
                    BigButton(R.string.action_resume, Icons.Rounded.PlayArrow, actions.onResume, width)
                } else {
                    FilledTonalButton(onClick = actions.onPause, modifier = width.heightIn(min = 64.dp)) {
                        ButtonLabel(R.string.action_pause, Icons.Rounded.Pause)
                    }
                }
                // The camera is mirrored instead of the screen then: nobody would see the whiteboard.
                if (state.cameraSize == null) {
                    OutlinedButton(onClick = actions.onWhiteboard, modifier = width.heightIn(min = 56.dp)) {
                        ButtonLabel(R.string.whiteboard, Icons.Rounded.Draw)
                    }
                }
                BigButton(R.string.action_stop_mirroring, Icons.Rounded.Stop, actions.onStop, width, destructive = true)
                OutlinedButton(onClick = actions.onSettings, modifier = width.heightIn(min = 56.dp)) {
                    ButtonLabel(R.string.action_settings, Icons.Rounded.Settings)
                }
                val batteryRestricted = remember(batteryBannerDismissed) {
                    !NetworkDiagnostics.isIgnoringBatteryOptimizations(context)
                }
                if (batteryRestricted && !batteryBannerDismissed) {
                    BatteryOptBanner(
                        onOpenSettings = {
                            runCatching { context.startActivity(NetworkDiagnostics.batteryOptimizationSettingsIntent()) }
                        },
                        onDismiss = { batteryBannerDismissed = true },
                    )
                }
            }

            MirrorState.Idle, is MirrorState.Ended -> Unit
        }
    }
}

@Composable
private fun BatteryOptBanner(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    Icons.Rounded.BatteryAlert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    stringResource(R.string.battery_opt_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                stringResource(R.string.battery_opt_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.battery_opt_action))
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_ok))
                }
            }
        }
    }
}

@Composable
private fun ButtonLabel(@StringRes label: Int, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null)
        Text(
            stringResource(label),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BigButton(
    @StringRes label: Int,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier,
    destructive: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 72.dp),
        colors = if (destructive) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )
        } else {
            ButtonDefaults.buttonColors()
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun MirroringCard(state: MirrorState.Mirroring, modifier: Modifier) {
    Card(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconBadge(Icons.Rounded.Tv)
                Text(
                    stringResource(R.string.state_mirroring, state.board),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                if (!state.reconnecting && !state.paused) {
                    LivePillBadge()
                }
            }
            when {
                state.reconnecting -> Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(R.string.state_reconnecting),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                state.paused -> Text(
                    stringResource(R.string.state_paused),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.secondary,
                )
                state.stats != null -> {
                    QualityBadgeAndAlerts(state.stats, state.onHotspot)
                    StatGrid(state.stats)
                }
            }
            state.cameraSize?.let { size ->
                CameraPreview(size, MirrorController::setCameraPreview, Modifier.fillMaxWidth())
                if (state.canSwitchCamera) {
                    OutlinedButton(
                        onClick = MirrorController::switchCamera,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    ) { Text(stringResource(R.string.action_switch_camera)) }
                }
            }
            if (!state.reconnecting) {
                Text(
                    stringResource(audioText(state.audio)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.audio == AudioState.ON) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.secondary,
                )
            }
            Text(
                stringResource(R.string.mirroring_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Canlı yayın göstergesi: hafif nabızlı yeşil nokta + "Canlı" etiketi. */
@Composable
private fun LivePillBadge() {
    val pulse by rememberInfiniteTransition(label = "live-pill").animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "live-dot-alpha",
    )
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .alpha(pulse)
                    .background(MaterialTheme.colorScheme.tertiary),
            )
            Text(
                stringResource(R.string.state_live),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    }
}

/** Canlı bağlantı kalitesi göstergesi (ping, kayıp, gecikme, otomatik kalite düşümü + 5 GHz önerisi). */
@Composable
private fun QualityBadgeAndAlerts(stats: MirrorStats, onHotspot: Boolean) {
    val (label, color) = when {
        stats.autoLowered -> R.string.quality_auto_lowered to MaterialTheme.colorScheme.secondary
        stats.quality == ConnectionQuality.POOR -> R.string.quality_poor to MaterialTheme.colorScheme.error
        stats.quality == ConnectionQuality.FAIR -> R.string.quality_fair to MaterialTheme.colorScheme.secondary
        else -> R.string.quality_good to MaterialTheme.colorScheme.tertiary
    }
    Text(stringResource(label), style = MaterialTheme.typography.titleMedium, color = color)

    val showWeakBanner = stats.autoLowered || stats.quality == ConnectionQuality.POOR
    if (showWeakBanner) {
        val context = LocalContext.current
        val on24GHz = remember(showWeakBanner) { NetworkDiagnostics.onWifi24GHz(context) }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = if (stats.quality == ConnectionQuality.POOR) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            },
            contentColor = if (stats.quality == ConnectionQuality.POOR) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.quality_weak_banner),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                when {
                    onHotspot -> Text(
                        stringResource(R.string.quality_hint_hotspot),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    on24GHz == true -> Text(
                        stringResource(R.string.quality_hint_24ghz),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatGrid(stats: MirrorStats) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                R.string.stat_latency,
                stringResource(R.string.stat_latency_value, stats.latencyMs?.toString() ?: "–"),
                Modifier.weight(1f),
            )
            StatTile(
                R.string.stat_ping,
                stringResource(R.string.stat_latency_value, stats.rttMs?.toString() ?: "–"),
                Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                R.string.stat_loss,
                stringResource(R.string.stat_loss_value, stats.lossPercent),
                Modifier.weight(1f),
            )
            StatTile(
                R.string.stat_bitrate,
                stringResource(R.string.stat_bitrate_value, stats.bitrateBps / 1_000_000.0),
                Modifier.weight(1f),
            )
        }
        StatTile(
            R.string.stat_resolution,
            stringResource(R.string.stat_resolution_value, stats.width, stats.height),
            Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun StatTile(@StringRes label: Int, value: String, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(12.dp)) {
            Text(
                stringResource(label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
    }
}

private fun audioText(a: AudioState): Int = when (a) {
    AudioState.ON -> R.string.audio_on
    AudioState.OFF_SETTING -> R.string.audio_off_setting
    AudioState.OFF_BOARD -> R.string.audio_off_board
    AudioState.OFF_PERMISSION -> R.string.audio_off_permission
    AudioState.OFF_CAMERA -> R.string.audio_off_camera
    AudioState.UNSUPPORTED -> R.string.audio_unsupported
    AudioState.FAILED -> R.string.audio_failed
}

private val previewActions = HomeActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {}, {}, {}, {}, {})
private val previewBoard = RememberedBoard(
    name = "etap",
    hosts = listOf("192.168.43.102"),
    port = 47800,
    fingerprint = Bytes.fromHex("a4f2" + "00".repeat(30)),
    keyId = Bytes.fromHex("00".repeat(16)),
    pairKey = Bytes.fromHex("00".repeat(32)),
    lastUsedMs = 0,
    nickname = "9-B Matematik",
    favorite = true,
    kind = "board",
)

@Preview(showBackground = true, widthDp = 800, heightDp = 700)
@Composable
private fun HomeIdlePreview() {
    YansitTheme { HomeScreen(MirrorState.Idle, listOf(previewBoard), "0.1.0", previewActions) }
}

@Preview(showBackground = true, widthDp = 800, heightDp = 640)
@Composable
private fun HomeMirroringPreview() {
    YansitTheme {
        HomeScreen(
            MirrorState.Mirroring(
                board = "9-B Matematik",
                stats = MirrorStats(42, 59.8, 16_000_000, 0, 1728, 1072, rttMs = 14, lossPercent = 0.0),
            ),
            emptyList(),
            "0.1.0",
            previewActions,
        )
    }
}

@Preview(showBackground = true, widthDp = 800, heightDp = 700)
@Composable
private fun HomeErrorPreview() {
    YansitTheme { HomeScreen(MirrorState.Ended("etap", MirrorError.CLIENT_ISOLATION), emptyList(), "0.1.0", previewActions) }
}
