package com.manikant.valo.feature.onboarding.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.OnboardingProgress
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.feature.onboarding.impl.flow.DataStoreOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.InMemoryOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingExtras
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingFlow
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingViewModel
import com.manikant.valo.feature.onboarding.impl.flow.RestoreMarker
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * *Moving from another phone?* with a backup file (D-03): the restore restarts the app, and
 * onboarding must pick up at permissions (they don't move between phones), then You're set. Never
 * back at the first screen, never past permissions while a source still needs access.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestoreResumeTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val sources = FakeSources(sms = true)

    private fun atTransfer() = FakePreferences(AppPreferences(onboarding = OnboardingProgress(OnboardingStep.Transfer)))

    /** A new view model over the same stores is what the app's restart produces. */
    private fun restart(prefs: FakePreferences, store: InMemoryOnboardingStateStore) =
        OnboardingViewModel(prefs, store, SourceAccess(sources::statuses))

    @Test
    fun afterARestoreTheTransferResumesAtPermissionsThenDone() {
        val moving = OnboardingPath.MovingPhones
        assertEquals(
            OnboardingStep.Permissions,
            OnboardingFlow.resumeAt(OnboardingStep.Transfer, moving, restored = true),
        )
        // Every chosen source already has access: nothing to ask, so You're set.
        assertEquals(
            OnboardingStep.Done,
            OnboardingFlow.resumeAt(OnboardingStep.Transfer, moving, restored = true, needsPermissions = false),
        )
        assertEquals(
            OnboardingStep.Transfer,
            OnboardingFlow.resumeAt(OnboardingStep.Transfer, moving, restored = false),
        )
        // The marker only moves the transfer screen on; any later screen stays where it was.
        assertEquals(
            OnboardingStep.Permissions,
            OnboardingFlow.resumeAt(OnboardingStep.Permissions, moving, restored = true),
        )
        assertEquals(OnboardingStep.Done, OnboardingFlow.resumeAt(OnboardingStep.Done, moving, restored = true))
        // The fresh path has no transfer screen: the old rule.
        assertEquals(
            OnboardingStep.Language,
            OnboardingFlow.resumeAt(OnboardingStep.Transfer, OnboardingPath.Fresh, restored = true),
        )
    }

    @Test
    fun aRestoreFromTheTransferScreenResumesAtPermissionsAfterTheRestart() = runTest {
        val prefs = atTransfer()
        val store =
            InMemoryOnboardingStateStore(OnboardingExtras(path = OnboardingPath.MovingPhones, termsAccepted = true))
        val before = restart(prefs, store)
        assertEquals(OnboardingStep.Transfer, before.state.value?.step)
        assertFalse(before.state.value!!.restoredFromBackup)

        // The restore screen tells its listeners once the data is replaced, then the app restarts.
        RestoreMarker(prefs, store).onBackupRestored()
        val after = restart(prefs, store)

        assertEquals(OnboardingStep.Permissions, after.state.value?.step)
        assertEquals(OnboardingPath.MovingPhones, after.state.value?.path)
        assertEquals(
            "saved, so a second restart agrees",
            OnboardingStep.Permissions,
            prefs.stored.value.onboarding.currentStep,
        )
        assertFalse(prefs.stored.value.onboarding.completed)

        sources.smsAccess = true
        sources.notificationAccess = true
        after.next()
        assertEquals(OnboardingStep.Done, after.state.value?.step)
    }

    @Test
    fun goingBackToTheTransferAfterARestoreShowsItRestored() = runTest {
        val prefs = atTransfer()
        val store = InMemoryOnboardingStateStore(OnboardingExtras(path = OnboardingPath.MovingPhones))
        RestoreMarker(prefs, store).onBackupRestored()
        val vm = restart(prefs, store)
        assertEquals(OnboardingStep.Permissions, vm.state.value?.step)

        assertTrue(vm.back())
        assertEquals(OnboardingStep.Transfer, vm.state.value?.step)
        assertTrue(vm.state.value!!.restoredFromBackup)
        vm.next()
        assertEquals(OnboardingStep.Permissions, vm.state.value?.step)
    }

    @Test
    fun aCancelledOrFailedRestoreStaysOnTheTransferScreen() = runTest {
        val prefs = atTransfer()
        val store = InMemoryOnboardingStateStore(OnboardingExtras(path = OnboardingPath.MovingPhones))
        // No listener call: the restore screen only tells them after the data was replaced.
        val vm = restart(prefs, store)
        assertEquals(OnboardingStep.Transfer, vm.state.value?.step)
        assertFalse(store.extras.first().restoredFromBackup)
        assertEquals(OnboardingStep.Transfer, prefs.stored.value.onboarding.currentStep)
    }

    @Test
    fun aRestoreFromSettingsAfterSetupChangesNothing() = runTest {
        val prefs =
            FakePreferences(AppPreferences(onboarding = OnboardingProgress(OnboardingStep.Done, completed = true)))
        val store = InMemoryOnboardingStateStore()
        RestoreMarker(prefs, store).onBackupRestored()
        assertFalse(store.extras.first().restoredFromBackup)
    }

    @Test
    fun theMarkerIsKeptInOnboardingsOwnFile() = runTest {
        val file = File(folder.root, "onboarding.preferences_pb")
        val first = DataStoreOnboardingStateStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { file })
        first.update { it.copy(path = OnboardingPath.MovingPhones, restoredFromBackup = true) }
        assertTrue(first.extras.first().restoredFromBackup)

        // Another process (the restart) reads the same file afresh.
        val reread = File(folder.root, "copy.preferences_pb").also { file.copyTo(it) }
        val second =
            DataStoreOnboardingStateStore(PreferenceDataStoreFactory.create(scope = backgroundScope) { reread })
        val extras = second.extras.first()
        assertTrue(extras.restoredFromBackup)
        assertEquals(OnboardingPath.MovingPhones, extras.path)
    }
}
