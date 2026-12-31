package com.manikant.valo.domain.ledger.merchant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillKindsTest {

    @Test
    fun `a payee's name says its kind of bill in plain English words`() {
        mapOf(
            "City Power Board" to BillKinds.ELECTRICITY,
            "Northern Electricity Supply" to BillKinds.ELECTRICITY,
            "Green Energy Co" to BillKinds.ELECTRICITY,
            "Metro Water Works" to BillKinds.WATER,
            "Jyoti Gas Agency" to BillKinds.GAS,
            "NetNova Broadband" to BillKinds.INTERNET,
            "SpeedFiber" to null,
            "Home WiFi Co" to BillKinds.INTERNET,
            "StarView DTH" to BillKinds.TV,
            "MobiTel Recharge" to BillKinds.PHONE,
        ).forEach { (name, kind) -> assertEquals(name, kind, BillKinds.fromName(name)) }
    }

    @Test
    fun `a word inside another word isn't one, and most names say no kind`() {
        assertNull(BillKinds.fromName("Powerhouse Gym"))
        assertNull(BillKinds.fromName("Waterstones"))
        assertNull(BillKinds.fromName("Kiran Rao"))
    }

    @Test
    fun `each kind's bills as an answer writes them`() {
        assertEquals("electricity bills", BillKinds.bills(BillKinds.ELECTRICITY))
        assertEquals("phone bills or recharges", BillKinds.bills(BillKinds.PHONE))
        assertEquals("TV bills", BillKinds.bills(BillKinds.TV))
    }
}
