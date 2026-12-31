package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.core.model.NotificationApps
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One card on O-06. */
internal data class SourceRow(val source: DataSource, val enabled: Boolean, val hasAccess: Boolean)

/** What O-07 is asking for, one source at a time. */
internal sealed interface PermissionAsk {
    /** A rationale, then the system's runtime dialog for [permissions]. */
    data class Runtime(val source: DataSource, val permissions: List<String>) : PermissionAsk

    /** A rationale with the 2-step guide, then system settings (notification access). */
    data class SystemSettings(val source: DataSource) : PermissionAsk
}

internal data class SourcesUiState(
    val rows: List<SourceRow> = emptyList(),
    /** The source O-07 asks about now; `null` when every chosen source has access or was declined. */
    val asking: PermissionAsk? = null,
    /** Sources the user declined this time; their fallbacks are shown, with a retry, and O-07 moves on. */
    val declined: Set<DataSource> = emptySet(),
    /**
     * Declined in the system's own dialog: Android may not show that dialog again, so trying again
     * goes through the app's settings page.
     */
    val deniedBySystem: Set<DataSource> = emptySet(),
    /** The build has an SMS source: the direct-APK build, which needs "Allow restricted settings" first. */
    val directApkBuild: Boolean = false,
    /**
     * Notification access is granted for a chosen notifications source: O-07 then lets the user
     * choose whose notifications are read ([notificationApps]).
     */
    val choosingApps: Boolean = false,
    val notificationApps: List<NotificationApp> = emptyList(),
)

/**
 * O-06 "Where should Valo look?" and O-07's just-in-time permissions (APP_SPEC §4, §5). The choice
 * is saved as it changes. O-07 asks for one source at a time with its rationale first; a denial
 * never blocks: the source is set aside with its fallback (notifications and statements for SMS,
 * statements and manual entry for notifications) and the next one is asked. Declining SMS offers
 * notification access next even if it was turned off on O-06, since it is SMS's fallback; and
 * every declined source can be tried again ([retry], #243 QA-32). Access is re-read
 * whenever the screen comes back ([refresh]), since it can change in system settings. Once
 * notification access is granted, O-07 shows whose notifications are read: the known bank and
 * payment apps on this phone (on by default) and other apps that have posted (off until added).
 */
internal class SourcesViewModel(
    private val access: SourceAccess,
    private val store: OnboardingStateStore,
    private val notificationApps: NotificationApps,
) : ViewModel() {

    private val refreshes = MutableStateFlow(0)
    private val declined = MutableStateFlow<Set<DataSource>>(emptySet())
    private val deniedBySystem = MutableStateFlow<Set<DataSource>>(emptySet())

    val state: StateFlow<SourcesUiState> = combine(
        store.extras,
        refreshes,
        declined,
        notificationApps.apps,
    ) { extras, _, declined, apps ->
        val chosen = access.chosen(extras)
        val available = access.available()
        SourcesUiState(
            rows = available.map { SourceRow(it, it in chosen, access.status(it)?.hasAccess ?: true) },
            asking = available.filter { it in chosen && it !in declined }.firstNotNullOfOrNull { source ->
                val status = access.status(source)
                when {
                    status == null || status.hasAccess -> null
                    status.requiredPermissions.isEmpty() -> PermissionAsk.SystemSettings(source)
                    else -> PermissionAsk.Runtime(source, status.requiredPermissions)
                }
            },
            declined = declined,
            deniedBySystem = deniedBySystem.value,
            directApkBuild = DataSource.Sms in available,
            choosingApps =
            DataSource.Notifications in chosen && access.status(DataSource.Notifications)?.hasAccess == true,
            notificationApps = apps,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SourcesUiState())

    fun setEnabled(source: DataSource, enabled: Boolean) {
        viewModelScope.launch {
            store.update { extras ->
                val chosen = access.chosen(extras)
                extras.copy(sources = if (enabled) chosen + source else chosen - source)
            }
        }
    }

    /** O-06's "Continue": saves the defaults as a choice when the user changed nothing. */
    fun confirmChoice() {
        viewModelScope.launch { store.update { it.copy(sources = access.chosen(it)) } }
    }

    /** The system dialog answered for [source]. */
    fun onRuntimeResult(source: DataSource, granted: Boolean) {
        if (!granted) {
            deniedBySystem.update { it + source }
            declined(source)
        }
        refresh()
    }

    /** "Not now" on a rationale, or back from system settings without granting. */
    fun decline(source: DataSource) = declined(source)

    /** "Allow …" after a decline: [source] is asked for again. */
    fun retry(source: DataSource) {
        declined.update { it - source }
        refresh()
    }

    private fun declined(source: DataSource) {
        declined.update { it + source }
        // No text messages: notification access is their fallback, so it is offered next.
        if (source == DataSource.Sms && DataSource.Notifications in access.available()) {
            setEnabled(DataSource.Notifications, true)
        }
    }

    /** O-07's app list: whether Valo reads [packageName]'s notifications. */
    fun setAppRead(packageName: String, read: Boolean) {
        viewModelScope.launch { notificationApps.setRead(packageName, read) }
    }

    /** Re-reads access, after a dialog or on coming back from system settings. */
    fun refresh() = refreshes.update { it + 1 }
}
