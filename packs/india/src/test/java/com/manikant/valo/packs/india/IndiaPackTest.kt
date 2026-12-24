package com.manikant.valo.packs.india

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndiaPackTest {

    @Test
    fun `DLT headers carry the entity code, whatever the operator prefix and type suffix`() {
        assertEquals("HDFCBK", DltSenders.code("VM-HDFCBK-S"))
        assertEquals("HDFCBK", DltSenders.code("AD-HDFCBK"))
        assertEquals("ZENBNK", DltSenders.code(" CP-ZENBNK-T "))
        assertNull(DltSenders.code("+915546407684"))
        assertNull(DltSenders.code("PayKite"))
        assertNull(DltSenders.code("com.paykite.app"))
    }

    @Test
    fun `a code registered in mixed case reads as the same upper-case code`() {
        listOf("AD-ZenBnk", "VM-ZenBnk-T", "jd-zenbnk-s").forEach {
            assertEquals(it, "ZENBNK", DltSenders.code(it))
            assertTrue(it, DltSenders.sendsAlerts(it))
        }
        assertFalse(DltSenders.sendsAlerts("VM-ZenBnk-p"))
        assertNull(DltSenders.code("ZenBnk-S"))
    }

    @Test
    fun `a bank's codes are one family by their brand letters`() {
        val bank = setOf("ZENBNK")
        listOf("ZENBNK", "ZENBUP", "ZENBCARD").forEach { assertTrue(it, DltSenders.sentBy(it, bank)) }
        listOf("ORIBNK", "ZENOBK", "ZEN", "XZENBN").forEach { assertFalse(it, DltSenders.sentBy(it, bank)) }
        assertTrue(DltSenders.sentBy("ORIBNK", setOf("ZENBNK", "ORIBNK")))
    }

    @Test
    fun `service, transactional, government and unsuffixed headers may send alerts, promotional ones not`() {
        listOf("VM-ZENBNK-S", "CP-ZENBNK-T", "AD-ZENBNK", "JD-GOVTIN-G").forEach {
            assertTrue(it, DltSenders.sendsAlerts(it))
        }
        assertFalse(DltSenders.sendsAlerts("VM-ZENBNK-P"))
        assertEquals("ZENBNK", DltSenders.code("VM-ZENBNK-P"))
        listOf("+915546407684", "ZENBNK", "PayKite").forEach { assertFalse(it, DltSenders.sendsAlerts(it)) }
    }

    @Test
    fun `formats, seeds and bank codes are well formed`() {
        val ids = IndiaPack.formats.map { it.formatId }
        assertEquals(ids.size, ids.toSet().size)
        val formatSenders = IndiaPack.formats.flatMap { it.senders }.toSet()
        assertTrue(
            "format senders without a bank name: $formatSenders",
            IndiaPack.banks.keys.containsAll(formatSenders),
        )
        IndiaPack.banks.keys.forEach { code -> assertEquals(code, DltSenders.code("VM-$code-S")) }
        val seeds = IndiaPack.merchants.seeds
        assertEquals(seeds.size, seeds.map { it.id }.toSet().size)
        assertTrue(seeds.size >= MIN_SEEDS)
    }

    @Test
    fun `the app allow-list holds well-formed package ids and no SMS app`() {
        val packageId = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
        val apps = IndiaPack.notificationApps
        assertTrue(apps.isNotEmpty())
        apps.forEach { assertTrue(it, packageId.matches(it)) }
        assertTrue(apps.none { "messaging" in it || it.endsWith(".mms") })
    }

    @Test
    fun `defaults are the code only`() {
        assertEquals("INR", IndiaPack.defaults.currencyCode)
        assertEquals(setOf("IN"), IndiaPack.countries)
        assertEquals("1930", IndiaPack.safety.helpline)
    }

    private companion object {
        const val MIN_SEEDS = 290
    }
}
