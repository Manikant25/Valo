package com.manikant.valo.domain.regions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionPackRegistryTest {

    private fun pack(id: String, country: String, prefix: String) = object : RegionPack {
        override val id = id
        override val countries = setOf(country)
        override val defaults = RegionDefaults("XTS", DateOrder.DAY_MONTH_YEAR, listOf("en"))
        override val senders =
            SenderScheme { sender -> sender.removePrefix(prefix).takeIf { sender.startsWith(prefix) } }
        override val formats = emptyList<com.manikant.valo.domain.regions.formats.MessageFormat>()
        override val classifier = ClassifierRules()
        override val rails = RailRules()
        override val banks = mapOf("${prefix}BANK" to "$id bank")
        override val merchants = MerchantRules()
        override val statements = StatementRules()
        override val safety = ScamHelp("scam_help_$id", null, null)
        override val notificationApps = setOf("app.$id")
    }

    private val north = pack("nn", "NN", "N-")
    private val south = pack("ss", "SS", "S-")
    private val registry = RegionPackRegistry(listOf(south, north))

    @Test
    fun `signals suggest every pack covering the SIM, network or locale country`() {
        assertEquals(setOf("nn"), registry.suggest(RegionSignals(localeCountry = "nn")))
        assertEquals(
            setOf("nn", "ss"),
            registry.suggest(RegionSignals(simCountries = listOf("NN", " "), networkCountry = "SS")),
        )
        assertTrue(registry.suggest(RegionSignals(localeCountry = "ZZ")).isEmpty())
    }

    @Test
    fun `the user's choice wins over the signals, and an empty choice means no pack`() {
        val signals = RegionSignals(localeCountry = "NN")
        assertEquals(setOf("nn"), registry.active(null, signals).ids)
        assertEquals(setOf("ss"), registry.active(setOf("ss", "unknown"), signals).ids)
        assertTrue(registry.active(emptySet(), signals).isEmpty)
    }

    @Test
    fun `several packs are active at once, in id order, and the sender scheme picks the pack`() {
        val both = registry.select(setOf("ss", "nn"))
        assertEquals(listOf("nn", "ss"), both.packs.map { it.id })
        assertEquals("ss", both.senderOf("S-XBANK")?.first?.id)
        assertEquals("XBANK", both.senderCode("N-XBANK"))
        assertEquals("ss bank", both.bankName("S-BANK"))
        assertNull(both.senderCode("+15550100"))
        assertEquals(setOf("app.nn", "app.ss"), both.notificationApps)
        assertEquals(ScamHelp.GENERIC, both.scamHelp)
    }

    @Test
    fun `no pack knows nothing`() {
        val none = ActiveRegions.NONE
        assertNull(none.senderCode("N-XBANK"))
        assertTrue(none.classifierRules.isEmpty() && none.merchantSeeds.isEmpty())
        assertEquals(ScamHelp.GENERIC, none.scamHelp)
        assertEquals(listOf("nn"), registry.inactiveFor("N-XBANK", none).map { it.id })
    }
}
