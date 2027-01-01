package com.manikant.valo.core.data.fixture

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.StatementTarget
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.domain.ledger.merchant.MerchantAliases
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

/** A persona as the app would see it, plus the truth the debug screens compare against. */
internal class PersonaFixture(
    val truth: FixtureTruth,
    /** The inbox, in file order (arrival order). */
    val messages: List<RawMessage>,
    /** Each monthly statement as the CSV importer reads it, with the instrument it is for. */
    val statements: List<FixtureStatement>,
    /** One category rule per merchant, as if the user had corrected each merchant once. */
    val merchantRules: List<Rule>,
    /** The goals the persona set up (`ledger.json`'s `profile.goals`). */
    val goals: List<Goal> = emptyList(),
    /**
     * The daily reference rates its foreign spends were billed at (`ledger.json`'s `fx_rates`; the
     * traveller's): they stand in for the rates a user would download. Empty for the others.
     */
    val rates: List<FxRate> = emptyList(),
)

/**
 * Where a persona load stops: the device's [now] for messages and transactions, and its [today]
 * for statements (one counts once its period has ended before today) and card cycles.
 */
internal data class PersonaCut(val now: Instant, val today: LocalDate)

internal class FixtureStatement(val name: String, val statement: Statement, val target: StatementTarget)

/**
 * Reads a generator v1 persona (`<persona>/messages.jsonl`, `ledger.json`, `statements.json` with
 * its CSVs, `totals.json`). The statements go through the real CSV importer, as if the user had
 * picked each file; only the instrument choice comes from the index, as the user would make it.
 */
internal class PersonaFixtureReader(private val files: FixtureFiles, regions: ActiveRegions) {

    /** The personas' region packs clean the merchant names their corrections name. */
    private val aliases = MerchantAliases(regions)

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The personas this build packages, in the generator's order (`manifest.json`), so a persona
     * the generator adds can be loaded without a change here; [PERSONAS] when there is no manifest.
     */
    fun available(): List<String> {
        val listed = files.read(MANIFEST)?.let { json.parseToJsonElement(it).jsonObject["personas"]?.jsonObject?.keys }
        return (listed?.toList() ?: PERSONAS).filter { files.exists("$it/messages.jsonl") }
    }

    /**
     * [persona] as the app would have it at [cut]: only the messages received by then and the
     * statements whose period ended before its day, with the truth cut to match (QA-42). `null`
     * reads the whole persona.
     */
    fun read(persona: String, cut: PersonaCut? = null): PersonaFixture {
        val allRows = text("$persona/messages.jsonl").lineSequence().filter { it.isNotBlank() }
            .map { json.parseToJsonElement(it).jsonObject }.toList()
        val ledger = json.parseToJsonElement(text("$persona/ledger.json")).jsonObject
        val allStatements = files.read("$persona/statements.json")
            ?.let { json.parseToJsonElement(it).jsonObject.array("statements") }.orEmpty()
        val totals = files.read("$persona/totals.json")?.let { json.parseToJsonElement(it).jsonObject }
        val messageRows = allRows.filter { cut == null || Instant.parse(it.string("received_at")!!) <= cut.now }
        val statementIndex = allStatements.filter { cut == null || it.date("period_end") < cut.today }
        val transactions = ledger.array("transactions")
            .filter { cut == null || Instant.parse(it.string("at")!!) <= cut.now }
        val ids = transactions.map { it.string("id")!! }.toSet()
        val byMessages = messageRows.flatMap { it.ids("ledger_ids") }.toSet() intersect ids
        val byStatements = statementIndex.flatMap { it.ids("ledger_ids") }.toSet() intersect ids
        val truth = FixtureTruth(
            persona = persona,
            messageCount = messageRows.size,
            messagesByClass = messageRows.groupingBy { it.string("class").orEmpty() }.eachCount(),
            transactionCount = transactions.size,
            instruments = ledger.array("instruments").map(::instrument),
            cycleCount = ledger.array("cycles").count { cut == null || it.date("statement_date") <= cut.today },
            statementCount = statementIndex.size,
            months = totals?.array("months")?.map(::month).orEmpty()
                .filter { cut == null || it.month.firstDay <= cut.today }
                .map { month ->
                    if (cut ==
                        null
                    ) {
                        month
                    } else {
                        month.copy(complete = complete(month.month, allStatements, cut))
                    }
                },
            today = cut?.today,
            reportedByMessages = byMessages.size,
            onStatementsOnly = (byStatements - byMessages).size,
        )
        return PersonaFixture(
            truth = truth,
            messages = messageRows.map(::message),
            statements = statementIndex.mapNotNull { statement(persona, it) },
            merchantRules = merchantRules(ledger.array("transactions")),
            goals = ledger["profile"]?.jsonObject?.get("goals")?.jsonArray.orEmpty().map { goal(it.jsonObject) },
            rates = rates(ledger),
        )
    }

    /**
     * Whether [month]'s totals can be checked at [cut]: it is over, and so is every statement
     * period that covers part of it (what only a statement shows is in the ledger once it is out).
     */
    private fun complete(month: YearMonth, statements: List<JsonObject>, cut: PersonaCut): Boolean =
        month.lastDay < cut.today && statements.none { statement ->
            statement.date("period_start") <= month.lastDay && statement.date("period_end") >= month.firstDay &&
                statement.date("period_end") >= cut.today
        }

    /** `fx_rates`: currency → day → rate into the persona's currency, as a decimal string. */
    private fun rates(ledger: JsonObject): List<FxRate> =
        ledger["fx_rates"]?.jsonObject.orEmpty().flatMap { (code, days) ->
            days.jsonObject.map { (day, rate) ->
                FxRate.parse(Currency.of(code), CURRENCY, LocalDate.parse(day), rate.jsonPrimitive.content)
            }
        }

    private fun goal(o: JsonObject) = Goal(
        id = o.string("id")!!,
        name = o.string("name")!!,
        target = o.money("target_paise"),
        targetDate = LocalDate.parse(o.string("target_date")!!),
        tracking = GoalTracking.valueOf(o.string("tracking")!!),
    )

    private fun text(path: String): String = requireNotNull(files.read(path)) { "fixture file $path is missing" }

    private fun message(o: JsonObject) = RawMessage(
        id = o.string("id")!!,
        sourceType = if (o.string("channel") == "sms") SourceType.SMS else SourceType.NOTIFICATION,
        sender = o.string("sender")!!,
        body = o.string("text")!!,
        receivedAt = Instant.parse(o.string("received_at")!!),
    )

    private fun instrument(o: JsonObject) = TruthInstrument(
        id = o.string("id")!!,
        type = InstrumentType.valueOf(o.string("type")!!),
        last4 = o.string("last4"),
        issuer = o.string("issuer_name"),
    )

    /** `null` when the CSV importer rejects the file; the import screen would show why. */
    private fun statement(persona: String, o: JsonObject): FixtureStatement? {
        val type = InstrumentType.valueOf(o.string("type")!!)
        val last4 = o.string("last4")
        val options =
            StatementImportOptions(
                instrumentLast4 = last4,
                currency = CURRENCY,
                balanceSemantics = BalanceSemantics.of(type),
            )
        val result = CsvStatementParser.parse(text("$persona/${o.string("file")}"), options = options)
        val statement = (result as? StatementImportResult.Imported)?.statement ?: return null
        // A BNPL account has no number: the user picks it when importing its statement.
        val target = if (last4 == null) {
            StatementTarget.New(type, o.string("issuer_name")!!)
        } else {
            StatementTarget.ByNumber(type, last4)
        }
        return FixtureStatement(o.string("id")!!, statement, target)
    }

    private fun month(o: JsonObject): TruthMonth {
        val spent = o.obj("spent")
        val cash = o.obj("cash_flow")
        val owed = o.obj("owed")
        return TruthMonth(
            month = YearMonth.parse(o.string("month")!!),
            spent = spent.money("total_paise"),
            spentByCategory = spent.amounts("by_category"),
            cashIn = cash.money("in_paise"),
            cashOut = cash.money("out_paise"),
            cashNet = cash.money("net_paise"),
            owed = owed.money("end_paise"),
            owedByInstrument = owed.amounts("by_instrument"),
            unexplained = o.obj("unexplained").money("total_paise"),
            balances = o.obj("balances").mapValues { (_, v) ->
                v.jsonObject.money("opening_paise") to v.jsonObject.money("closing_paise")
            },
        )
    }

    /**
     * One rule per merchant and payee, written from its display name and the category of its
     * purchases (or its EMIs): what the user would teach Valo by correcting each merchant once.
     */
    private fun merchantRules(transactions: List<JsonObject>): List<Rule> = transactions
        .filter { it.string("merchant_key") != null && it.string("category") != null }
        .filter { it.string("kind")?.let(TxnKind::valueOf) in MERCHANT_KINDS }
        .groupBy { it.string("merchant_key")!! }
        .mapNotNull { (key, rows) ->
            val typical = rows.firstOrNull { it.string("kind") == TxnKind.PURCHASE.name } ?: rows.first()
            try {
                MerchantResolver.ruleFromCorrection(
                    key,
                    typical.string("merchant")!!,
                    typical.string("category"),
                    aliases = aliases,
                )
            } catch (_: IllegalArgumentException) {
                null
            }
        }

    companion object {
        /** Generator v1's personas, for a build whose fixtures have no manifest. */
        val PERSONAS = listOf("salaried", "freelancer", "student", "family", "traveller", "investor")

        private const val MANIFEST = "manifest.json"

        /** The generator's personas are Indian: their amounts, and their ledger's home currency, are rupees. */
        val CURRENCY: Currency = Currency.INR

        /** They live in India too: their days end at midnight there, whatever the device's zone. */
        val ZONE: TimeZone = TimeZone.of("Asia/Kolkata")

        private val MERCHANT_KINDS =
            setOf(TxnKind.PURCHASE, TxnKind.EMI, TxnKind.REFUND, TxnKind.FAILED, TxnKind.REVERSAL)
    }
}
