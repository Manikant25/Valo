package com.manikant.valo.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.manikant.valo.R
import com.manikant.valo.feature.accounts.api.AccountsRoute
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.plan.api.PlanRoute
import kotlin.reflect.KClass
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * The five main sections, in bottom-bar order (APP_SPEC §7): Home · Activity · [Valo] · Plan ·
 * Accounts. Each keeps its own back stack: switching away saves it and switching back restores
 * it (see [ValoAppState.navigateToTopLevel]).
 */
internal enum class TopLevelDestination(
    /** The section's start route, from the feature's `:api` module. */
    val route: Any,
    /** `null` for Valo, which is drawn as the raised centre button with Valo's mark. */
    @param:DrawableRes val icon: Int?,
    @param:StringRes val label: Int,
) {
    Home(HomeRoute, DesignR.drawable.ic_valo_nav_home, R.string.nav_home),
    Activity(ActivityRoute, DesignR.drawable.ic_valo_nav_activity, R.string.nav_activity),
    Valo(AssistantRoute, icon = null, DesignR.string.app_name),
    Plan(PlanRoute, DesignR.drawable.ic_valo_nav_plan, R.string.nav_plan),
    Accounts(AccountsRoute, DesignR.drawable.ic_valo_nav_accounts, R.string.nav_accounts),
    ;

    val routeClass: KClass<*> get() = route::class
}
