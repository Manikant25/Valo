package com.manikant.valo.navigation

import com.manikant.valo.feature.accounts.api.AccountsRoute
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.activity.api.QuickAddRoute
import com.manikant.valo.feature.alerts.api.AlertsRoute
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.AssistantThreadLink
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.plan.api.PlanRoute
import com.manikant.valo.feature.settings.api.SettingsRoute

/**
 * The deep-link table (PROJECT §13): one `valo://` address per screen that something outside the
 * app may open. The widget (W-01) opens Home and the app shortcuts (W-02) open the chat and scam
 * check with these addresses; notification actions (W-04) will too.
 *
 * They arrive only in intents that name `MainActivity` itself ([resolve] reads them there): no
 * manifest intent filter and no NavHost destination registers the scheme, so a web page or an
 * implicit intent can't open them. An address only picks the screen inside the app, the same way
 * the bottom bar would, so app lock (L-01) covers these screens like every other.
 *
 * One address carries a value: `valo://assistant/<thread id>` ([AssistantThreadLink], #292), from
 * an "answer ready" notification, opens the chat at that conversation.
 */
internal object ValoDeepLinks {

    const val SCHEME = "valo"

    /** One entry per screen: its address and the route it opens. */
    val table: List<DeepLink> = listOf(
        DeepLink(uriPattern = "$SCHEME://home", route = HomeRoute),
        DeepLink(uriPattern = "$SCHEME://activity", route = ActivityRoute),
        DeepLink(uriPattern = "$SCHEME://quick-add", route = QuickAddRoute),
        DeepLink(uriPattern = "$SCHEME://assistant", route = AssistantRoute),
        DeepLink(uriPattern = "$SCHEME://scam-check", route = ScamCheckRoute()),
        DeepLink(uriPattern = "$SCHEME://plan", route = PlanRoute),
        DeepLink(uriPattern = "$SCHEME://accounts", route = AccountsRoute),
        DeepLink(uriPattern = "$SCHEME://alerts", route = AlertsRoute),
        DeepLink(uriPattern = "$SCHEME://settings", route = SettingsRoute),
    )

    /**
     * The route [address] opens, or `null` for anything not in the table (exact match only); a
     * chat thread's address gives its [AssistantThreadLink].
     */
    fun resolve(address: String?): Any? =
        table.firstOrNull { it.uriPattern == address }?.route ?: AssistantThreadLink.parse(address)
}

/** A screen's external address and the type-safe route it opens. */
internal data class DeepLink(val uriPattern: String, val route: Any)
