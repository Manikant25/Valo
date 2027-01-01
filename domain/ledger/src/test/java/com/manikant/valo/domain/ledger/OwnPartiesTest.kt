package com.manikant.valo.domain.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #294: the user's own name, however a bank prints it, and nobody else's. Synthetic names only. */
class OwnPartiesTest {

    private val india = setOf("shri", "smt")
    private val own = OwnParties(listOf("Arjun Kumar Mehta"), india)

    @Test
    fun `the printed variants of a full name are the user`() {
        listOf(
            "ARJUN KUMAR MEHTA",
            "arjun  kumar mehta",
            "MR ARJUN KUMAR MEHTA",
            "Shri Arjun Kumar Mehta",
            "MEHTA ARJUN KUMAR",
            "ARJUN MEHTA",
            "A K MEHTA",
            "MEHTA A K",
            "ARJUN K. MEHTA",
            "ARJUN KUMAR MEH",
            "ARJUNKUMARMEH",
        ).forEach { assertTrue(it, own.isOwner(it)) }
    }

    @Test
    fun `other people, one word and UPI IDs are not`() {
        listOf(
            "ARJUN SINGH",
            "PRIYA MEHTA",
            "ARJUN",
            "MEHTA",
            "A K",
            "ARJUN MEH",
            "arjun.mehta@zenora",
            "ARJUN KUMAR MEHTA TRADERS",
        ).forEach { assertFalse(it, own.isOwner(it)) }
    }

    @Test
    fun `a printed middle initial the profile lacks still matches, with two whole parts`() {
        val short = OwnParties(listOf("Arjun Mehta"))

        assertTrue(short.isOwner("ARJUN K MEHTA"))
        assertFalse(short.isOwner("K MEHTA"))
    }

    @Test
    fun `a one-word profile name is only a first name, never a match on its own`() {
        val firstOnly = OwnParties(listOf("Arjun"))

        assertFalse(firstOnly.isOwner("ARJUN"))
        assertFalse(firstOnly.isOwner("ARJUN K MEHTA"))
        assertTrue(firstOnly.sharesFirstName("ARJUN K MEHTA"))
        assertTrue(firstOnly.sharesFirstName("MEHTA ARJUN"))
        assertFalse(firstOnly.sharesFirstName("ARJUN"))
        assertFalse(firstOnly.sharesFirstName("PRIYA MEHTA"))
    }

    @Test
    fun `a learned one-word name still matches exactly, as before`() {
        val learned = OwnParties().apply { addOwnerName("SELFACCOUNT") }

        assertTrue(learned.isOwner("selfaccount"))
    }

    @Test
    fun `a UPI ID is the user's only once learned`() {
        assertFalse(own.isOwnHandle("arjun.mehta@zenora"))

        own.recordOwnHandle("Arjun.Mehta@zenora")

        assertTrue(own.isOwnHandle("arjun.mehta@zenora"))
        assertFalse(own.isOwnHandle("ARJUN MEHTA"))
    }

    @Test
    fun `two printings of one name share a person key`() {
        assertEquals(own.personKey("MR ARJUN MEHTA"), own.personKey("Mehta Arjun"))
        assertEquals(null, own.personKey("arjun@zenora"))
    }

    @Test
    fun `a refused name never matches or is learned, and a confirmed one always does`() {
        val parties = OwnParties(listOf("Arjun Mehta"))
        parties.refuse("A MEHTA")
        parties.confirm("Cousin Account")
        parties.confirm("arjun.m@zenora")
        parties.refuse("family@zenora")
        parties.recordOwnHandle("family@zenora")

        assertFalse(parties.isOwner("A MEHTA"))
        assertFalse(parties.isOwner("MEHTA A"))
        assertTrue(parties.isOwner("ARJUN MEHTA"))
        assertTrue(parties.isOwner("COUSIN ACCOUNT"))
        assertTrue(parties.isSelf("arjun.m@zenora"))
        assertFalse(parties.isSelf("family@zenora"))
    }
}
