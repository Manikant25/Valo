package com.manikant.valo.feature.settings.impl.data

import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.feature.lock.api.ReauthResult
import com.manikant.valo.feature.lock.api.Reauthenticator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuardedStepTest {

    /** A phone with or without a screen lock whose prompt ends with [result]. */
    private class FakeReauthenticator(private val screenLock: Boolean, private val result: ReauthResult) :
        Reauthenticator {
        val titles = mutableListOf<String>()

        override fun hasScreenLock(): Boolean = screenLock

        override fun authenticate(title: String, onResult: (ReauthResult) -> Unit) {
            titles += title
            onResult(result)
        }
    }

    private var ran = 0
    private var explained: String? = null
    private val felt = mutableListOf<ValoHapticEvent>()

    private fun FakeReauthenticator.run() =
        guard("Confirm it's you", onExplain = { explained = it }, haptics = { felt += it }) { ran++ }

    @Test
    fun withAScreenLockTheStepRunsAfterThePrompt() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.Confirmed)

        reauth.run()

        assertEquals(listOf("Confirm it's you"), reauth.titles)
        assertEquals(1, ran)
        assertNull(explained)
        assertEquals(listOf(ValoHapticEvent.Confirm), felt)
    }

    @Test
    fun cancellingThePromptDoesNothing() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.Cancelled)

        reauth.run()

        assertEquals(0, ran)
        assertNull(explained)
        assertEquals(emptyList<ValoHapticEvent>(), felt)
    }

    @Test
    fun anErrorIsShownAndNothingHappens() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.Failed("Too many attempts. Try again later."))

        reauth.run()

        assertEquals(0, ran)
        assertEquals("Too many attempts. Try again later.", explained)
        assertEquals(listOf(ValoHapticEvent.Reject), felt)
    }

    @Test
    fun withoutAScreenLockNothingIsAskedAndTheTypedConfirmationStands() {
        val reauth = FakeReauthenticator(screenLock = false, ReauthResult.Cancelled)

        reauth.run()

        assertEquals(emptyList<String>(), reauth.titles)
        assertEquals(1, ran)
    }

    @Test
    fun aScreenLockRemovedDuringThePromptFallsBackToTheTypedConfirmation() {
        val reauth = FakeReauthenticator(screenLock = true, ReauthResult.NoScreenLock)

        reauth.run()

        assertEquals(1, ran)
    }
}
