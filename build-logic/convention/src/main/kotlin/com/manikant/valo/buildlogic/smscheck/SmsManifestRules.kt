package com.manikant.valo.buildlogic.smscheck

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What a merged app manifest may say about SMS (PROJECT.md §13, decision log in issue #11):
 * - `play`: no SMS permission and no SMS receiver at all, so the Play build needs no SMS
 *   declaration and can't read messages.
 * - `full`: exactly `READ_SMS` and `RECEIVE_SMS`, the two permissions of the "SMS-based money
 *   management" exception. Never `SEND_SMS`, MMS or WAP push.
 *
 * Pure logic over the manifest text, so it is unit-tested without Gradle; [CheckSmsPermissionsTask]
 * runs it on each variant's merged manifest.
 */
object SmsManifestRules {

    const val READ_SMS = "android.permission.READ_SMS"
    const val RECEIVE_SMS = "android.permission.RECEIVE_SMS"

    /** Permissions that read, receive or send SMS or MMS. */
    val SMS_PERMISSIONS = setOf(
        READ_SMS,
        RECEIVE_SMS,
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_MMS",
        "android.permission.RECEIVE_WAP_PUSH",
    )

    /** Broadcasts that hand an app incoming messages. */
    val SMS_ACTIONS = setOf(
        "android.provider.Telephony.SMS_RECEIVED",
        "android.provider.Telephony.SMS_DELIVER",
        "android.provider.Telephony.WAP_PUSH_RECEIVED",
        "android.provider.Telephony.WAP_PUSH_DELIVER",
    )

    /** Returns one message per broken rule; empty when the manifest is fine. */
    fun check(manifestXml: String, smsAllowed: Boolean): List<String> {
        val document = parse(manifestXml)
        val permissions = PERMISSION_TAGS.flatMap { tag -> document.elements(tag).map { it.androidName() } }.toSet()
        val smsPermissions = permissions.intersect(SMS_PERMISSIONS)
        val smsActions = document.elements("action").map { it.androidName() }.filter { it in SMS_ACTIONS }.toSet()
        return if (smsAllowed) {
            val extra = smsPermissions - setOf(READ_SMS, RECEIVE_SMS)
            val missing = setOf(READ_SMS, RECEIVE_SMS) - smsPermissions
            extra.sorted().map { "full build declares $it; only READ_SMS and RECEIVE_SMS are allowed." } +
                missing.sorted().map { "full build is missing $it: is :capture:sms linked with fullImplementation?" }
        } else {
            smsPermissions.sorted().map { "play build declares $it; SMS belongs to the full flavor only." } +
                smsActions.sorted().map { "play build has a receiver for $it; SMS belongs to the full flavor only." }
        }
    }

    private val PERMISSION_TAGS = listOf("uses-permission", "uses-permission-sdk-23")
    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        // The manifest is our own build output, but there is no reason to resolve entities either way.
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
    }.newDocumentBuilder().parse(InputSource(StringReader(xml)))

    private fun org.w3c.dom.Document.elements(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun Element.androidName(): String = getAttributeNS(ANDROID_NAMESPACE, "name")
}
