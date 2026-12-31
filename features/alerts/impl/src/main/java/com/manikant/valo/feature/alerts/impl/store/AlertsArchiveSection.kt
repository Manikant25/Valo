package com.manikant.valo.feature.alerts.impl.store

import com.manikant.valo.core.data.portability.ArchiveSettingsSection
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The alerts' switches, lock-screen choice and quiet hours in a backup (#243 QA-63), so a restored
 * phone notifies as the old one did. Only the settings travel: read and dismissed ids, scam records
 * and today's count belong to the phone they happened on.
 */
internal class AlertsArchiveSection(private val store: AlertsStore) : ArchiveSettingsSection {

    override val key: String = KEY

    override suspend fun export(): String =
        JSON.encodeToString(ArchivedAlertSettings.serializer(), store.state.first().settings.archived())

    override suspend fun restore(json: String) {
        val settings = JSON.decodeFromString(ArchivedAlertSettings.serializer(), json).toSettings()
        store.update { it.copy(settings = settings) }
    }

    companion object {
        const val KEY = "alerts"
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

/**
 * The archive's names for [AlertSettings]: part of the archive format, so a rename in code never
 * changes a backup. A name missing from an older backup takes the fresh-install default.
 */
@Serializable
internal data class ArchivedAlertSettings(
    @SerialName("pace") val pace: Boolean = false,
    @SerialName("dues") val dues: Boolean = false,
    @SerialName("refunds") val refunds: Boolean = false,
    @SerialName("scams") val scams: Boolean = false,
    @SerialName("amounts_on_lock_screen") val amountsOnLockScreen: Boolean = false,
    @SerialName("quiet_hours") val quietHours: Boolean = true,
    @SerialName("quiet_from") val quietFrom: Int = AlertSettings.DEFAULT_QUIET_FROM,
    @SerialName("quiet_until") val quietUntil: Int = AlertSettings.DEFAULT_QUIET_UNTIL,
    @SerialName("monthly_review") val monthlyReview: Boolean = false,
    @SerialName("background_reading") val backgroundReading: Boolean = true,
    @SerialName("answers_ready") val answersReady: Boolean = true,
) {
    fun toSettings() = AlertSettings(
        pace = pace,
        dues = dues,
        refunds = refunds,
        scams = scams,
        amountsOnLockScreen = amountsOnLockScreen,
        quietHours = quietHours,
        quietFrom = quietFrom.coerceIn(0, LAST_MINUTE),
        quietUntil = quietUntil.coerceIn(0, LAST_MINUTE),
        monthlyReview = monthlyReview,
        backgroundReading = backgroundReading,
        answersReady = answersReady,
    )
}

/** 23:59, the last minute of a day a quiet-hours time can name. */
private const val LAST_MINUTE = 24 * 60 - 1

internal fun AlertSettings.archived() = ArchivedAlertSettings(
    pace = pace,
    dues = dues,
    refunds = refunds,
    scams = scams,
    amountsOnLockScreen = amountsOnLockScreen,
    quietHours = quietHours,
    quietFrom = quietFrom,
    quietUntil = quietUntil,
    monthlyReview = monthlyReview,
    backgroundReading = backgroundReading,
    answersReady = answersReady,
)
