package com.manikant.valo.toolscli

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.fx.FxRateTable
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ledger.CapturedTransaction
import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.FixtureStatement
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File

/**
 * The ledger the tools read for a generator persona on a given day, built the way the app builds
 * it (`:core:data`'s pipeline) and the golden tests check it:
 * - every message received by the end of `today` goes through the app's ingest pipeline with the
 *   India pack's templates, as the app's first pass reads it, so payees are what the templates
 *   print (a bank SMS's UPI ID, a notification's name: #243 QA-03). What no template reads would
 *   wait for the model: it is read as a perfect extractor would, standing in for a right answer.
 *   They and every statement whose period ended before `today` go through the real
 *   [FixtureLedger] reconciler;
 * - merchants, categories, payee names, card and BNPL anchors and the tools' ledger come from
 *   [AssistantLedger], the steps the app's `LedgerBuilder` runs, with the India pack and one user
 *   rule per merchant as in the golden tests;
 * - the goals are the persona's profile goals;
 * - cash, UPI Lite and wallet balances at each month's start and end stand in for the counts and
 *   balance messages a user would give (the app's `fixtureGapAnchors`), up to `today` only;
 * - amounts in another currency (the traveller's spends abroad) convert to rupees at the
 *   fixture's daily reference rates (`fx_rates`), the rates the card billed at.
 *
 * So an assistant eval measures the assistant: what the model would extract is perfect here, and
 * its own evals measure it. Ledgers are cached per persona and day; a run asks about a handful of days.
 */
class Personas(private val root: File = PersonaFixture.fixturesDir(VERSION), private val region: Region = Region()) {

    private val fixtures = mutableMapOf<String, Loaded>()
    private val ledgers = mutableMapOf<Pair<String, LocalDate>, Built>()

    private class Loaded(
        val fixture: PersonaFixture,
        val statements: List<FixtureStatement>,
        val months: List<MonthBalances>,
        val goals: List<Goal>,
        val rates: FxRateTable,
    )

    /** One month of `totals.json`: each truth instrument's balance at the start and end. */
    private class MonthBalances(val first: LocalDate, val balances: Map<String, Pair<Long, Long>>)

    /** The day the persona's inbox ends: the default `today`. */
    fun lastDay(persona: String): LocalDate =
        loaded(persona).fixture.messages.maxOf { it.receivedAt }.toLocalDateTime(ZONE).date

    fun ledger(persona: String, today: LocalDate? = null): ToolLedger = built(persona, today).ledger

    /**
     * The ledger's instruments with the generator's id for each (`null` when it has none), so a
     * question written against the ground truth ("fam-kst-sav") can be scored against the ids the
     * model sees ("i-8744").
     */
    fun instruments(persona: String, today: LocalDate? = null): List<Pair<Instrument, String?>> {
        val built = built(persona, today)
        return built.ledger.snapshot.instruments.map { it to built.truthOf(it.id) }
    }

    private fun built(persona: String, today: LocalDate?): Built {
        val day = today ?: lastDay(persona)
        return ledgers.getOrPut(persona to day) { build(loaded(persona), day) }
    }

    /**
     * The ids of the messages [persona]'s templates read up to [today] (the persona's last day by
     * default); every other transaction message stood in for the model's reading.
     */
    fun readByTemplates(persona: String, today: LocalDate? = null): Set<String> = built(persona, today).byTemplates

    private class Built(
        val ledger: ToolLedger,
        private val ours: OurIds,
        private val truthIds: List<String>,
        val byTemplates: Set<String>,
    ) {
        fun truthOf(ourId: String): String? = truthIds.firstOrNull { ours.of(it) == ourId }
    }

    private fun loaded(persona: String): Loaded = fixtures.getOrPut(persona) {
        require(persona in PersonaFixture.V1_PERSONAS) {
            "unknown persona $persona; one of ${PersonaFixture.V1_PERSONAS.joinToString()}"
        }
        Loaded(
            PersonaFixture.load(persona, root),
            FixtureStatements.load(persona, root),
            monthBalances(File(File(root, persona), "totals.json")),
            goals(File(File(root, persona), "ledger.json")),
            FxRateTable(PersonaFixture.rates(persona, root)),
        )
    }

    private fun build(loaded: Loaded, today: LocalDate): Built {
        val full = loaded.fixture
        val end = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(ZONE)
        val inbox = PersonaFixture(
            full.persona,
            full.instruments,
            full.transactions,
            full.cycles,
            full.messages.filter { it.receivedAt < end },
        )
        val statements = loaded.statements.filter { it.periodEnd < today }
        val templates = templateReadings(inbox)
        val reconciled = FixtureLedger.reconcile(inbox, statements) { templates[it.id] ?: it.captured() }
        val resolved = AssistantLedger.resolve(
            reconciled.ledger,
            INDIA,
            FixtureCorrections.oneRulePerMerchant(full),
            ZONE,
        )
        val ledger = resolved.ledger
        val snapshot = LedgerSnapshot(
            ledger.instruments,
            ledger.transactions,
            ledger.links,
            ledger.cycles,
            PersonaFixture.CURRENCY,
            zone = ZONE,
            rates = loaded.rates,
        )
        val ours = OurIds(full.instruments, ledger.instruments)
        // As imported: a statement without a number (BNPL) names the instrument the user picked.
        val imported = statements.map {
            it.toStatement(it.takeIf { it.last4 == null }?.let { s -> ours.of(s.truthInstrumentId) })
        }
        val owedAnchors = AssistantLedger.owedAnchors(imported, ledger.instruments, rejected = emptySet())
        val gapTypes = full.instruments.filter { it.type in LedgerSnapshot.GAP_TYPES }
        val gapAnchors = loaded.months.flatMap { month ->
            val dayAfter = month.first.plus(1, DateTimeUnit.MONTH)
            gapTypes.flatMap { instrument ->
                val (opening, closing) = month.balances[instrument.id] ?: return@flatMap emptyList()
                val id = ours.of(instrument.id) ?: return@flatMap emptyList()
                listOf(
                    BalanceAnchor(id, month.first, PersonaFixture.inr(opening)),
                    BalanceAnchor(id, dayAfter, PersonaFixture.inr(closing)),
                )
            }
        }.filter { it.date <= today }.distinct()
        val tools = AssistantLedger.toolLedger(
            snapshot = snapshot,
            today = today,
            style = NumberingStyle.Indian,
            payeeNames = resolved.payeeNames,
            balanceAnchors = gapAnchors,
            owedAnchors = owedAnchors,
            goals = loaded.goals,
            merchantAliases = resolved.merchantAliases,
            // The personas' phone has the India pack: April to March.
            financialYearStart = INDIA.financialYearStart,
            merchantSeeds = INDIA.merchantSeeds,
        )
        return Built(tools, ours, full.instruments.map { it.id }, templates.keys)
    }

    /**
     * Message id → what the app's ingest pipeline accepted from it, the inbox read in arrival order
     * on one pipeline with templates only, as the app's first pass reads it (`PipelineSession`).
     */
    private fun templateReadings(inbox: PersonaFixture): Map<String, CapturedTransaction> = runBlocking {
        val pipeline = IngestPipeline(region.ingest, deferModel = true)
        inbox.messages.sortedBy { it.receivedAt }
            .mapNotNull { message -> (pipeline.process(message.raw()) as? IngestResult.Accepted)?.captured }
            .associateBy { it.message.id }
    }

    /**
     * Truth instrument id → the id the ledger gave it, as the app maps them (`InstrumentMap`): by
     * last-4 digits, else the only instrument of its type without digits, else cash's fallback id.
     */
    private class OurIds(private val truth: List<PersonaFixture.TruthInstrument>, private val ours: List<Instrument>) {
        fun of(truthId: String): String? {
            val instrument = truth.firstOrNull { it.id == truthId } ?: return null
            val byNumber = instrument.last4?.let { last4 -> ours.firstOrNull { it.last4 == last4 } }
            val byType = ours.singleOrNull { it.type == instrument.type && it.last4 == null }
            return byNumber?.id ?: byType?.id ?: CoverageEngine.CASH.takeIf { instrument.type == InstrumentType.CASH }
        }
    }

    companion object {
        /** Generator v1: five personas over all of 2026, with statements and monthly totals. */
        const val VERSION = "v1"

        val ZONE: TimeZone = TimeZone.of("Asia/Kolkata")

        private val json = Json { ignoreUnknownKeys = true }

        /** The persona's goals (`profile.goals`), as the user would have set them up. */
        private fun goals(file: File): List<Goal> {
            val profile = json.parseToJsonElement(file.readText()).jsonObject["profile"]?.jsonObject
            return profile?.get("goals")?.jsonArray.orEmpty().map { element ->
                val goal = element.jsonObject
                Goal(
                    id = goal.getValue("id").jsonPrimitive.content,
                    name = goal.getValue("name").jsonPrimitive.content,
                    target = PersonaFixture.inr(goal.getValue("target_paise").jsonPrimitive.long),
                    targetDate = LocalDate.parse(goal.getValue("target_date").jsonPrimitive.content),
                    tracking = GoalTracking.valueOf(goal.getValue("tracking").jsonPrimitive.content),
                )
            }
        }

        private fun monthBalances(file: File): List<MonthBalances> {
            if (!file.isFile) return emptyList()
            val months = json.parseToJsonElement(file.readText()).jsonObject.getValue("months").jsonArray
            return months.map { element ->
                val month = element.jsonObject
                val first = LocalDate.parse(month.getValue("month").jsonPrimitive.content + "-01")
                val balances = month["balances"]?.jsonObject.orEmpty().mapValues { (_, value) ->
                    val o = value.jsonObject
                    o.getValue("opening_paise").jsonPrimitive.long to o.getValue("closing_paise").jsonPrimitive.long
                }
                MonthBalances(first, balances)
            }
        }
    }
}
