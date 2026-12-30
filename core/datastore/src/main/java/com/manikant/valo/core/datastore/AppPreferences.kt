package com.manikant.valo.core.datastore

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle

/**
 * Small app settings kept in DataStore (PROJECT.md §5). The defaults are what a fresh install sees.
 * Money data never lives here: it belongs in the encrypted database.
 */
data class AppPreferences(
    val theme: ThemePreference = ThemePreference.System,
    val appLock: AppLockSettings = AppLockSettings(),
    /** T-04: amounts show as "₹ ••••" until press-and-hold. */
    val privacyMode: Boolean = false,
    /**
     * How amounts are grouped and abbreviated (lakh and crore, or million and billion). `null`
     * until the user picks one: the app then follows the device region.
     */
    val numberingStyle: NumberingStyle? = null,
    /**
     * Ids of the region packs the user turned on (Settings → Regions and currency; several at
     * once, or none). `null` until they choose: the app then suggests packs from the SIM, network
     * and locale country.
     */
    val regionPacks: Set<String>? = null,
    /**
     * The ledger's home currency: every total is shown in it, and amounts in other currencies are
     * converted into it. `null` until the user picks one: the app then follows the device region.
     */
    val homeCurrency: Currency? = null,
    /**
     * Daily exchange rates (O-08, T-12): download the day's reference-rate file, the same for
     * everyone, so amounts in other currencies convert. Off until the user turns it on.
     */
    val dailyRates: Boolean = false,
    /** Chat (#304): answers to spoken questions are read aloud on the phone's offline voice. Off until turned on. */
    val readAnswersAloud: Boolean = false,
    val onboarding: OnboardingProgress = OnboardingProgress(),
)

/**
 * Settings → Appearance. `:app` maps it to the design system's `ThemeMode`, so this module needs
 * no Compose. Every enum stored here has an explicit [storageKey]: R8 may rename enum constants,
 * and a rename in code must never reset a user's choice.
 */
enum class ThemePreference(internal val storageKey: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
}

/**
 * App lock and screen privacy (L-01, T-04). The lock itself uses `BiometricPrompt`; there is no PIN
 * to store. [blockScreenshots] (on by default) blanks screenshots, screen recordings and Valo's
 * preview in recent apps.
 */
data class AppLockSettings(
    val enabled: Boolean = false,
    val timeout: LockTimeout = LockTimeout.Immediately,
    val blockScreenshots: Boolean = true,
)

/** How long Valo may stay in the background before it locks again (APP_SPEC §3). */
enum class LockTimeout(internal val storageKey: String, val millis: Long) {
    Immediately(storageKey = "immediately", millis = 0L),
    OneMinute(storageKey = "1m", millis = 60_000L),
    FiveMinutes(storageKey = "5m", millis = 300_000L),
}

/** Saved after every onboarding step, so killing the app resumes at the same screen (APP_SPEC §4). */
data class OnboardingProgress(
    val currentStep: OnboardingStep = OnboardingStep.Language,
    val completed: Boolean = false,
)

/** Onboarding screens O-01 to O-14, stored by their spec ID. */
enum class OnboardingStep(internal val storageKey: String) {
    Language("O-01"),
    Welcome("O-02"),
    PrivacyPromise("O-03"),
    AppLock("O-04"),
    ModelSetup("O-05"),
    DataSources("O-06"),
    Permissions("O-07"),
    Import("O-08"),
    ConfirmAccounts("O-09"),
    ConfirmFacts("O-10"),
    AboutYou("O-11"),
    FirstGoal("O-12"),
    Notifications("O-13"),
    Done("O-14"),

    /**
     * "Moving from another phone?" (O-02): the transfer from the old phone (D-01) or a backup
     * restore (D-03), between app lock and permissions.
     */
    Transfer("D-01"),
}
