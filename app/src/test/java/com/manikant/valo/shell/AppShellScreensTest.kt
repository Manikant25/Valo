package com.manikant.valo.shell

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.HomeState
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.data.quickadd.VoiceEvent
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.quickadd.VoiceSession
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.data.speech.ReadAloudSetting
import com.manikant.valo.core.data.speech.SpeechEvent
import com.manikant.valo.core.data.speech.SpeechOutput
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.feedback.feedbackModule
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.ReceiptPhoto
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.feature.accounts.impl.ACCOUNTS_TEST_TAG
import com.manikant.valo.feature.accounts.impl.accountsModule
import com.manikant.valo.feature.activity.impl.ACTIVITY_TEST_TAG
import com.manikant.valo.feature.activity.impl.activityModule
import com.manikant.valo.feature.alerts.impl.ALERTS_TEST_TAG
import com.manikant.valo.feature.alerts.impl.alertsModule
import com.manikant.valo.feature.assistant.impl.ASSISTANT_TEST_TAG
import com.manikant.valo.feature.assistant.impl.assistantModule
import com.manikant.valo.feature.home.impl.homeModule
import com.manikant.valo.feature.lock.impl.lockModule
import com.manikant.valo.feature.plan.impl.PLAN_TEST_TAG
import com.manikant.valo.feature.plan.impl.planModule
import com.manikant.valo.feature.settings.impl.SETTINGS_TEST_TAG
import com.manikant.valo.feature.settings.impl.appearance.AppearanceViewModel
import com.manikant.valo.feature.settings.impl.rates.DailyRatesViewModel
import com.manikant.valo.navigation.ValoNavHost
import com.manikant.valo.navigation.rememberValoAppState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.annotation.Config

/**
 * The real NavHost inside the shell: every tab and every top-bar action opens its feature's
 * screen. Koin gets the modules of the features with ViewModels (Home, Activity, Assistant,
 * Alerts, Accounts, Plan, and Lock for Settings' Security section), in-memory preferences, an empty money
 * map, an empty pipeline, a resting assistant and no on-device speech.
 *
 * Runs on a plain Application: `ValoApplication` would start the app's own Koin graph.
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class AppShellScreensTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun startGraph() {
        startKoin {
            androidContext(ApplicationProvider.getApplicationContext())
            modules(
                module {
                    single<AppPreferencesRepository> { InMemoryAppPreferences() }
                    single<HomeRepository> {
                        object : HomeRepository {
                            override val home = MutableStateFlow<HomeState>(HomeState.Empty)
                        }
                    }
                    single<SafeToSpendSource> {
                        object : SafeToSpendSource {
                            override val safeToSpend = flowOf(SafeToSpend.NotAvailableYet)
                        }
                    }
                },
                module { single<PipelineRepository> { EmptyPipelineRepository() } },
                module { single<PlanRepository> { LoadingPlanRepository() } },
                module {
                    single<AssistantRuntime> {
                        object : AssistantRuntime {
                            private val resting = AssistantStatus.Resting(RestReason.NO_MODEL)
                            override val status = flowOf<AssistantStatus>(resting)
                            override val currentStatus: AssistantStatus = resting

                            override fun ask(request: AssistantRequest, numbering: NumberingStyle) =
                                flowOf<AssistantEvent>(
                                    AssistantEvent.Failed(FailureReason.MODEL_UNAVAILABLE, emptyList()),
                                )

                            override suspend fun onBackground() = Unit
                        }
                    }
                    single { ChatHistory.inMemory() }
                    // Activity's receipt photo on a payment: none kept.
                    single<ReceiptPhotos> {
                        object : ReceiptPhotos {
                            override val photos = flowOf(emptyList<ReceiptPhoto>())

                            override suspend fun image(id: String): ByteArray? = null

                            override suspend fun delete(id: String) = Unit
                        }
                    }
                    // The chat's mic (#304): a phone without on-device speech.
                    single<VoiceInput> {
                        object : VoiceInput {
                            override fun isAvailable() = false

                            override fun start(languageTag: String, onEvent: (VoiceEvent) -> Unit) = VoiceSession.NONE
                        }
                    }
                    // Reading answers aloud: a voice that says nothing, and the switch off.
                    single<SpeechOutput> {
                        object : SpeechOutput {
                            override fun speak(text: String, languageTag: String, onEvent: (SpeechEvent) -> Unit) = Unit

                            override fun stop() = Unit

                            override fun release() = Unit
                        }
                    }
                    single<ReadAloudSetting> {
                        object : ReadAloudSetting {
                            override val enabled = flowOf(false)

                            override suspend fun setEnabled(enabled: Boolean) = Unit
                        }
                    }
                },
                // Settings' daily exchange rates card: the switch, with no rates downloaded.
                module { viewModel { DailyRatesViewModel(preferences = get(), latestDay = flowOf(null)) } },
                // Settings' Appearance card: the theme preference.
                module { viewModel { AppearanceViewModel(preferences = get()) } },
                feedbackModule(appVersion = "test"),
                homeModule,
                activityModule,
                assistantModule,
                alertsModule,
                accountsModule,
                lockModule,
                planModule,
            )
        }
    }

    @After
    fun stopGraph() = stopKoin()

    @Test
    fun everySectionAndTopBarActionOpensItsScreen() {
        compose.setContent {
            val appState = rememberValoAppState()
            ValoTheme {
                ValoShell(
                    appState = appState,
                    navigation = ShellNavigation.BottomBar,
                    privacyMode = false,
                    onPrivacyModeChange = {},
                    unreadAlerts = 0,
                ) { modifier -> ValoNavHost(appState, startAtOnboarding = false, modifier = modifier) }
            }
        }

        compose.onNodeWithTag("home").assertExists()
        listOf(
            "Activity" to ACTIVITY_TEST_TAG,
            "Valo" to ASSISTANT_TEST_TAG,
            "Plan" to PLAN_TEST_TAG,
            "Accounts" to ACCOUNTS_TEST_TAG,
        ).forEach { (label, tag) ->
            compose.onNode(hasText(label) and isSelectable()).performClick()
            compose.onNodeWithTag(tag).assertExists()
        }

        compose.onNodeWithContentDescription("Alerts").performClick()
        compose.onNodeWithTag(ALERTS_TEST_TAG).assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithTag(ACCOUNTS_TEST_TAG).assertExists()

        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag(SETTINGS_TEST_TAG).assertExists()
    }
}

/** Plan still reading the ledger: enough for the shell to show the section. */
private class LoadingPlanRepository : PlanRepository {
    override val plan = MutableStateFlow<PlanState>(PlanState.Loading)

    override suspend fun saveGoal(goal: Goal) = Unit

    override suspend fun deleteGoal(id: String) = Unit

    override suspend fun addContribution(goalId: String, amount: Money) = Unit

    override suspend fun saveBudget(budget: Budget) = Unit

    override suspend fun deleteBudget(categoryId: String) = Unit

    override suspend fun addWish(name: String, price: Money, goalId: String?, status: WishStatus) = Unit

    override suspend fun decideWish(id: String, status: WishStatus) = Unit

    override suspend fun deleteWish(id: String) = Unit

    override fun today(): LocalDate = LocalDate(2026, 12, 11)
}
