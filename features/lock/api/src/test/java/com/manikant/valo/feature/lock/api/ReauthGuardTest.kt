package com.manikant.valo.feature.lock.api

import org.junit.Assert.assertEquals
import org.junit.Test

class ReauthGuardTest {

    @Test
    fun asksWhenThePhoneHasAScreenLock() {
        assertEquals(ReauthStep.Ask, ReauthGuard.onConfirmed(hasScreenLock = true))
    }

    @Test
    fun goesAheadOnTheTypedConfirmationWithoutAScreenLock() {
        assertEquals(ReauthStep.Proceed, ReauthGuard.onConfirmed(hasScreenLock = false))
    }

    @Test
    fun proceedsOnlyOnceTheUserIsConfirmed() {
        assertEquals(ReauthStep.Proceed, ReauthGuard.onResult(ReauthResult.Confirmed))
    }

    @Test
    fun cancellingDoesNothing() {
        assertEquals(ReauthStep.Stay, ReauthGuard.onResult(ReauthResult.Cancelled))
    }

    @Test
    fun aFailureIsExplainedAndDoesNothing() {
        assertEquals(
            ReauthStep.Explain("Too many attempts"),
            ReauthGuard.onResult(ReauthResult.Failed("Too many attempts")),
        )
    }

    @Test
    fun aScreenLockRemovedMeanwhileFallsBackToTheTypedConfirmation() {
        assertEquals(ReauthStep.Proceed, ReauthGuard.onResult(ReauthResult.NoScreenLock))
    }
}
