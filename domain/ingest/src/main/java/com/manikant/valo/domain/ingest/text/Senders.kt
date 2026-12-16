package com.manikant.valo.domain.ingest.text

import com.manikant.valo.domain.regions.ActiveRegions

/**
 * What a message's sender says about it. Banks send SMS from registered sender IDs, whose shape
 * each region pack's sender scheme knows; people and most scammers send from phone numbers;
 * notifications carry the app's name or package.
 */
object Senders {

    private val PHONE = Regex("""^\+?[0-9][0-9 -]{6,15}$""")

    fun isPhoneNumber(sender: String): Boolean = PHONE.matches(sender.trim())

    /**
     * The key learned templates and balance chains are stored under: the sender code an active
     * pack reads, so one bank's differently prefixed senders share templates, or the sender as
     * given, lower-cased.
     */
    fun key(sender: String, regions: ActiveRegions): String = regions.senderCode(sender) ?: sender.trim().lowercase()
}
