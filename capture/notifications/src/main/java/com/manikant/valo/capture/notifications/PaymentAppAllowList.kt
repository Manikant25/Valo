package com.manikant.valo.capture.notifications

/**
 * The apps whose notifications Valo reads: bank and payment apps only (PROJECT §6, APP_SPEC §5),
 * as the region packs list them (`:app` builds it from the packs).
 * Everything else, including every SMS app, is ignored before any text is looked at, so personal
 * chats never reach the app.
 *
 * Filtering by the posting app's package name needs no `QUERY_ALL_PACKAGES`: the listener is told
 * the package of each notification, and this list never asks what is installed.
 *
 * The user's [NotificationAppChoice] (O-07, later C-04) turns known apps off and adds other apps;
 * an SMS app can never be added.
 */
class PaymentAppAllowList(packages: Set<String>) {

    val packages: Set<String> = packages - KNOWN_SMS_APPS

    /**
     * `true` when notifications from [packageName] may be read. [defaultSmsPackage] is the
     * device's current SMS app (`Telephony.Sms.getDefaultSmsPackage`), excluded even if it isn't a
     * known one.
     */
    fun isAllowed(packageName: String, defaultSmsPackage: String?, choice: NotificationAppChoice? = null): Boolean =
        isCandidate(packageName, choice) && !isSmsApp(packageName, defaultSmsPackage) &&
            (choice == null || packageName !in choice.removed)

    /**
     * Cheap first check, before the default SMS app is looked up: a known app, or one the user
     * added. Before the choice is read ([choice] `null`) only known apps pass.
     */
    fun isCandidate(packageName: String, choice: NotificationAppChoice?): Boolean =
        packageName in packages || (choice != null && packageName in choice.added)

    /** Never offered, never read: a known SMS app or the device's current one. */
    fun isSmsApp(packageName: String, defaultSmsPackage: String?): Boolean =
        packageName in KNOWN_SMS_APPS || packageName == defaultSmsPackage

    companion object {
        /**
         * SMS apps, never read even if added by mistake: their notifications are the user's
         * personal messages. Bank SMS come through the SMS source (full build) instead.
         */
        val KNOWN_SMS_APPS: Set<String> = setOf(
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.android.messaging",
            "com.samsung.android.messaging",
            "com.oneplus.mms",
            "com.motorola.messaging",
            "com.miui.smsextra",
            "com.coloros.mms",
            "com.oppo.mms",
            "com.vivo.mms",
            "com.truecaller",
            "com.microsoft.android.smsorganizer",
        )
    }
}
