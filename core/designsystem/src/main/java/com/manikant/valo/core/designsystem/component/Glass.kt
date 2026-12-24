package com.manikant.valo.core.designsystem.component

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.theme.GLASS_SATURATION
import com.manikant.valo.core.designsystem.theme.GlassBlurRadius
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.glassFallbackTint
import com.manikant.valo.core.designsystem.theme.glassHairline
import com.manikant.valo.core.designsystem.theme.glassTint
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeSourceRetention
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurDefaults
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * What the glass bars (#211) see through: the screen marked with [glassSource]. Give the same
 * state to the bars ([ValoTopBar], [ValoBottomBar]) and to the content they float over.
 *
 * Blur runs on Android 12 and newer. Android 10 and 11 get a nearly solid tint instead (Haze's
 * scrim fallback), and so does any bar given no state. Blur never animates, so reduced motion
 * changes nothing here. Privacy mode hides amounts as text before they reach the glass; the glass
 * is never what hides them.
 */
@Stable
class GlassState internal constructor(internal val haze: HazeState)

/** A [GlassState] for one screen's bars and content. */
@Composable
fun rememberGlassState(): GlassState {
    val haze = rememberHazeState()
    return remember(haze) { GlassState(haze) }
}

/** Marks the content the bars over it show, blurred. */
fun Modifier.glassSource(state: GlassState): Modifier = hazeSource(state.haze)

/**
 * The room a main section's content leaves for the shell's bars, which float over it: top bar
 * above, bottom bar (with the raised Valo button) below, system bars included. Apply it inside the
 * scroll (`verticalScroll(…).padding(LocalBarsPadding.current)`, or a lazy list's
 * `contentPadding`) so content scrolls under the bars but the first and last items are fully
 * visible at rest. Zero outside the shell (full screens, previews).
 */
val LocalBarsPadding = compositionLocalOf { PaddingValues(0.dp) }

/** Which edge of a bar meets the content, and so carries the hairline. */
internal enum class GlassEdge { Top, Bottom }

/**
 * A bar's background: the content under it blurred through [glassTint] when there is a [state],
 * else the solid [glassFallbackTint]; then the hairline on the [edge] that meets the content.
 */
@Composable
internal fun GlassLayer(state: GlassState?, edge: GlassEdge, modifier: Modifier = Modifier) {
    val colors = ValoTheme.colors
    val hairline = colors.glassHairline
    val surface = if (state == null) {
        Modifier.background(colors.glassFallbackTint)
    } else {
        val tint = colors.glassTint
        val fallback = colors.glassFallbackTint
        // Styles compare by identity: one per tint, or every recomposition would rebuild the blur.
        val style = remember(tint, fallback) { glassStyle(tint, fallback) }
        WarmUpAfterFirstFrames()
        Modifier.hazeBlur(
            // Privacy: once the screen under the bar is gone, so is its last blurred frame.
            input = HazeInput.Sources(state.haze, retention = HazeSourceRetention.ClearWhenUnavailable),
            style = style,
            performanceMode = rememberGlassPerformanceMode(),
        )
    }
    Box(
        modifier
            .then(surface)
            .drawWithContent {
                drawContent()
                val stroke = 1.dp.toPx()
                val y = if (edge == GlassEdge.Top) 0f else size.height - stroke
                drawRect(hairline, topLeft = Offset(0f, y), size = Size(size.width, stroke))
            },
    )
}

private fun glassStyle(tint: Color, fallback: Color) = HazeBlurStyle {
    // Read here, so the bars switch to blur on the frame after warm-up without recomposing.
    blurEnabled(blurWarm.value && HazeBlurDefaults.isBlurEnabledByDefault())
    blurRadius(GlassBlurRadius)
    // The flat look: no grain.
    noiseFactor(0f)
    colorEffects(
        listOf(
            HazeColorEffect.colorFilter(
                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(GLASS_SATURATION) }),
            ),
            HazeColorEffect.tint(tint),
        ),
    )
    // Android 10 and 11: no blur, so a nearly solid tint (Haze advises a tint over a filter here).
    fallbackColorEffect(HazeColorEffect.tint(fallback))
}

/**
 * False until the app's first frames are on screen. The first blur compiles its shaders on the
 * render thread, which on an emulator added about 90 ms to the first frame of a cold start; until
 * then the bars draw the fallback tint, so that cost lands after Home is showing. Once per process.
 */
private val blurWarm = mutableStateOf(false)

@Composable
private fun WarmUpAfterFirstFrames() {
    if (blurWarm.value) return
    LaunchedEffect(Unit) {
        repeat(WARM_UP_FRAMES) { withFrameNanos { } }
        blurWarm.value = true
    }
}

private const val WARM_UP_FRAMES = 2

/**
 * Lower blur quality on low-RAM devices, where a full-quality blur costs the most.
 * TODO(#211): read the visual tier (`s6/ui-motion-haptics`) here once it lands.
 */
@Composable
private fun rememberGlassPerformanceMode(): HazePerformanceMode {
    val context = LocalContext.current
    return remember(context) {
        val lowRam = context.getSystemService(Context.ACTIVITY_SERVICE)
            .let { it as? ActivityManager }
            ?.isLowRamDevice == true
        if (lowRam) HazePerformanceMode.Performance else HazePerformanceMode.Default
    }
}
