package com.manikant.valo.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The four status meanings (APP_SPEC §10.3 `status.*`), shared by [StatusPill] and [Banner].
 * Each tone has its own icon as well as its colour, so meaning never rests on colour alone.
 */
enum class StatusTone(@param:DrawableRes internal val icon: Int) {
    /** Under budget, goal progress. */
    Positive(R.drawable.ic_valo_status_positive),

    /** Pace alerts, upcoming dues. */
    Caution(R.drawable.ic_valo_status_caution),

    /** Scams, overdue, shortfalls. */
    Critical(R.drawable.ic_valo_status_critical),

    /** Tips, neutral notices. */
    Info(R.drawable.ic_valo_status_info),
}

/** The fill behind a tone's content and the colour of its icon. Text stays `content.primary`. */
@Immutable
internal data class ToneColors(val container: Color, val icon: Color)

internal val StatusTone.colors: ToneColors
    @Composable @ReadOnlyComposable
    get() {
        val status = ValoTheme.colors.status
        return when (this) {
            StatusTone.Positive -> ToneColors(status.positiveContainer, status.positive)
            StatusTone.Caution -> ToneColors(status.cautionContainer, status.caution)
            StatusTone.Critical -> ToneColors(status.criticalContainer, status.critical)
            StatusTone.Info -> ToneColors(status.infoContainer, status.info)
        }
    }
