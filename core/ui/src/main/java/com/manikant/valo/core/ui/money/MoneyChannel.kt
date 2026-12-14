package com.manikant.valo.core.ui.money

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R

/**
 * How money moves, as the money map colours it (APP_SPEC §10.3 `channel.*`): each channel has its
 * own colour, icon and name, so a bar or chip never relies on colour alone.
 */
enum class MoneyChannel(@param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    Card(R.drawable.ic_valo_channel_card, R.string.channel_card),

    /** UPI and bank transfers from an account. */
    Upi(R.drawable.ic_valo_channel_upi, R.string.channel_upi),
    Debit(R.drawable.ic_valo_channel_debit, R.string.channel_debit),

    /** UPI Lite and wallets. */
    Wallet(R.drawable.ic_valo_channel_wallet, R.string.channel_wallet),
    Bnpl(R.drawable.ic_valo_channel_bnpl, R.string.channel_bnpl),
    Cash(R.drawable.ic_valo_channel_cash, R.string.channel_cash),
}

/** The channel's `channel.*` colour in the current theme. */
val MoneyChannel.color: Color
    @Composable @ReadOnlyComposable
    get() {
        val channel = ValoTheme.colors.channel
        return when (this) {
            MoneyChannel.Card -> channel.card
            MoneyChannel.Upi -> channel.upi
            MoneyChannel.Debit -> channel.debit
            MoneyChannel.Wallet -> channel.wallet
            MoneyChannel.Bnpl -> channel.bnpl
            MoneyChannel.Cash -> channel.cash
        }
    }

/** One channel's share of a [MoneyBar]. */
@Immutable
data class MoneyBarSegment(val channel: MoneyChannel, val amount: Money)
