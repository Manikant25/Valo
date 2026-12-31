package com.manikant.valo.feature.onboarding.impl.sources

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.data.pipeline.PickedFile
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.core.model.NotificationApps
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.feature.onboarding.impl.steps.ImportStatus
import com.manikant.valo.feature.onboarding.impl.steps.NewAccount
import com.manikant.valo.feature.onboarding.impl.steps.StatementImporter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** A source that captures as money moves (bank texts, app notifications), as C-04 shows it. */
internal data class LiveSource(
    /** Valo may read it now (re-read on every return to the screen). */
    val hasAccess: Boolean,
    /** The day of the newest transaction it captured, or `null` before the first. */
    val lastCaptured: LocalDate?,
)

internal data class DataSourcesUiState(
    /** `null` in the Play build, which has no SMS source. */
    val sms: LiveSource? = null,
    /** What the system dialog asks for to read texts; empty when SMS is already allowed. */
    val smsPermissions: List<String> = emptyList(),
    /** The system dialog was turned down here: Android may not show it again, so App info opens instead. */
    val smsDenied: Boolean = false,
    val notifications: LiveSource? = null,
    /** Whose notifications Valo reads (O-07's list). */
    val notificationApps: List<NotificationApp> = emptyList(),
    /** The last day covered by the newest imported statement, or `null` before the first. */
    val lastStatement: LocalDate? = null,
    /** The day of the newest transaction added by hand or by voice. */
    val lastQuickAdd: LocalDate? = null,
    val importStatus: ImportStatus = ImportStatus.Idle,
) {
    /** The direct-APK build (the one with SMS): notification access is a restricted setting there. */
    val directApkBuild: Boolean get() = sms != null

    val appsRead: Int get() = notificationApps.count { it.read }
}

/**
 * C-04 Data sources (APP_SPEC §8.5, opened from Settings): every capture source of this build with
 * its live access, when it last captured something and what fixes it. Access is re-read whenever
 * the screen comes back ([refresh]), since it can change in system settings. Notification apps are
 * O-07's list and switches; statements import through the same path as O-08.
 */
internal class DataSourcesViewModel(
    private val pipeline: PipelineRepository,
    private val notificationApps: NotificationApps,
    /** Reads every transaction for the "last captured" days: never on the main thread (QA-15, #249). */
    workDispatcher: CoroutineDispatcher,
    /** Today in this phone's time zone: nothing dated after it counts as "last captured" (#243 QA-64). */
    private val today: () -> LocalDate = { Clock.System.todayIn(TimeZone.currentSystemDefault()) },
) : ViewModel() {

    private val refreshes = MutableStateFlow(0)
    private val smsDenied = MutableStateFlow(false)
    private val importer = StatementImporter(pipeline, viewModelScope)

    val state: StateFlow<DataSourcesUiState> = combine(
        pipeline.state,
        refreshes,
        smsDenied,
        notificationApps.apps,
        importer.status,
    ) { pipelineState, _, denied, apps, import ->
        val sources = pipeline.captureSources()
        val sms = sources.firstOrNull { it.sourceType == SourceType.SMS }
        DataSourcesUiState(
            sms = sms?.let { pipelineState.liveSource(it) },
            smsPermissions = sms?.takeUnless { it.hasAccess }?.requiredPermissions.orEmpty(),
            smsDenied = denied && sms?.hasAccess == false,
            notifications = sources.firstOrNull { it.sourceType == SourceType.NOTIFICATION }?.let {
                pipelineState.liveSource(it)
            },
            notificationApps = apps,
            // The imported statements, or (when their list isn't at hand, as after a restart) the
            // newest transaction a statement added (#243 QA-64).
            lastStatement = pipelineState.statements.maxOfOrNull { it.periodEnd }
                ?: pipelineState.lastCaptured(SourceType.STATEMENT),
            lastQuickAdd = pipelineState.lastCaptured(SourceType.QUICK_ADD),
            importStatus = import,
        )
    }.flowOn(
        workDispatcher,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), DataSourcesUiState())

    /** Re-reads access, after a dialog or on coming back from system settings. */
    fun refresh() = refreshes.update { it + 1 }

    /** The SMS permission dialog answered. */
    fun onSmsResult(granted: Boolean) {
        smsDenied.value = !granted
        refresh()
    }

    /** Whether Valo reads [packageName]'s notifications. */
    fun setAppRead(packageName: String, read: Boolean) {
        viewModelScope.launch { notificationApps.setRead(packageName, read) }
    }

    fun importStatement(file: PickedFile, type: InstrumentType, password: CharArray? = null) =
        importer.import(file, type, password)

    /** The account the user picked for the statement that asked which account it is. */
    fun useStatementAccount(question: ImportStatus.ChooseAccount, account: Instrument) =
        importer.useAccount(question, account)

    /** The account the user added for the statement that asked which account it is. */
    fun addStatementAccount(question: ImportStatus.ChooseAccount, account: NewAccount) =
        importer.addAccount(question, account)

    fun dismissImportStatus() = importer.dismiss()

    private fun PipelineState.liveSource(status: CaptureSourceStatus) =
        LiveSource(hasAccess = status.hasAccess, lastCaptured = lastCaptured(status.sourceType))

    /**
     * The day of the newest transaction [type] captured, in this phone's time zone (read each
     * time). Days after today (a persona's made-up future, a wrong date in a message) are left out.
     */
    private fun PipelineState.lastCaptured(type: SourceType): LocalDate? {
        val captured = ledger.sources.filter { it.sourceType == type }.mapTo(HashSet()) { it.transactionId }
        if (captured.isEmpty()) return null
        val zone = TimeZone.currentSystemDefault()
        val now = today()
        return ledger.transactions
            .filter { it.id in captured }
            .map { it.occurredAt.toLocalDateTime(zone).date }
            .filter { it <= now }
            .maxOrNull()
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
