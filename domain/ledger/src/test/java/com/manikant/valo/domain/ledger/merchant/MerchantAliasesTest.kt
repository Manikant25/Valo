package com.manikant.valo.domain.ledger.merchant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantAliasesTest {

    private fun key(printed: String) = MerchantAliases.clean(printed)?.key

    @Test
    fun `casing, spacing and punctuation never matter`() {
        assertEquals("udupitiffinhouse", key("Udupi Tiffin House"))
        assertEquals("udupitiffinhouse", key("UDUPI  TIFFIN-HOUSE"))
        assertEquals("Udupi Tiffin House", MerchantAliases.clean("UDUPI TIFFIN HOUSE")?.display)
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
        val vpa = MerchantAliases.clean("nehaverma02@paykite")!!
        assertEquals("nehaverma", vpa.key)
        assertTrue(vpa.isVpa)
        assertEquals("tiffintrail", key("tiffintrail.pay@zenora"))
        assertEquals("swiggy", key("rzp.swiggy@okaxis"))
        assertEquals("anilsharma", key("anil.sharma61@tapsy"))
        assertEquals("Anil Sharma", MerchantAliases.clean("anil.sharma61@tapsy")?.display)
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
        assertNull(MerchantAliases.clean("   "))
        assertNull(MerchantAliases.clean("12345678@ybl"))
        assertFalse(MerchantAliases.clean("QuickBasket")!!.isVpa)
    }
}
