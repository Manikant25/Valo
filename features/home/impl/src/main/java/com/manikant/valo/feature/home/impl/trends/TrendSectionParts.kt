package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.CategoryMove
import com.manikant.valo.domain.engines.DaySlot
import com.manikant.valo.domain.engines.PayeeMove
import com.manikant.valo.domain.engines.RhythmGrid
import com.manikant.valo.domain.engines.Trend
import com.manikant.valo.domain.engines.TrendDirection
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.categoryName
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.pow

/** A section card's heading and the line under it. */
@Composable
internal fun SectionHeader(title: String, body: String) {
    Column(Modifier.padding(bottom = ValoTheme.spacing.sm)) {
        Text(
            text = title,
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.titleMd,
            color = ValoTheme.colors.content.primary,
        )
        Text(text = body, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
    }
}

/** The panel under a section that says what the chosen row or cell means. */
@Composable
internal fun DetailPanel(title: String, line: String, modifier: Modifier = Modifier, note: String? = null) {
    Column(
        modifier
            .fillMaxWidth()
            .background(ValoTheme.colors.surface.raised, ValoTheme.shapes.md)
            .padding(ValoTheme.spacing.md)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs),
    ) {
        Text(title, style = ValoTheme.typography.titleSm, color = ValoTheme.colors.content.primary)
        Text(line, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.primary)
        note?.let { Text(it, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary) }
    }
}

@Composable
internal fun SectionPreview(content: @Composable () -> Unit) {
    ValoPreviewTheme {
        Box(Modifier.padding(ValoTheme.spacing.lg)) { content() }
    }
}

/** The smallest row a finger can hit comfortably. */
internal val TREND_TOUCH_TARGET = 44.dp
