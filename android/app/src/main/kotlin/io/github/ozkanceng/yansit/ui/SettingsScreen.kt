package io.github.ozkanceng.yansit.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.ozkanceng.yansit.R
import io.github.ozkanceng.yansit.data.AppSettings
import io.github.ozkanceng.yansit.data.UpdateBannerInfo
import io.github.ozkanceng.yansit.data.UpdateStatusUi
import io.github.ozkanceng.yansit.sender.Preset
import io.github.ozkanceng.yansit.sender.StreamOverrides
import io.github.ozkanceng.yansit.stream.NetworkDiagnostics

/** Ayarlar ekranında gösterilecek, cihazın gerçekten desteklediği seçenekler. */
data class SettingsOptions(
    val longSides: List<Int>,
    val fps: List<Int>,
    val maxBitratesBps: List<Long>,
)

@Composable
fun SettingsScreen(
    preset: Preset,
    overrides: StreamOverrides,
    options: SettingsOptions,
    audioEnabled: Boolean,
    hevcAvailable: Boolean,
    hevcEnabled: Boolean,
    onChange: (Preset, StreamOverrides) -> Unit,
    onAudioChange: (Boolean) -> Unit,
    onHevcChange: (Boolean) -> Unit,
    onLatency: () -> Unit,
    onBack: () -> Unit,
    mirroring: Boolean = false,
    versionName: String = "",
    autoCheckUpdates: Boolean = true,
    onAutoCheckUpdatesChange: (Boolean) -> Unit = {},
    checkingUpdates: Boolean = false,
    updateStatus: UpdateStatusUi? = null,
    availableUpdate: UpdateBannerInfo? = null,
    onCheckUpdatesNow: () -> Unit = {},
    onOpenUpdate: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var audio by remember { mutableStateOf(audioEnabled) }
    var hevc by remember { mutableStateOf(hevcEnabled) }
    var autoUpdates by remember { mutableStateOf(autoCheckUpdates) }
    var current by remember { mutableStateOf(preset) }
    var adv by remember { mutableStateOf(overrides) }
    var batteryUnrestricted by remember { mutableStateOf(NetworkDiagnostics.isIgnoringBatteryOptimizations(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryUnrestricted = NetworkDiagnostics.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun update(p: Preset = current, o: StreamOverrides = adv) {
        current = p
        adv = o
        onChange(p, o)
    }

    val quality: @Composable () -> Unit = {
        if (mirroring) NextSessionNote()
        SectionCard(stringResource(R.string.settings_quality), Modifier.fillMaxWidth(), Icons.Rounded.HighQuality) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PresetTile(Preset.BEST, R.string.preset_best, R.string.preset_best_desc, current) { update(p = it) }
                PresetTile(Preset.BALANCED, R.string.preset_balanced, R.string.preset_balanced_desc, current) { update(p = it) }
                PresetTile(Preset.WEAK_NETWORK, R.string.preset_weak, R.string.preset_weak_desc, current) { update(p = it) }
                PresetTile(Preset.ULTRA_LOW, R.string.preset_ultra_low, R.string.preset_ultra_low_desc, current) { update(p = it) }
            }
        }
    }
    val rest: @Composable () -> Unit = {
        SettingsCard {
            SwitchRow(R.string.settings_audio, R.string.settings_audio_desc, audio, Icons.AutoMirrored.Rounded.VolumeUp) {
                audio = it
                onAudioChange(it)
            }
        }
        BatteryCard(batteryUnrestricted) {
            runCatching { context.startActivity(NetworkDiagnostics.batteryOptimizationSettingsIntent()) }
        }
        AdvancedCard(
            overrides = adv,
            options = options,
            hevc = hevc.takeIf { hevcAvailable },
            onChange = { update(o = it) },
            onHevcChange = {
                hevc = it
                onHevcChange(it)
            },
        )
        SettingsCard {
            SwitchRow(R.string.settings_auto_updates, R.string.settings_auto_updates_desc, autoUpdates, Icons.Rounded.SystemUpdate) {
                autoUpdates = it
                onAutoCheckUpdatesChange(it)
            }
            HorizontalDivider()
            UpdateStatusRow(versionName, checkingUpdates, updateStatus, availableUpdate, onCheckUpdatesNow, onOpenUpdate)
        }
        NavigationCard(
            title = stringResource(R.string.settings_latency),
            icon = Icons.Rounded.Speed,
            onClick = onLatency,
            subtitle = stringResource(R.string.settings_latency_desc),
        )
    }

    SubScreen(stringResource(R.string.action_settings), onBack, maxContentWidth = 1120.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (maxWidth >= WideLayoutWidth) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { quality() }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { rest() }
                }
            } else {
                Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    quality()
                    rest()
                }
            }
        }
    }
}

/** Settings are read when mirroring starts. */
@Composable
private fun NextSessionNote() {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.Info, contentDescription = null)
            Text(stringResource(R.string.settings_next_session), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** A card without a title of its own: its rows say what they are. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
private fun RowText(title: String, desc: String, modifier: Modifier = Modifier, descColor: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(desc, style = MaterialTheme.typography.bodyMedium, color = descColor)
    }
}

@Composable
private fun SwitchRow(
    @StringRes title: Int,
    @StringRes desc: Int,
    checked: Boolean,
    icon: ImageVector? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) IconBadge(icon)
        RowText(stringResource(title), stringResource(desc), Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** One quality: how strong a network it needs, when to choose it and its frame rate. */
@Composable
private fun PresetTile(value: Preset, @StringRes title: Int, @StringRes desc: Int, selected: Preset, onSelect: (Preset) -> Unit) {
    val chosen = value == selected
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .selectable(selected = chosen, onClick = { onSelect(value) }, role = Role.RadioButton),
        shape = MaterialTheme.shapes.medium,
        color = if (chosen) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (chosen) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else colors.outlineVariant),
    ) {
        Row(
            Modifier.heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SignalBars(filled = Preset.entries.size - value.ordinal, color = if (chosen) colors.onPrimaryContainer else colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                    if (value == AppSettings.DEFAULT_PRESET) RecommendedTag()
                }
                Text(
                    stringResource(desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (chosen) colors.onPrimaryContainer else colors.onSurfaceVariant,
                )
            }
            Text(stringResource(R.string.option_fps, value.screenFps), style = MaterialTheme.typography.labelLarge)
            Icon(
                if (chosen) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (chosen) colors.primary else colors.outline,
            )
        }
    }
}

@Composable
private fun RecommendedTag() {
    Text(
        stringResource(R.string.settings_recommended),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.tertiaryContainer, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Decorative: the network a preset needs, as four rising bars. */
@Composable
private fun SignalBars(filled: Int, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val bar = size.width / 5.5f
        for (i in 0 until 4) {
            val height = size.height * (0.4f + 0.2f * i)
            drawRoundRect(
                color = if (i < filled) color else color.copy(alpha = 0.25f),
                topLeft = Offset(i * bar * 1.5f, size.height - height),
                size = Size(bar, height),
                cornerRadius = CornerRadius(bar / 3),
            )
        }
    }
}

@Composable
private fun BatteryCard(unrestricted: Boolean, onOpenSettings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconBadge(if (unrestricted) Icons.Rounded.BatteryFull else Icons.Rounded.BatteryAlert)
            RowText(
                stringResource(R.string.settings_power),
                stringResource(if (unrestricted) R.string.settings_battery_ok else R.string.settings_battery_restricted),
                Modifier.weight(1f),
                if (unrestricted) colors.tertiary else colors.secondary,
            )
        }
        if (!unrestricted) {
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.battery_opt_action))
            }
        }
    }
}

/** Closed, it says what is set; most teachers never need to open it. [hevc] is null without a hardware encoder. */
@Composable
private fun AdvancedCard(
    overrides: StreamOverrides,
    options: SettingsOptions,
    hevc: Boolean?,
    onChange: (StreamOverrides) -> Unit,
    onHevcChange: (Boolean) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    val set = listOfNotNull(
        overrides.longSide?.let { stringResource(R.string.option_long_side, it) },
        overrides.fps?.let { stringResource(R.string.option_fps, it) },
        overrides.maxBitrateBps?.let { stringResource(R.string.option_mbps, (it / 1_000_000).toInt()) },
        "H.265".takeIf { hevc == true },
    )
    SettingsCard {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button) { open = !open }
                .semantics { stateDescription = state },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconBadge(Icons.Rounded.Tune)
            RowText(
                stringResource(R.string.settings_advanced),
                if (set.isEmpty()) stringResource(R.string.option_auto) else set.joinToString(" · "),
                Modifier.weight(1f),
            )
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
        }
        if (open) {
            Text(
                stringResource(R.string.settings_advanced_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ChoiceRow(R.string.settings_resolution, options.longSides, overrides.longSide, { stringResource(R.string.option_long_side, it) }) {
                onChange(overrides.copy(longSide = it))
            }
            ChoiceRow(R.string.settings_fps, options.fps, overrides.fps, { stringResource(R.string.option_fps, it) }) {
                onChange(overrides.copy(fps = it))
            }
            ChoiceRow(
                R.string.settings_bitrate,
                options.maxBitratesBps,
                overrides.maxBitrateBps,
                { stringResource(R.string.option_mbps, (it / 1_000_000).toInt()) },
            ) { onChange(overrides.copy(maxBitrateBps = it)) }
            // Desteklenmeyen seçenek gösterilmez: tablette donanım H.265 kodlayıcı yoksa anahtar da yok.
            if (hevc != null) {
                HorizontalDivider()
                SwitchRow(R.string.settings_hevc, R.string.settings_hevc_desc, hevc, onChange = onHevcChange)
            }
            if (overrides != StreamOverrides()) {
                OutlinedButton(onClick = { onChange(StreamOverrides()) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.settings_advanced_reset))
                }
            }
        }
    }
}

@Composable
private fun UpdateStatusRow(
    versionName: String,
    checking: Boolean,
    status: UpdateStatusUi?,
    available: UpdateBannerInfo?,
    onCheck: () -> Unit,
    onOpen: () -> Unit,
) {
    val text = when (status) {
        UpdateStatusUi.Checking -> stringResource(R.string.update_checking)
        is UpdateStatusUi.Available -> stringResource(R.string.update_status_available, status.version)
        is UpdateStatusUi.UpToDate -> stringResource(R.string.update_status_up_to_date, status.version)
        UpdateStatusUi.Failed -> stringResource(R.string.update_status_failed)
        null -> stringResource(R.string.home_version, versionName)
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (available != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
        )
        OutlinedButton(onClick = onCheck, enabled = !checking, modifier = Modifier.heightIn(min = 52.dp)) {
            Text(stringResource(R.string.update_check_now))
        }
    }
    if (available != null) {
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(if (available.fromPlayStore) R.string.update_action_play else R.string.update_action_download))
        }
    }
}

/** "Otomatik" + desteklenen değerler. Desteklenmeyen değerler hiç gösterilmez. */
@Composable
private fun <T : Any> ChoiceRow(
    @StringRes label: Int,
    values: List<T>,
    selected: T?,
    format: @Composable (T) -> String,
    onSelect: (T?) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(stringResource(R.string.option_auto)) })
            for (v in values) {
                FilterChip(selected = selected == v, onClick = { onSelect(v) }, label = { Text(format(v)) })
            }
        }
    }
}
