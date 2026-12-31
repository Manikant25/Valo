package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.fixture.PersonaFixture
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/** A persona's ledger as the assistant's tools read it, and the generator's instrument ids in it. */
class PersonaToolLedger(
    val ledger: ToolLedger,
    /** Generator instrument id ("sal-zen-sav") → the ledger's id for it, to score expected arguments. */
    val instrumentIds: Map<String, String>,
)

/**
 * A generator persona's ledger on a given day, built in memory the way "Load persona" builds it
 * (the ingest pipeline's templates, the reconciler, the merchant resolver, one rule per merchant)
 * and handed to the tools as the chat hands them the pipeline's ledger. For the on-device spot
 * check (debug builds): the stored ledger, the review queue and the user's data are never touched.
 *
 * As in the desktop evals (`tools-cli`): the inbox ends with [today] (the persona's last day by
 * default), statements count once their period has ended, the persona's goals are set up, and
 * cash, UPI Lite and wallet balances stand in for the counts a user would give. Ledgers are
 * cached per persona and day.
 */
class PersonaToolLedgers(files: FixtureFiles, regions: FixtureRegions) {

    private val active = regions.regions
    private val reader = PersonaFixtureReader(files, active)
    private val lock = Mutex()
    private val fixtures = HashMap<String, PersonaFixture>()
    private val built = HashMap<Pair<String, LocalDate>, PersonaToolLedger>()

    /** What the personas' amounts are in when their messages print no currency. */
    val currency: Currency get() = PersonaFixtureReader.CURRENCY

    /** The zone the personas' days end in, whatever the device's. */
    val zone: TimeZone get() = ZONE

    /** The personas this build packages; empty in release builds. */
    fun personas(): List<String> = reader.available()

    /** [persona]'s ledger as of the end of [today], or of its last message's day when null. */
    suspend fun ledger(persona: String, today: LocalDate? = null): PersonaToolLedger = lock.withLock {
        val fixture = fixtures.getOrPut(persona) { reader.read(persona) }
        val day = today ?: fixture.messages.maxOf { it.receivedAt }.toLocalDateTime(ZONE).date
        built.getOrPut(persona to day) { build(fixture, day) }
    }

    private suspend fun build(fixture: PersonaFixture, today: LocalDate): PersonaToolLedger {
        val end = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(ZONE)
        val session = PipelineSession(
            SessionKind.FIXTURE,
            emptyList(),
            fixture.merchantRules,
            active,
            PersonaFixtureReader.CURRENCY,
            TimeZoneSource.fixed(ZONE),
            fixture.truth,
        )
        fixture.messages.filter { it.receivedAt < end }.sortedBy { it.receivedAt }
            .forEach { session.process(it, MessageOrigin.FIXTURE) }
        fixture.statements.filter { it.statement.periodEnd < today }
            .forEach { session.addStatement(PendingStatement(it.name, it.statement, it.target)) }
        val built = LedgerBuilder.build(session.inputs(), PersonaFixtureReader.CURRENCY)
        val snapshot = built.view.snapshot
        val ids = InstrumentMap(fixture.truth.instruments, snapshot)
        val ledger = AssistantLedger.toolLedger(
            snapshot = snapshot,
            today = today,
            // The personas are Indian, and so is how their answers write amounts.
            style = NumberingStyle.Indian,
            payeeNames = built.view.payeeNames(),
            balanceAnchors = fixtureGapAnchors(fixture.truth, snapshot).filter { it.date <= today },
            owedAnchors = built.owedAnchors,
            goals = fixture.goals,
            merchantAliases = built.view.merchantAliases,
            merchantSeeds = active.merchantSeeds,
        )
        val instrumentIds = fixture.truth.instruments.mapNotNull { truth -> ids.ours(truth.id)?.let { truth.id to it } }
        return PersonaToolLedger(ledger, instrumentIds.toMap())
    }

    private companion object {
        val ZONE = PersonaFixtureReader.ZONE
    }
}
