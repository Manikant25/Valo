package com.manikant.valo.core.data.portability

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.core.datastore.ThemePreference
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The preferences an archive carries, under names that are part of the archive format (never
 * the DataStore keys, which may change). Only what belongs to the person, not the phone: theme,
 * privacy mode, number format, region packs, home currency, daily rates, reading answers aloud,
 * lock timeout and screenshot blocking.
 * App lock on/off is set up again on the new phone (onboarding O-04 asks before the restore), and
 * onboarding progress is the new phone's own. Unset choices are left out, so they follow the new
 * phone's region; unknown values are skipped on restore.
 */
internal object ArchiveSettings {

    private const val THEME = "theme"
    private const val PRIVACY_MODE = "privacy_mode"
    private const val NUMBERING = "numbering_style"
    private const val REGION_PACKS = "region_packs"
    private const val HOME_CURRENCY = "home_currency"
    private const val DAILY_RATES = "daily_rates"
    private const val READ_ANSWERS_ALOUD = "read_answers_aloud"
    private const val LOCK_TIMEOUT = "lock_timeout"
    private const val BLOCK_SCREENSHOTS = "block_screenshots"

    private val themes = mapOf(
        ThemePreference.System to "system",
        ThemePreference.Light to "light",
        ThemePreference.Dark to "dark",
    )
    private val numbering = mapOf(NumberingStyle.Indian to "indian", NumberingStyle.International to "international")
    private val timeouts = mapOf(
        LockTimeout.Immediately to "immediately",
        LockTimeout.OneMinute to "1m",
        LockTimeout.FiveMinutes to "5m",
    )

    fun snapshot(preferences: AppPreferences): JsonObject = buildJsonObject {
        put(THEME, themes.getValue(preferences.theme))
        put(PRIVACY_MODE, preferences.privacyMode)
        preferences.numberingStyle?.let { put(NUMBERING, numbering.getValue(it)) }
        preferences.regionPacks?.let { packs -> put(REGION_PACKS, JsonArray(packs.sorted().map(::JsonPrimitive))) }
        preferences.homeCurrency?.let { put(HOME_CURRENCY, it.code) }
        put(DAILY_RATES, preferences.dailyRates)
        put(READ_ANSWERS_ALOUD, preferences.readAnswersAloud)
        put(LOCK_TIMEOUT, timeouts.getValue(preferences.appLock.timeout))
        put(BLOCK_SCREENSHOTS, preferences.appLock.blockScreenshots)
    }

    suspend fun apply(settings: JsonObject, repository: AppPreferencesRepository) {
        settings.string(THEME)?.let { value -> themes.keyFor(value)?.let { repository.setTheme(it) } }
        settings.boolean(PRIVACY_MODE)?.let { repository.setPrivacyMode(it) }
        settings.string(NUMBERING)?.let { value -> numbering.keyFor(value)?.let { repository.setNumberingStyle(it) } }
        (settings[REGION_PACKS] as? JsonArray)?.let { packs ->
            repository.setRegionPacks(packs.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet())
        }
        settings.string(HOME_CURRENCY)?.let(Currency::forCode)?.let { repository.setHomeCurrency(it) }
        settings.boolean(DAILY_RATES)?.let { repository.setDailyRates(it) }
        settings.boolean(READ_ANSWERS_ALOUD)?.let { repository.setReadAnswersAloud(it) }
        settings.string(LOCK_TIMEOUT)?.let { value -> timeouts.keyFor(value)?.let { repository.setLockTimeout(it) } }
        settings.boolean(BLOCK_SCREENSHOTS)?.let { repository.setBlockScreenshots(it) }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeIf {
        !it.isString
    }?.booleanOrNull

    private fun <K> Map<K, String>.keyFor(value: String): K? = entries.firstOrNull { it.value == value }?.key
}
