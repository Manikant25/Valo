package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.domain.ledger.golden.INDIA_ALIASES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantAliasesTest {

    private fun key(printed: String) = INDIA_ALIASES.clean(printed)?.key

    @Test
    fun `casing, spacing and punctuation never matter`() {
        assertEquals("udupitiffinhouse", key("Udupi Tiffin House"))
        assertEquals("udupitiffinhouse", key("UDUPI  TIFFIN-HOUSE"))
        assertEquals("Udupi Tiffin House", INDIA_ALIASES.clean("UDUPI TIFFIN HOUSE")?.display)
    }

    @Test
    fun `a UPI ID's local part printed without its handle is shown without the digits, keyed as before (#294)`() {
        val printed = INDIA_ALIASES.clean("CORNERSHOP52718830")

        assertEquals("Cornershop", printed?.display)
        assertEquals("cornershop52718830", printed?.key)
        assertEquals("Shop 24", INDIA_ALIASES.clean("SHOP 24")?.display)
        assertEquals("Ab123456", INDIA_ALIASES.clean("AB123456")?.display)
    }

    @Test
    fun `a word printed in mixed case keeps the merchant's own spelling`() {
        assertEquals("QuickBasket", INDIA_ALIASES.clean("QuickBasket")?.display)
        assertEquals("Tollway FASTag", INDIA_ALIASES.clean("Tollway FASTag")?.display)
        assertEquals("Quickbasket", INDIA_ALIASES.clean("QUICKBASKET*BLR")?.display)
        assertEquals("Quickbasket", INDIA_ALIASES.clean("quickbasket@amber")?.display)
        assertEquals("quickbasket", INDIA_ALIASES.clean("QuickBasket")?.key)
    }

    @Test
    fun `card descriptors keep the merchant part, not the gateway or the city`() {
        assertEquals("udupitiffinhou", key("UDUPITIFFINHOU*JPR"))
        assertEquals("swiggy", key("PAYU*SWIGGY"))
        assertEquals("swiggy", key("RAZORPAY * Swiggy"))
        assertEquals("youtubepremium", key("GOOGLE *YouTubePremium"))
        assertEquals("amznpay", key("AMZN PAY*IN"))
    }

    @Test
    fun `UPI IDs keep the local part without handle, app noise and trailing digits`() {
        val vpa = INDIA_ALIASES.clean("nehaverma02@paykite")!!
        assertEquals("nehaverma", vpa.key)
        assertTrue(vpa.isVpa)
        assertEquals("tiffintrail", key("tiffintrail.pay@zenora"))
        assertEquals("swiggy", key("rzp.swiggy@okaxis"))
        assertEquals("anilsharma", key("anil.sharma61@tapsy"))
        assertEquals("Anil Sharma", INDIA_ALIASES.clean("anil.sharma61@tapsy")?.display)
    }

    @Test
    fun `references and legal suffixes are dropped`() {
        assertEquals("swiggy", key("Swiggy Ref 600210513469"))
        assertEquals("swiggy", key("SWIGGY ORDER 1234567"))
        assertEquals("bluepeakmedia", key("BLUEPEAK MEDIA LLP"))
        assertEquals("sahyogtextiles", key("SAHYOG TEXTILES PVT LTD"))
        assertEquals("zomato", key("Zomato #98431"))
        assertEquals("trendora", key("EMI 6/12 TRENDORA"))
    }

    @Test
    fun `a platform name on its own is the merchant`() {
        assertEquals("googleplay", key("Google Play"))
        assertEquals("paytm", key("PAYTM"))
        assertEquals("paytm", key("paytm@paytm"))
    }

    @Test
    fun `nothing to name gives nothing`() {
        assertNull(INDIA_ALIASES.clean("   "))
        assertNull(INDIA_ALIASES.clean("12345678@ybl"))
        assertFalse(INDIA_ALIASES.clean("QuickBasket")!!.isVpa)
    }
}
