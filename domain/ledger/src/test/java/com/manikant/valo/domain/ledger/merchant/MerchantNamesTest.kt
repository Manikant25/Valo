package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.domain.ledger.golden.INDIA_ALIASES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MerchantNamesTest {

    private fun best(vararg printed: String): String? =
        MerchantNames.best(printed.mapNotNull(INDIA_ALIASES::clean))?.display

    @Test
    fun `a written name beats a UPI ID, however long the ID`() {
        assertEquals("Ravi Kumar", best("ravikumar.rent@zenora", "ravikumar.rent@zenora", "Ravi Kumar"))
        assertEquals("Ravikumar Rent", best("ravikumar.rent@zenora"))
    }

    @Test
    fun `the most complete printing beats the most frequent`() {
        assertEquals(
            "Udupi Tiffin House",
            best("UDUPITIFFINHOU*JPR", "UDUPITIFFINHOU*JPR", "UDUPITIFFINHOU*JPR", "UDUPI TIFFIN HOUSE"),
        )
    }

    @Test
    fun `words apart, then the merchant's own case, break a tie in length`() {
        assertEquals("Highway Fuels", best("HIGHWAYFUELS*BLR", "HIGHWAYFUELS*BLR", "HIGHWAY FUELS"))
        assertEquals("ReelTime Cinemas", best("REELTIME CINEMAS", "REELTIME CINEMAS", "ReelTime Cinemas"))
    }

    @Test
    fun `nothing is invented when every printing is squashed or cut short`() {
        assertEquals("Mobitelrecharg", best("MOBITELRECHARG*BLR", "mobitel@amber"))
        assertEquals("Highwayfuels", best("HIGHWAYFUELS*BLR"))
    }

    @Test
    fun `the choice never depends on the order printings came in`() {
        val printings = listOf("CAREPLUSPHARMA*BLR", "careplus@tidewell", "CarePlus Pharmacy", "CAREPLUS PHARMACY")
        val names = listOf(printings, printings.reversed(), printings.shuffled(kotlin.random.Random(7)))
            .map { order -> best(*order.toTypedArray()) }
        assertEquals(listOf("CarePlus Pharmacy", "CarePlus Pharmacy", "CarePlus Pharmacy"), names)
    }

    @Test
    fun `no printings, no name`() {
        assertNull(best())
    }
}
