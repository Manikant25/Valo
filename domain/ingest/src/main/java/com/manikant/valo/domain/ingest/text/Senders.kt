package com.manikant.valo.domain.ingest.text

/**
 * What a message's sender says about it. Indian banks send SMS from registered headers
 * (`VM-ZENBNK-T`: operator and circle, sender code, an optional type suffix); people and most
 * scammers send from phone numbers; notifications carry the app's name or package.
 */
object Senders {

    private val SMS_HEADER = Regex("""^[A-Z]{2}-([A-Z0-9]{3,9})(?:-[A-Z])?$""")
    private val PHONE = Regex("""^\+?[0-9][0-9 -]{6,15}$""")

    /** `"CP-ZENBNK-T"` → `"ZENBNK"`; `null` when [sender] isn't an SMS header. */
    fun headerCode(sender: String): String? = SMS_HEADER.matchEntire(sender.trim())?.groupValues?.get(1)

    fun isHeader(sender: String): Boolean = headerCode(sender) != null

    fun isPhoneNumber(sender: String): Boolean = PHONE.matches(sender.trim())

    /**
     * The key learned templates and balance chains are stored under: the SMS sender code, so
     * `VM-ZENBNK-T` and `AD-ZENBNK` share templates, or the app sender as given, lower-cased.
     */
    fun key(sender: String): String = headerCode(sender) ?: sender.trim().lowercase()
}
