package com.manikant.valo.core.ui.share

import android.content.ActivityNotFoundException
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.component.chart.ChartMark
import com.manikant.valo.core.designsystem.component.chart.ChartValue
import com.manikant.valo.core.designsystem.component.chart.RankedBars
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * D-05 Share a chart: a preview of the image, the switches for amounts, names (only when the chart
 * has any: [hasNames]) and the footer, and *Share image*, which draws the preview into a PNG and
 * opens the system share sheet. [content] draws the chart for the options chosen; amounts follow
 * [ShareChartOptions.showAmounts] through privacy mode, names are the caller's to leave out. The
 * image is made on the phone; nothing goes over the network.
 */
@OptIn(ExperimentalMaterial3Api::class) // ValoSheet's default sheet state.
@Composable
fun ShareChartSheet(
    onDismiss: () -> Unit,
    hasNames: Boolean = false,
    content: @Composable (ShareChartOptions) -> Unit,
) {
    var options by remember { mutableStateOf(ShareChartOptions()) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val layer = rememberGraphicsLayer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalValoHaptics.current
    val chooserTitle = stringResource(R.string.share_chart_title)
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.share_chart_title)) {
        ShareChartPanel(
            options = options,
            onOptionsChange = { options = it },
            hasNames = hasNames,
            busy = busy,
            failed = failed,
            captureInto = layer,
            onShare = {
                busy = true
                failed = false
                scope.launch {
                    try {
                        val bitmap = layer.toImageBitmap().asAndroidBitmap()
                        val uri = withContext(Dispatchers.IO) { SharedImages.save(context, bitmap) }
                        context.startActivity(SharedImages.shareIntent(uri, chooserTitle))
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        failed = true
                        haptics.perform(ValoHapticEvent.Reject)
                    } catch (_: ActivityNotFoundException) {
                        failed = true
                        haptics.perform(ValoHapticEvent.Reject)
                    } finally {
                        busy = false
                    }
                }
            },
            content = content,
        )
    }
}

/**
 * The sheet's body without the sheet, for previews and tests. The preview is drawn into
 * [captureInto] when given, so the shared PNG is exactly what the user saw.
 */
@Composable
@Suppress("LongParameterList") // The sheet's state, passed in so previews and tests can set it.
fun ShareChartPanel(
    options: ShareChartOptions,
    onOptionsChange: (ShareChartOptions) -> Unit,
    hasNames: Boolean,
    busy: Boolean,
    failed: Boolean,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
    captureInto: GraphicsLayer? = null,
    content: @Composable (ShareChartOptions) -> Unit,
) {
    val previewLabel = stringResource(R.string.share_chart_preview)
    Column(
        modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        ShareChartImage(
            options = options,
            modifier = Modifier
                .fillMaxWidth()
                .clip(ValoTheme.shapes.card)
                .border(1.dp, ValoTheme.colors.border.subtle, ValoTheme.shapes.card)
                .clearAndSetSemantics { contentDescription = previewLabel }
                .ignoreTaps()
                .then(if (captureInto != null) Modifier.recordInto(captureInto) else Modifier)
                .testTag(SHARE_CHART_PREVIEW_TAG),
        ) { content(options) }
        OptionSwitch(
            title = stringResource(R.string.share_chart_show_amounts),
            body = stringResource(R.string.share_chart_show_amounts_body),
            checked = options.showAmounts,
            onCheckedChange = { onOptionsChange(options.copy(showAmounts = it)) },
            tag = SHARE_CHART_AMOUNTS_TAG,
        )
        if (hasNames) {
            OptionSwitch(
                title = stringResource(R.string.share_chart_show_names),
                body = stringResource(R.string.share_chart_show_names_body),
                checked = options.showNames,
                onCheckedChange = { onOptionsChange(options.copy(showNames = it)) },
                tag = SHARE_CHART_NAMES_TAG,
            )
        }
        OptionSwitch(
            title = stringResource(R.string.share_chart_footer_switch),
            body = null,
            checked = options.footer,
            onCheckedChange = { onOptionsChange(options.copy(footer = it)) },
            tag = SHARE_CHART_FOOTER_TAG,
        )
        if (failed) {
            Text(
                stringResource(R.string.share_chart_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.status.critical,
            )
        }
        Text(
            stringResource(R.string.share_chart_note),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
        )
        // ValoButton confirms the tap with a haptic; a failed image rejects (see ShareChartSheet).
        ValoButton(
            onClick = onShare,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag(SHARE_CHART_SEND_TAG),
        ) { Text(stringResource(R.string.share_chart_send)) }
    }
}

/**
 * The image as it is shared: [content] on the screen background with amounts masked unless
 * [ShareChartOptions.showAmounts], and the footer when [ShareChartOptions.footer].
 */
@Composable
fun ShareChartImage(options: ShareChartOptions, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPrivacyMode provides !options.showAmounts) {
        Column(
            modifier
                .background(ValoTheme.colors.background.canvas)
                .padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            content()
            if (options.footer) Footer()
        }
    }
}

@Composable
private fun Footer() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        Image(
            painter = painterResource(com.manikant.valo.core.designsystem.R.drawable.ic_valo_mark),
            contentDescription = null,
            modifier = Modifier.size(FOOTER_MARK),
        )
        Text(
            stringResource(R.string.share_chart_footer),
            style = ValoTheme.typography.labelSm,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

@Composable
private fun OptionSwitch(
    title: String,
    body: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
            Text(title, style = ValoTheme.typography.titleSm)
            body?.let { Text(it, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary) }
        }
        // The whole row toggles, so the switch itself takes no touches of its own.
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Draws the content into [layer] as well as on screen, so it can be turned into a bitmap. */
private fun Modifier.recordInto(layer: GraphicsLayer): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** Taps on the preview don't reach the chart (no tooltip in the picture); scrolling still works. */
private fun Modifier.ignoreTaps(): Modifier = pointerInput(Unit) {
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume() }
}

private val FOOTER_MARK = 20.dp

private val previewMarks = listOf(
    ChartMark("Groceries", ChartValue("€420", masked = maskedAmount("€")), 420f),
    ChartMark("Eating out", ChartValue("€236", masked = maskedAmount("€")), 236f),
    ChartMark("Transport", ChartValue("€118", masked = maskedAmount("€")), 118f),
)

@ValoPreviews
@Composable
private fun ShareChartPanelPreview() {
    ValoPreviewTheme {
        ShareChartPanel(
            options = ShareChartOptions(),
            onOptionsChange = {},
            hasNames = true,
            busy = false,
            failed = false,
            onShare = {},
            modifier = Modifier.padding(ValoTheme.spacing.lg),
        ) {
            RankedBars(previewMarks, description = "Spent by category", animate = false)
        }
    }
}

@ValoPreviews
@Composable
private fun ShareChartImageAmountsPreview() {
    ValoPreviewTheme {
        ShareChartImage(ShareChartOptions(showAmounts = true, footer = false)) {
            RankedBars(previewMarks, description = "Spent by category", animate = false)
        }
    }
}

const val SHARE_CHART_PREVIEW_TAG = "share_chart_preview"
const val SHARE_CHART_AMOUNTS_TAG = "share_chart_amounts"
const val SHARE_CHART_NAMES_TAG = "share_chart_names"
const val SHARE_CHART_FOOTER_TAG = "share_chart_footer"
const val SHARE_CHART_SEND_TAG = "share_chart_send"
