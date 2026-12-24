package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.IntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.GlassEdge
import com.manikant.valo.core.designsystem.component.GlassPanel
import com.manikant.valo.core.designsystem.component.GlassState
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.glassSource
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.theme.ValoMotion
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The glass the step frame's bars blur: each step marks its scrolling content with it and puts
 * its button bar on it. `null` outside the frame (previews), where the bars are the solid tint.
 */
internal val LocalStepGlass = staticCompositionLocalOf<GlassState?> { null }

/**
 * The shape every onboarding screen shares: a heading and optional body at the top, the screen's
 * own content below, and its buttons pinned at the bottom on a glass bar (primary first, full
 * width) that the content scrolls under. Inside the step frame the content also scrolls under the
 * frame's top bar (`LocalBarsPadding`).
 *
 * Hero, heading, body and each piece of [content] rise in one after another. The primary button
 * plays [primaryHaptic]: a tick where it only steps on, the confirm for a step's real action. The
 * secondary button ticks.
 */
@Composable
internal fun StepLayout(
    title: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    body: String? = null,
    primaryEnabled: Boolean = true,
    primaryHaptic: ValoHapticEvent = ValoHapticEvent.Tick,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    hero: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit = {},
) {
    val glass = LocalStepGlass.current
    val spacing = ValoTheme.spacing
    // The button bar's height, read while laying out the scroll's end: no recomposition.
    val barHeight = remember { mutableIntStateOf(0) }
    val bars = LocalBarsPadding.current
    val topBar = with(LocalDensity.current) { bars.calculateTopPadding().toPx() }

    @OptIn(ExperimentalFoundationApi::class)
    val defaultSpec = LocalBringIntoViewSpec.current
    // A focused field or a screen reader's focus is brought into view clear of both bars.
    val clearOfBars = remember(defaultSpec, topBar) { ClearOfBarsSpec(defaultSpec, topBar, barHeight) }
    Box(modifier.fillMaxSize()) {
        @OptIn(ExperimentalFoundationApi::class)
        CompositionLocalProvider(LocalBringIntoViewSpec provides clearOfBars) {
            // Scrollables inside the step (the brain's cards) keep the default.
            StepScroll(glass, bars, title, body, hero, barHeight) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides defaultSpec, content = content)
            }
        }
        GlassPanel(
            state = glass,
            edge = GlassEdge.Top,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { barHeight.intValue = it.height },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.gutter, vertical = spacing.md),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ValoButton(
                    onClick = onPrimary,
                    enabled = primaryEnabled,
                    haptic = primaryHaptic,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(primaryLabel)
                }
                if (secondaryLabel != null && onSecondary != null) {
                    TickTextButton(onClick = onSecondary, modifier = Modifier.fillMaxWidth()) { Text(secondaryLabel) }
                }
            }
        }
    }
}

/** The step's scrolling content, under both bars: hero, heading, body, [content], then room for the button bar. */
@Composable
private fun StepScroll(
    glass: GlassState?,
    bars: PaddingValues,
    title: String,
    body: String?,
    hero: (@Composable () -> Unit)?,
    barHeight: IntState,
    content: @Composable () -> Unit,
) {
    val spacing = ValoTheme.spacing
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (glass != null) Modifier.glassSource(glass) else Modifier)
            .verticalScroll(rememberScrollState())
            .padding(bars)
            .padding(horizontal = spacing.gutter, vertical = spacing.lg),
    ) {
        RisingColumn(spacing = spacing.lg) {
            if (hero != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { hero() }
            }
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.headlineSm,
                textAlign = if (hero != null) TextAlign.Center else TextAlign.Start,
            )
            if (body != null) {
                Text(body, style = ValoTheme.typography.bodyLg, color = ValoTheme.colors.content.secondary)
            }
            content()
        }
        // Room to scroll the last of the content clear of the button bar.
        Spacer(Modifier.layout { _, _ -> layout(0, barHeight.intValue) {} })
    }
}

/**
 * Brings things into view as [default] does, but within the part of the viewport the bars leave
 * clear: below the frame's top bar ([topBar] px) and above the button bar ([bottomBar] px).
 */
@OptIn(ExperimentalFoundationApi::class)
private class ClearOfBarsSpec(
    private val default: BringIntoViewSpec,
    private val topBar: Float,
    private val bottomBar: IntState,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        default.calculateScrollDistance(offset - topBar, size, containerSize - topBar - bottomBar.intValue)
}

/**
 * A column whose children rise in one after another (60 ms apart) when it first appears, like
 * `Modifier.riseIn(index)` on each: a child that turns up later rises in on its own. Children keep
 * their own width, placed at the start, [spacing] apart. The rise is read in each child's layer,
 * so its frames redraw without recomposing; under reduced motion everything is simply there.
 */
@Composable
private fun RisingColumn(spacing: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val motion = ValoTheme.motion
    val scope = rememberCoroutineScope()
    val rises = remember { Rises() }
    Layout(content, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
        val placeables = measurables.map { it.measure(loose) }
        rises.cover(placeables.size, motion, scope)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeables.maxOfOrNull { it.width } ?: 0
        val height = placeables.sumOf { it.height } + gap * (placeables.size - 1).coerceAtLeast(0)
        val distance = motion.riseInDistance.toPx()
        layout(width, height.coerceAtLeast(constraints.minHeight)) {
            var y = 0
            placeables.forEachIndexed { index, placeable ->
                placeable.placeWithLayer(0, y) {
                    val p = rises.progress(index)
                    alpha = p
                    translationY = (1f - p) * distance
                }
                y += placeable.height + gap
            }
        }
    }
}

/** One rise per child of [RisingColumn], started the first time the child is laid out. */
private class Rises {
    private val rises = mutableListOf<Animatable<Float, AnimationVector1D>?>()
    private var firstPass = true

    fun cover(count: Int, motion: ValoMotion, scope: CoroutineScope) {
        while (rises.size < count) {
            val index = rises.size
            if (motion.reduceMotion) {
                rises += null
                continue
            }
            val rise = Animatable(0f)
            rises += rise
            // Children there from the start are staggered; one that turns up later rises at once.
            val wait = if (firstPass) index.toLong() * motion.staggerMillis else 0L
            scope.launch {
                delay(wait)
                rise.animateTo(1f, tween(RISE_MILLIS, easing = motion.emphasizedDecelerateEasing))
            }
        }
        firstPass = false
    }

    fun progress(index: Int): Float = rises.getOrNull(index)?.value ?: 1f
}

/** As long as `Modifier.riseIn`. */
private const val RISE_MILLIS = 420

/**
 * Valo seated on a flat disc (#211): the disc in `surface.card` sits just behind the coin, a
 * little smaller than the drawing. [disc] draws something else there (O-14's morphing star);
 * [overlay] goes over Valo.
 */
@Composable
internal fun SeatedValo(
    mood: ValoMood,
    modifier: Modifier = Modifier,
    size: Dp = ValoCharacterSize.Hero,
    contentDescription: String? = null,
    disc: @Composable BoxScope.(Modifier) -> Unit = { discModifier ->
        Box(discModifier.background(ValoTheme.colors.surface.card, CircleShape))
    },
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier.size(size)) {
        disc(Modifier.offset(x = size * DISC_INSET_X, y = size * DISC_INSET_Y).size(size * DISC_SIZE))
        ValoCharacter(mood = mood, size = size, contentDescription = contentDescription)
        overlay()
    }
}

/** The disc as drawn in the mockups: 150 of the drawing's 160, centred on the coin. */
private const val DISC_SIZE = 150f / 160f
private const val DISC_INSET_X = 5f / 160f
private const val DISC_INSET_Y = 2f / 160f

/** A card inside a step: the flat card, its pieces a little apart, as in the mockups. */
@Composable
internal fun StepCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    ValoCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm), content = content)
    }
}

/** A text button that ticks: secondary steps and small choices. */
@Composable
internal fun TickTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val haptics = LocalValoHaptics.current
    TextButton(
        onClick = {
            haptics.perform(ValoHapticEvent.Tick)
            onClick()
        },
        modifier = modifier,
    ) { content() }
}

/** A small section heading inside a step. */
@Composable
internal fun SectionHeading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() }, style = ValoTheme.typography.titleMd)
}

/** Secondary text. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.secondary)
}

/** Chip answers: one per option, [selected] ones highlighted. A pick ticks. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChipChoices(
    options: List<T>,
    selected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onClick: (T) -> Unit,
) {
    val haptics = LocalValoHaptics.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selected(option),
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    onClick(option)
                },
                label = { Text(label(option)) },
            )
        }
    }
}

/** A row with a title, a line of explanation and a switch; the whole row toggles, with a tick. */
@Composable
internal fun SwitchRow(
    title: String,
    body: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalValoHaptics.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch) {
                haptics.perform(ValoHapticEvent.Tick)
                onCheckedChange(it)
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Text(title, style = ValoTheme.typography.titleSm)
            if (body != null) Note(body)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A bulleted line. */
@Composable
internal fun Bullet(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        Text("•", style = ValoTheme.typography.bodyLg)
        Text(text, style = ValoTheme.typography.bodyLg)
    }
}
