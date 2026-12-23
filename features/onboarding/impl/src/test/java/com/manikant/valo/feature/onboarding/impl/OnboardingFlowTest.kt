package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.core.datastore.OnboardingStep.AboutYou
import com.manikant.valo.core.datastore.OnboardingStep.AppLock
import com.manikant.valo.core.datastore.OnboardingStep.ConfirmAccounts
import com.manikant.valo.core.datastore.OnboardingStep.ConfirmFacts
import com.manikant.valo.core.datastore.OnboardingStep.DataSources
import com.manikant.valo.core.datastore.OnboardingStep.Done
import com.manikant.valo.core.datastore.OnboardingStep.Import
import com.manikant.valo.core.datastore.OnboardingStep.Language
import com.manikant.valo.core.datastore.OnboardingStep.ModelSetup
import com.manikant.valo.core.datastore.OnboardingStep.Notifications
import com.manikant.valo.core.datastore.OnboardingStep.Permissions
import com.manikant.valo.core.datastore.OnboardingStep.PrivacyPromise
import com.manikant.valo.core.datastore.OnboardingStep.Transfer
import com.manikant.valo.core.datastore.OnboardingStep.Welcome
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingFlow
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath.Fresh
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath.MovingPhones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingFlowTest {

    private fun walk(path: com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath, permissions: Boolean) =
        generateSequence(Language) { OnboardingFlow.next(it, path, permissions) }.toList()

    @Test
    fun aNewUserSeesEveryScreenInTheSpecsOrder() {
        assertEquals(OnboardingStep.entries - Transfer, walk(Fresh, permissions = true))
    }

    @Test
    fun permissionsArePassedOverWhenNothingNeedsAccess() {
        assertEquals(OnboardingStep.entries - Transfer - Permissions, walk(Fresh, permissions = false))
        assertEquals(DataSources, OnboardingFlow.previous(Import, Fresh, needsPermissions = false))
        assertEquals(Permissions, OnboardingFlow.previous(Import, Fresh, needsPermissions = true))
    }

    @Test
    fun movingPhonesAsksOnlyWhatCantMove() {
        assertEquals(
            listOf(Language, Welcome, PrivacyPromise, AppLock, Transfer, Permissions, Done),
            walk(MovingPhones, permissions = true),
        )
        assertEquals(Done, OnboardingFlow.next(Transfer, MovingPhones, needsPermissions = false))
    }

    @Test
    fun backStopsAtTheFirstScreen() {
        assertNull(OnboardingFlow.previous(Language, Fresh, needsPermissions = true))
        assertEquals(Language, OnboardingFlow.previous(Welcome, Fresh, needsPermissions = true))
        assertNull(OnboardingFlow.next(Done, Fresh, needsPermissions = true))
    }

    @Test
    fun onlyAppLockAndTheScreensAfterAccountsCanBeSkipped() {
        val skippable = OnboardingStep.entries.filter { OnboardingFlow.canSkip(it, Fresh) }
        assertEquals(listOf(AppLock, ConfirmFacts, AboutYou, OnboardingStep.FirstGoal, Notifications), skippable)
        val skipRest = OnboardingStep.entries.filter { OnboardingFlow.canSkipRest(it, Fresh) }
        assertEquals(listOf(ConfirmFacts, AboutYou, OnboardingStep.FirstGoal, Notifications), skipRest)
        assertFalse(OnboardingFlow.canSkipRest(ConfirmAccounts, Fresh))
        assertFalse(OnboardingFlow.canSkip(Import, Fresh))
        assertTrue(OnboardingFlow.canSkip(AppLock, MovingPhones))
        assertFalse(OnboardingFlow.canSkipRest(Transfer, MovingPhones))
    }

    @Test
    fun aRestartResumesAtTheSavedStepWhenItBelongsToThePath() {
        assertEquals(ModelSetup, OnboardingFlow.resumeAt(ModelSetup, Fresh))
        assertEquals(Language, OnboardingFlow.resumeAt(Transfer, Fresh))
        assertEquals(Language, OnboardingFlow.resumeAt(ModelSetup, MovingPhones))
        assertEquals(5 to 7, OnboardingFlow.position(Transfer, MovingPhones))
        assertEquals(14 to 14, OnboardingFlow.position(Done, Fresh))
    }
}
