package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.flow.InMemoryOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import com.manikant.valo.feature.onboarding.impl.steps.PermissionAsk
import com.manikant.valo.feature.onboarding.impl.steps.SourcesUiState
import com.manikant.valo.feature.onboarding.impl.steps.SourcesViewModel
import com.manikant.valo.feature.onboarding.impl.ui.PermissionsContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * O-07 after a "no" (#243 QA-32): the next source is still offered, a declined one can be tried
 * again, and the screen never says "all set" while something is off.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class PermissionsRetryTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun deniedSmsOffersNotificationAccessEvenWhenItWasTurnedOff() = runTest {
        val store = InMemoryOnboardingStateStore()
        val sources = FakeSources(sms = true)
        val vm = SourcesViewModel(SourceAccess(sources::statuses), store, FakeNotificationApps())
        vm.setEnabled(DataSource.Notifications, false)
        assertEquals(PermissionAsk.Runtime(DataSource.Sms, listOf(FakeSources.READ_SMS)), vm.state.value.asking)

        vm.onRuntimeResult(DataSource.Sms, granted = false)

        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)
        assertEquals(true, DataSource.Notifications in store.extras.first().sources.orEmpty())
    }

    @Test
    fun aDeclinedSourceCanBeTriedAgain() {
        val sources = FakeSources(sms = false)
        val vm =
            SourcesViewModel(SourceAccess(sources::statuses), InMemoryOnboardingStateStore(), FakeNotificationApps())
        vm.decline(DataSource.Notifications)
        assertNull(vm.state.value.asking)

        vm.retry(DataSource.Notifications)

        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)
        assertEquals(emptySet<DataSource>(), vm.state.value.declined)
    }

    @Test
    fun afterADeclineTheScreenOffersARetryAndNeverSaysAllSet() {
        var retried: DataSource? = null
        compose.setContent {
            ValoTheme {
                PermissionsContent(
                    state = SourcesUiState(declined = setOf(DataSource.Notifications)),
                    onAllow = {},
                    onOpenAppInfo = {},
                    onNotNow = {},
                    onContinue = {},
                    onRetry = { retried = it },
                )
            }
        }
        compose.onNodeWithText("all set", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Allow payment alerts").performScrollTo().performClick()
        assertEquals(DataSource.Notifications, retried)
    }

    @Test
    fun withEverythingAllowedItIsAllSet() {
        compose.setContent {
            ValoTheme {
                PermissionsContent(
                    state = SourcesUiState(),
                    onAllow = {},
                    onOpenAppInfo = {},
                    onNotNow = {},
                    onContinue = {},
                )
            }
        }
        compose.onNodeWithText("You're all set with permissions.").assertExists()
    }
}
