package com.manikant.valo.feature.settings.impl.brain

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.ai.modelstore.DeviceCheck
import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.ai.modelstore.LiteCause
import com.manikant.valo.ai.modelstore.ModelCatalog
import com.manikant.valo.ai.modelstore.ModelSettings
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.motion.RollingText
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.ValoVisualTier
import com.manikant.valo.core.designsystem.theme.withTabularFigures
import com.manikant.valo.feature.settings.impl.R
import com.manikant.valo.feature.settings.impl.withTick
import org.koin.compose.viewmodel.koinViewModel

/**
 * T-05 Valo's brain (APP_SPEC §8.7), minimal for #46: the download's size up front, its status
 * and progress, download / cancel / delete, the Wi-Fi-only switch, Valo Lite, the device check
 * and the licence notice. The O-05 explainer and answer settings come with onboarding (#44).
 */
@Composable
internal fun BrainRouteScreen(onBack: () -> Unit) {
    val viewModel: BrainViewModel = koinViewModel()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    BrainScreen(
        ui = ui,
        onBack = onBack,
        onDownload = viewModel::download,
        onCancel = viewModel::cancel,
        onDelete = viewModel::delete,
        onAllowMobileDataChange = viewModel::setAllowMobileData,
        onUseLiteChange = viewModel::setUseLite,
    )
}

@Composable
internal fun BrainScreen(
    ui: BrainUiState,
    onBack: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onAllowMobileDataChange: (Boolean) -> Unit,
    onUseLiteChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.brain_title),
        onBack = onBack,
        modifier = modifier.testTag(BRAIN_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter)
                .padding(bottom = ValoTheme.spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            // The cards rise in one after another.
            var rise = 0
            StatusCard(ui, onDownload, onCancel, onDelete, Modifier.riseIn(rise++))
            ui.device?.let { DeviceCard(it, Modifier.riseIn(rise++)) }
            ChoicesCard(ui.settings, ui.state, onAllowMobileDataChange, onUseLiteChange, Modifier.riseIn(rise++))
            LicenceCard(ui, Modifier.riseIn(rise))
        }
    }
}

@Composable
private fun StatusCard(
    ui: BrainUiState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val size = fileSize(ui.model.integrity.sizeBytes)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    ValoCard(modifier.fillMaxWidth()) {
        // The bar and buttons come and go with the state: the card grows and shrinks smoothly.
        Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg)) {
            Text(
                text = ui.model.displayName,
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.titleMd,
            )
            Text(
                text = stringResource(R.string.brain_size, size),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            StatusLine(
                text = statusText(ui.state, ui.model.integrity.sizeBytes),
                rolling = ui.state is ModelState.Downloading,
            )
            when (val state = ui.state) {
                is ModelState.Downloading -> DownloadBar(state.fraction)

                ModelState.Verifying -> LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ValoTheme.colors.accent.fill,
                    trackColor = ValoTheme.colors.surface.quiet,
                )

                else -> Unit
            }
            Actions(ui.state, onDownload, onCancel, onDelete = { confirmDelete = true })
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.brain_delete_title)) },
            text = { Text(stringResource(R.string.brain_delete_body, size)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text(stringResource(R.string.brain_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.brain_keep)) }
            },
        )
    }
}

@Composable
private fun Actions(state: ModelState, onDownload: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        when (state) {
            is ModelState.NotDownloaded -> {
                val label = if (state.partialBytes > 0) R.string.brain_resume else R.string.brain_download
                ValoButton(onClick = onDownload, Modifier.testTag(BRAIN_DOWNLOAD_TAG)) { Text(stringResource(label)) }
                if (state.partialBytes > 0) {
                    ValoOutlinedButton(onClick = onDelete) { Text(stringResource(R.string.brain_delete)) }
                }
            }

            is ModelState.Waiting, is ModelState.Downloading -> ValoOutlinedButton(onClick = onCancel) {
                Text(stringResource(R.string.brain_cancel))
            }

            ModelState.Ready -> ValoOutlinedButton(onClick = onDelete) { Text(stringResource(R.string.brain_delete)) }

            is ModelState.Failed -> ValoButton(onClick = onDownload, Modifier.testTag(BRAIN_DOWNLOAD_TAG)) {
                Text(stringResource(R.string.brain_try_again))
            }

            ModelState.Verifying, is ModelState.Lite -> Unit
        }
    }
}

@Composable
private fun DeviceCard(device: DeviceCheck, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            Text(
                text = stringResource(R.string.brain_device_title),
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.titleSm,
            )
            val tier = when (device.tier) {
                DeviceTier.Supported -> R.string.brain_device_supported
                DeviceTier.Warn -> R.string.brain_device_warn
                DeviceTier.Unsupported -> R.string.brain_device_unsupported
            }
            Text(stringResource(tier, device.memoryGb), style = ValoTheme.typography.bodyMd)
            Text(
                text = stringResource(R.string.brain_device_free, fileSize(device.freeBytes)),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
        }
    }
}

@Composable
private fun ChoicesCard(
    settings: ModelSettings,
    state: ModelState,
    onAllowMobileDataChange: (Boolean) -> Unit,
    onUseLiteChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val deviceLite = state == ModelState.Lite(LiteCause.DeviceTooSmall)
    ValoCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg)) {
            SwitchRow(
                title = stringResource(R.string.brain_mobile_data),
                body = stringResource(R.string.brain_mobile_data_body),
                checked = settings.allowMobileData,
                enabled = !deviceLite,
                onCheckedChange = onAllowMobileDataChange,
                tag = BRAIN_MOBILE_DATA_TAG,
            )
            HorizontalDivider(color = ValoTheme.colors.border.card)
            SwitchRow(
                title = stringResource(R.string.brain_use_lite),
                body = stringResource(R.string.brain_use_lite_body),
                checked = settings.useLite || deviceLite,
                enabled = !deviceLite,
                onCheckedChange = onUseLiteChange,
                tag = BRAIN_USE_LITE_TAG,
            )
        }
    }
}

@Composable
private fun LicenceCard(ui: BrainUiState, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            Text(
                text = stringResource(R.string.brain_licence_title, ui.model.licence.name),
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.titleSm,
            )
            Text(
                text = ui.model.licence.notice,
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = withTick(onCheckedChange),
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Text(title, style = ValoTheme.typography.titleSm)
            Text(body, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
        }
        // The whole row toggles, so the switch itself takes no touches of its own.
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * The download's status. While downloading, the figures roll up as they change ("1.00 GB of
 * 2.59 GB"), unless the text is too large to stay on one line, when it simply updates.
 */
@Composable
private fun StatusLine(text: String, rolling: Boolean) {
    val modifier = Modifier
        .testTag(BRAIN_STATUS_TAG)
        .semantics { liveRegion = LiveRegionMode.Polite }
    if (rolling && LocalDensity.current.fontScale <= MAX_ROLLING_FONT_SCALE) {
        RollingText(text = text, modifier = modifier, style = ValoTheme.typography.bodyMd.withTabularFigures())
    } else {
        Text(text = text, modifier = modifier, style = ValoTheme.typography.bodyMd)
    }
}

/**
 * The download bar: the part fetched in bronze, a small gap, the rest as a quiet track ending in a
 * bronze dot (the finish line). The fill glides to each new fraction, and a soft highlight sweeps
 * across it while it fills, except on Basic phones and with animations off. Everything is read in
 * the draw phase, so a frame redraws the bar alone.
 */
@Composable
private fun DownloadBar(fraction: Float) {
    val colors = ValoTheme.colors
    val motion = ValoTheme.motion
    val target = fraction.coerceIn(0f, 1f)
    val fill = remember { Animatable(if (motion.reduceMotion) target else 0f) }
    LaunchedEffect(target, motion.reduceMotion) {
        if (motion.reduceMotion) fill.snapTo(target) else fill.animateTo(target, tween(motion.slowMillis))
    }
    val sweeping = !motion.reduceMotion && ValoTheme.visualTier != ValoVisualTier.Basic
    val sweep = if (sweeping) {
        rememberInfiniteTransition(label = "download").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(SWEEP_MILLIS, easing = LinearEasing)),
            label = "download-sweep",
        )
    } else {
        null
    }
    val bronze = colors.accent.fill
    val track = colors.surface.quiet
    // The coin's own highlight: a cream sheen over the bronze in both themes.
    val shine = colors.character.faceLight.copy(alpha = SHINE_ALPHA)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) },
    ) {
        val h = size.height
        val gap = BAR_GAP.toPx()
        val radius = CornerRadius(h / 2)
        val filled = (size.width - h - gap) * fill.value
        if (filled < size.width - h) {
            val start = if (filled > 0f) filled + gap else 0f
            drawRoundRect(track, Offset(start, 0f), Size(size.width - start, h), radius)
        }
        if (filled > 0f) {
            drawRoundRect(bronze, Offset.Zero, Size(filled, h), radius)
            sweep?.let { progress ->
                val width = SWEEP_WIDTH.toPx()
                val x = -width + (filled + width) * progress.value
                clipRect(right = filled) {
                    drawRect(
                        Brush.horizontalGradient(listOf(bronze, shine, bronze), startX = x, endX = x + width),
                        Offset(x, 0f),
                        Size(width, h),
                    )
                }
            }
        }
        drawRoundRect(bronze, Offset(size.width - h, 0f), Size(h, h), radius)
    }
}

private val BAR_HEIGHT = 4.dp
private val BAR_GAP = 4.dp
private val SWEEP_WIDTH = 60.dp
private const val SWEEP_MILLIS = 1_800
private const val SHINE_ALPHA = 0.7f

/** Above this font scale the status may wrap, so it updates in place instead of rolling. */
private const val MAX_ROLLING_FONT_SCALE = 1.3f

/** Lets UI tests find the screen and its parts. */
internal const val BRAIN_TEST_TAG = "brain"
internal const val BRAIN_STATUS_TAG = "brain_status"
internal const val BRAIN_DOWNLOAD_TAG = "brain_download"
internal const val BRAIN_MOBILE_DATA_TAG = "brain_mobile_data"
internal const val BRAIN_USE_LITE_TAG = "brain_use_lite"

@ValoPreviews
@Composable
private fun BrainScreenPreview() {
    ValoPreviewTheme {
        BrainScreen(
            ui = BrainUiState(
                model = ModelCatalog.brain,
                state = ModelState.Downloading(downloadedBytes = 1_000_000_000, totalBytes = 2_588_147_712),
                settings = ModelSettings(),
                device = DeviceCheck(DeviceTier.Supported, memoryGb = 12, freeBytes = 40_000_000_000),
            ),
            onBack = {},
            onDownload = {},
            onCancel = {},
            onDelete = {},
            onAllowMobileDataChange = {},
            onUseLiteChange = {},
        )
    }
}
