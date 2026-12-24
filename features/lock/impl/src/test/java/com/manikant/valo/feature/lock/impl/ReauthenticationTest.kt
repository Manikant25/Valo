package com.manikant.valo.feature.lock.impl

import com.manikant.valo.feature.lock.api.ReauthResult
import org.junit.Assert.assertEquals
import org.junit.Test

class ReauthenticationTest {

    @Test
    fun mapsThePromptsOutcomes() {
        assertEquals(ReauthResult.Confirmed, LockAuthOutcome.Success.toReauthResult())
        assertEquals(ReauthResult.Cancelled, LockAuthOutcome.Dismissed.toReauthResult())
        assertEquals(ReauthResult.NoScreenLock, LockAuthOutcome.NoScreenLock.toReauthResult())
        assertEquals(ReauthResult.Failed("Locked out"), LockAuthOutcome.Failed("Locked out").toReauthResult())
    }

    @Test
    fun eachResultGoesToTheWaitingCallerOnce() {
        val pending = PendingReauth()
        val got = mutableListOf<ReauthResult>()
        pending.callback = { got += it }

        pending.deliver(ReauthResult.Confirmed)
        pending.deliver(ReauthResult.Confirmed)

        assertEquals(listOf<ReauthResult>(ReauthResult.Confirmed), got)
    }

    @Test
    fun aResultWithNobodyWaitingIsDropped() {
        val pending = PendingReauth()

        pending.deliver(ReauthResult.Confirmed)

        assertEquals(null, pending.callback)
    }
}
