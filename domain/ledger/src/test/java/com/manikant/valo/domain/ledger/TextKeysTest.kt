package com.manikant.valo.domain.ledger

import com.manikant.valo.core.model.InstrumentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextKeysTest {

    @Test
    fun `sender headers give the issuer code, phone numbers and apps give none`() {
        assertEquals("ZENBNK", MessageHints.issuerCode("CP-ZENBNK-T"))
        assertEquals("KSTRBK", MessageHints.issuerCode("JD-KSTRBK"))
        assertNull(MessageHints.issuerCode("+915546407684"))
        assertNull(MessageHints.issuerCode("PayKite"))
    }

    @Test
    fun `one merchant's printings match, different merchants don't`() {
        assertTrue(Counterparty.sameParty("QUICKBASKET*BLR", "QuickBasket"))
        assertTrue(Counterparty.sameParty("tiffintrail.pay@zenora", "TIFFINTRAIL"))
        assertTrue(Counterparty.sameParty("udupitiffin@paykite", "Udupi Tiffin House"))
        assertTrue(Counterparty.sameParty("dailymandi01@tapsy", "DAILY MANDI VEGETABLES"))
        assertFalse(Counterparty.sameParty("quickbasket@amber", "BAZAARLY"))
        assertFalse("short keys never match by prefix", Counterparty.sameParty("ABC", "ABCD MART"))
    }

    @Test
    fun `the payee's words never decide the paying instrument`() {
        val body = "₹6,210 paid to Kestrel Bank Credit Card\nFrom Zenora Bank A/c"
        assertEquals(InstrumentType.BANK_ACCOUNT, MessageHints.instrumentType(body, "Kestrel Bank Credit Card"))
        assertEquals(InstrumentType.CREDIT_CARD, MessageHints.instrumentType(body, merchant = null))
    }

    @Test
    fun `payee words reveal top-ups, ATMs, card bills and charges`() {
        assertEquals(InstrumentType.UPI_LITE, KindCues.topup("upilite@paykite")?.type)
        assertEquals("Pocketly", KindCues.topup("Pocketly Wallet")?.provider)
        assertNull(KindCues.topup("udupitiffin@paykite"))
        assertTrue(KindCues.isAtm("ZENO ATM BLR"))
        assertFalse(KindCues.isAtm("BATMAN COMICS"))
        assertTrue(KindCues.isCardBill("amber.bill@amber"))
        assertFalse(KindCues.isCardBill("billu.barber@tapsy"))
    }
}
