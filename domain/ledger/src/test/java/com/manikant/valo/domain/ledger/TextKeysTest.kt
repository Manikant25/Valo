package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.ledger.golden.INDIA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextKeysTest {

    @Test
    fun `sender headers give the issuer code, phone numbers and apps give none`() {
        assertEquals("ZENBNK", INDIA.senderCode("CP-ZENBNK-T"))
        assertEquals("KSTRBK", INDIA.senderCode("JD-KSTRBK"))
        assertNull(INDIA.senderCode("+915546407684"))
        assertNull(INDIA.senderCode("PayKite"))
    }

    @Test
    fun `one merchant's printings match, different merchants don't`() {
        assertTrue(Counterparty.sameParty("QUICKBASKET*BLR", "QuickBasket", INDIA.handleNoise))
        assertTrue(Counterparty.sameParty("tiffintrail.pay@zenora", "TIFFINTRAIL", INDIA.handleNoise))
        assertTrue(Counterparty.sameParty("udupitiffin@paykite", "Udupi Tiffin House", INDIA.handleNoise))
        assertTrue(Counterparty.sameParty("dailymandi01@tapsy", "DAILY MANDI VEGETABLES", INDIA.handleNoise))
        assertFalse(Counterparty.sameParty("quickbasket@amber", "BAZAARLY", INDIA.handleNoise))
        assertFalse("short keys never match by prefix", Counterparty.sameParty("ABC", "ABCD MART", INDIA.handleNoise))
    }

    @Test
    fun `the payee's words never decide the paying instrument`() {
        val body = "₹6,210 paid to Kestrel Bank Credit Card\nFrom Zenora Bank A/c"
        assertEquals(InstrumentType.BANK_ACCOUNT, MessageHints.instrumentType(body, "Kestrel Bank Credit Card", INDIA))
        assertEquals(InstrumentType.CREDIT_CARD, MessageHints.instrumentType(body, merchant = null, INDIA))
    }

    @Test
    fun `payee words reveal top-ups, ATMs, card bills and charges`() {
        assertEquals(InstrumentType.UPI_LITE, KindCues.topup("upilite@paykite", INDIA)?.type)
        assertEquals("Pocketly", KindCues.topup("Pocketly Wallet", INDIA)?.provider)
        assertNull(KindCues.topup("udupitiffin@paykite", INDIA))
        assertTrue(KindCues.isAtm("ZENO ATM BLR"))
        assertFalse(KindCues.isAtm("BATMAN COMICS"))
        assertTrue(KindCues.isCardBill("amber.bill@amber"))
        assertFalse(KindCues.isCardBill("billu.barber@tapsy"))
    }
}
