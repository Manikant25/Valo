package com.manikant.valo.shortcuts

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import com.manikant.valo.MainActivity
import com.manikant.valo.R
import com.manikant.valo.startup.StartupTask
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * W-02 app shortcuts (APP_SPEC §8.8): long-press Valo's icon for *Add cash expense* (quick add,
 * A-04), *Ask Valo* and *Check a message for scams*. Each opens `MainActivity` with its screen's
 * `valo://` address from the deep-link table.
 *
 * They are published from the app rather than declared in a static `shortcuts.xml`, because the
 * full and Play builds have different application ids and a static shortcut has to name one.
 */
internal object AppShortcuts {

    /** One shortcut: its stable [id], the address it opens, its labels and icon. */
    data class Shortcut(
        val id: String,
        val address: String,
        @param:StringRes val shortLabel: Int,
        @param:StringRes val longLabel: Int,
        @param:DrawableRes val icon: Int,
    )

    /** In launcher order: the first sits nearest the icon. */
    val all: List<Shortcut> = listOf(
        Shortcut(
            id = "add_cash",
            address = "valo://quick-add",
            shortLabel = R.string.shortcut_add_cash_short,
            longLabel = R.string.shortcut_add_cash_long,
            icon = DesignR.drawable.ic_valo_nav_activity,
        ),
        Shortcut(
            id = "ask_valo",
            address = "valo://assistant",
            shortLabel = R.string.shortcut_ask_valo_short,
            longLabel = R.string.shortcut_ask_valo_long,
            icon = DesignR.drawable.ic_valo_mark,
        ),
        Shortcut(
            id = "scam_check",
            address = "valo://scam-check",
            shortLabel = R.string.shortcut_scam_check_short,
            longLabel = R.string.shortcut_scam_check_long,
            icon = DesignR.drawable.ic_valo_status_caution,
        ),
    )

    /** The shortcut's intent: `MainActivity` itself, with the address as its data. */
    fun intent(context: Context, shortcut: Shortcut): Intent = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .setData(shortcut.address.toUri())
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun shortcutInfos(context: Context): List<ShortcutInfoCompat> = all.mapIndexed { rank, shortcut ->
        ShortcutInfoCompat.Builder(context, shortcut.id)
            .setShortLabel(context.getString(shortcut.shortLabel))
            .setLongLabel(context.getString(shortcut.longLabel))
            .setIcon(IconCompat.createWithResource(context, shortcut.icon))
            .setIntent(intent(context, shortcut))
            .setRank(rank)
            .build()
    }
}

/**
 * Publishes the app shortcuts on every launch (cheap, and it keeps their labels in the current
 * language). Runs off the main thread with the other startup tasks.
 */
class PublishShortcutsTask(private val context: Context) : StartupTask {
    override suspend fun run() {
        ShortcutManagerCompat.setDynamicShortcuts(context, AppShortcuts.shortcutInfos(context))
    }
}
