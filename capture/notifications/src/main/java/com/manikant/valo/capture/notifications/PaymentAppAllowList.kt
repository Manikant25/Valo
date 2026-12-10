package com.manikant.valo.capture.notifications

/**
 * The apps whose notifications Valo reads: bank and UPI apps only (PROJECT §6, APP_SPEC §5).
 * Everything else, including every SMS app, is ignored before any text is looked at, so personal
 * chats never reach the app.
 *
 * Filtering by the posting app's package name needs no `QUERY_ALL_PACKAGES`: the listener is told
 * the package of each notification, and this list never asks what is installed.
 *
 * The user can add apps later (Data sources, C-04) through [packages]; an SMS app can never be added.
 */
class PaymentAppAllowList(packages: Set<String> = DEFAULT_PACKAGES) {

    val packages: Set<String> = packages - KNOWN_SMS_APPS

    /**
     * `true` when notifications from [packageName] may be read. [defaultSmsPackage] is the
     * device's current SMS app (`Telephony.Sms.getDefaultSmsPackage`), excluded even if it isn't a
     * known one.
     */
    fun isAllowed(packageName: String, defaultSmsPackage: String?): Boolean =
        packageName in packages && packageName !in KNOWN_SMS_APPS && packageName != defaultSmsPackage

    companion object {
        /**
         * Package ids only, of widely used Indian bank and UPI apps, as published on their Play
         * Store listings. Kept in this one place; verify against the store before each release.
         */
        val DEFAULT_PACKAGES: Set<String> = setOf(
            // UPI and payment apps
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp",
            "com.dreamplug.androidapp",
            "com.mobikwik_new",
            "com.naviapp",
            "money.jupiter",
            "com.epifi.paisa",
            "indwin.c3.shareapp",
            "com.enstage.wibmo.hdfc",
            // Bank apps
            "com.snapwork.hdfc",
            "com.csam.icici.bank.imobile",
            "com.sbi.lotusintouch",
            "com.sbi.SBIFreedomPlus",
            "com.axis.mobile",
            "com.msf.kbank.mobile",
            "com.bankofbaroda.mconnect",
            "com.Version1",
            "com.idfcfirstbank.optimus",
            "com.fss.indus",
            "com.canarabank.mobility",
            "com.infrasoft.uboi",
            "com.fedmobile",
        )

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
