package com.manikant.valo.navigation

import com.manikant.valo.feature.accounts.api.AccountsRoute
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.alerts.api.AlertsRoute
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.plan.api.PlanRoute
import com.manikant.valo.feature.settings.api.SettingsRoute

/**
 * The deep-link table (PROJECT §13): one `valo://` address per screen that something outside the
 * app may open. App shortcuts (W-02), the widget (W-01) and notification actions (W-04) will use
 * these addresses.
 *
 * Placeholder: nothing is registered yet, neither as a manifest intent filter nor on a NavHost
 * destination. Links go live only after app lock (L-01), so that a link can never open a money
 * screen past the lock; until then, this table fixes the addresses so they stay stable.
 */
internal object ValoDeepLinks {

    const val SCHEME = "valo"

    /** One entry per screen: its address and the route it opens. */
    val table: List<DeepLink> = listOf(
        DeepLink(uriPattern = "$SCHEME://home", route = HomeRoute),
        DeepLink(uriPattern = "$SCHEME://activity", route = ActivityRoute),
        DeepLink(uriPattern = "$SCHEME://assistant", route = AssistantRoute),
        DeepLink(uriPattern = "$SCHEME://plan", route = PlanRoute),
        DeepLink(uriPattern = "$SCHEME://accounts", route = AccountsRoute),
        DeepLink(uriPattern = "$SCHEME://alerts", route = AlertsRoute),
        DeepLink(uriPattern = "$SCHEME://settings", route = SettingsRoute),
    )
}

/** A screen's external address and the type-safe route it opens. */
internal data class DeepLink(val uriPattern: String, val route: Any)
