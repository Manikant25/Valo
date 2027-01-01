package com.manikant.valo.domain.engines.golden

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.AnomalyEngine
import com.manikant.valo.domain.engines.AnomalyType
import com.manikant.valo.domain.engines.Cadence
import com.manikant.valo.domain.engines.CostType
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.DueKind
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.HeldBalance
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.MoneyWaitingEngine
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.RecurringKind
import com.manikant.valo.domain.engines.SafeToSpend
import com.manikant.valo.domain.engines.SafeToSpendEngine
import com.manikant.valo.domain.engines.TemplateAnswers
import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * The money engines on generator v1's four personas and the investor, checked against what the generator's
 * `ledger.json` says. As in the totals test, every message (read as a perfect extractor would) and
 * every monthly statement goes through the real ledger first, so the engines only see what the
 * app would. For safe-to-spend, the inbox is cut at each as-of day, so nothing from the future
 * (a bill payment, a reversal) leaks in.
 *
 * - **Recurring:** every mandate (merchant, day, price and price changes, next date) and card EMI
 *   plan (still running or ended) is found, plus the generator's fixed schedules that repeat
 *   ([FIXED]), and nothing else.
 * - **Dues:** every card bill matches its cycle (due date, total and minimum due, paid, left to
 *   pay); next month's mandate debits are expected on their day at their price.
 * - **Pending refunds:** the failed debits still unreversed at the end; each failed debit is
 *   pending from its day until its reversal's.
 * - **Avoidable costs:** exactly the fees and interest charged, by type.
 * - **Anomalies:** no false duplicates.
 * - **Safe-to-spend** on the 11th of every month: each held balance equals the generator's, and
 *   the card bills subtracted equal the cycles due before payday less what was paid by then.
 */
@RunWith(Parameterized::class)
class GoldenMoneyEnginesTest(private val persona: String) {

    private val root = PersonaFixture.fixturesDir("v1")
    private val fixture = PersonaFixture.load(persona, root)
    private val statements = FixtureStatements.load(persona, root)
    private val money = FixtureMoney.load(persona, root)
    private val truth = fixture.transactions.associateBy { it.id }
    private val zone = TimeZone.of("Asia/Kolkata")
    private val year = DateRange(LocalDate(2026, 1, 1), LocalDate(2026, 12, 31))
    private val full by lazy { seen(null) }
    private val answers = TemplateAnswers(NumberingStyle.Indian)
    private val drift = mutableListOf<String>()

    private class Seen(val reconciled: FixtureLedger, val snapshot: LedgerSnapshot) {
        /** Truth id → our transaction id. */
        val ours: Map<String, String> = reconciled.truthOf.flatMap { (our, truths) -> truths.map { it to our } }.toMap()

        fun truthIds(ourIds: Iterable<String>): Set<String> = ourIds.flatMap {
            reconciled.truthOf[it].orEmpty()
        }.toSet()

        fun ourInstrument(truthId: String): String? = reconciled.instrumentFor(truthId)?.id
    }

    /** The ledger the app would have at the end of [through] (all of it when `null`). */
    private fun seen(through: LocalDate?): Seen {
        val inbox = if (through == null) {
            fixture
        } else {
            val end = through.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
            PersonaFixture(
                persona,
                fixture.instruments,
                fixture.transactions,
                fixture.cycles,
                fixture.messages.filter {
                    it.receivedAt <
                        end
                },
            )
        }
        val imported = if (through == null) statements else statements.filter { it.periodEnd < through }
        val reconciled = FixtureLedger.reconcile(inbox, imported)
        val ledger = MerchantResolver(
            rules = FixtureCorrections.oneRulePerMerchant(fixture),
        ).categorize(reconciled.ledger)
        return Seen(
            reconciled,
            LedgerSnapshot(
                ledger.instruments,
                ledger.transactions,
                ledger.links,
                ledger.cycles,
                PersonaFixture.CURRENCY,
            ),
        )
    }

    /**
     * The mandates that pay for something. A SIP's mandate puts money into a fund (#294): it is
     * neither spending nor a bill, so the recurring and dues engines leave it out.
     */
    private val bills = money.mandates.filter { it.kind != TxnKind.INVESTMENT }

    private fun typeOf(truthInstrument: String) = fixture.instruments.first { it.id == truthInstrument }.type

    @Test
    fun `recurring payments are the mandates, EMI plans and fixed bills, and nothing else`() {
        val view = RecurringEngine(full.snapshot).recurring(year.endInclusive)
        val keys = view.series.map { series ->
            val payees = full.truthIds(series.transactionIds).map { truth.getValue(it).merchantKey }.toSet()
            assertEquals("${series.payeeId} mixes payees", 1, payees.size)
            payees.single()
        }
        val emiPlans = fixture.transactions.filter {
            it.kind == TxnKind.EMI &&
                money.extras.getValue(it.id).mandateId == null
        }
            .groupBy { it.merchantKey to it.instrumentId }
        val expected = bills.map { it.merchantKey } + emiPlans.keys.map { it.first } + FIXED.getValue(persona)
        assertEquals(expected.sortedBy { it }, keys.sortedBy { it })

        bills.forEach { mandate ->
            val debits = fixture.transactions.filter {
                money.extras.getValue(it.id).mandateId == mandate.id
            }.map { it.id }
            val series = view.series.single {
                full.truthIds(it.transactionIds) ==
                    debits.filter(full.ours::containsKey).toSet()
            }
            assertEquals(mandate.id, Cadence.Months(1, mandate.dayOfMonth), series.cadence)
            assertEquals(mandate.id, mandate.amounts.last().second, series.expectedAmount)
            val changes = mandate.amounts.zipWithNext().filter { (_, after) -> after.first in year }
                .map { (before, after) -> before.second to after.second }
            assertEquals(mandate.id, changes, series.priceChanges.map { it.from to it.to })
            assertEquals(mandate.id, LocalDate(2027, 1, mandate.dayOfMonth), series.nextExpected)
        }
        emiPlans.values.forEach { emis ->
            val series = view.series.single { full.truthIds(it.transactionIds) == emis.map { e -> e.id }.toSet() }
            assertEquals(RecurringKind.EMI, series.kind)
            val (paid, of) = money.extras.getValue(emis.last().id).emiInstallment!!.split('/').map(String::toInt)
            assertEquals(series.payeeId, paid < of, series.active)
        }
        println(
            "[$persona] recurring: ${view.series.size} series (${view.active.size} active), " +
                "${money.mandates.size} mandates, ${emiPlans.size} EMI plans, ${FIXED.getValue(
                    persona,
                ).size} fixed bills; " +
                "price increases ${view.priceIncreases.map { it.payeeName }}. ${answers.recurring(view)}",
        )
    }

    @Test
    fun `card dues match the cycles, and mandates are expected next month`() {
        val view = DuesEngine(full.snapshot).upcoming(DateRange(year.start, LocalDate(2027, 1, 31)), year.endInclusive)
        val cardCycles = fixture.cycles.filter { typeOf(it.instrumentId) == InstrumentType.CREDIT_CARD }
        val cardDues = view.dues.filter { it.kind == DueKind.CARD_BILL }
        assertEquals(cardCycles.size, cardDues.size)
        cardCycles.forEach { cycle ->
            val due = cardDues.single {
                it.instrumentId == full.ourInstrument(cycle.instrumentId) &&
                    it.date == cycle.dueDate
            }
            assertEquals(cycle.id, cycle.totalDue, due.totalDue)
            assertEquals(cycle.id, cycle.minDue, due.minDue)
            assertEquals(cycle.id, cycle.paid, due.paid)
            assertEquals(cycle.id, cycle.totalDue - cycle.paid, due.amount)
        }
        val bnplCycles = fixture.cycles.count { typeOf(it.instrumentId) == InstrumentType.BNPL }
        assertEquals(0, view.dues.count { it.kind == DueKind.BNPL_BILL })
        bills.forEach { mandate ->
            val due = view.dues.single {
                it.date == LocalDate(2027, 1, mandate.dayOfMonth) &&
                    it.instrumentId == full.ourInstrument(mandate.instrumentId) &&
                    it.amount == mandate.amounts.last().second
            }
            assertTrue(mandate.id, due.kind != DueKind.CARD_BILL)
        }
        val unpaid = cardDues.filter { !it.amount.isZero }
        println(
            "[$persona] dues: ${cardCycles.size} card cycles matched (${unpaid.size} unpaid at the end: " +
                "${unpaid.map { "${it.amount.minor} on ${it.date}" }}), $bnplCycles BNPL cycles not in the ledger " +
                "(their reminders aren't read as cycles yet), ${money.mandates.size} mandates expected in Jan 2027.",
        )
    }

    @Test
    fun `pending refunds are the failed debits still unreversed`() {
        val engine = MoneyWaitingEngine(full.snapshot)
        val atEnd = engine.pendingRefunds(year.endInclusive)
        val reversals = money.pendingAtEnd.filter { it.type == "REVERSAL" }
        assertEquals(reversals.map { it.forTxnId }.toSet(), full.truthIds(atEnd.items.map { it.transactionId }))
        assertEquals(reversals.map { it.amount }.sum(atEnd.total.currency), atEnd.total)

        val failed = fixture.transactions.filter { it.kind == TxnKind.FAILED && it.id in full.ours }
        failed.forEach { debit ->
            val ours = full.ours.getValue(debit.id)
            assertTrue(
                debit.id,
                engine.pendingRefunds(full.snapshot.dateOf(full.snapshot.transaction(ours)!!)).items.any {
                    it.transactionId ==
                        ours
                },
            )
            val reversal = money.extras.entries.firstOrNull { it.value.reverses == debit.id } ?: return@forEach
            val reversedOn = full.snapshot.dateOf(full.snapshot.transaction(full.ours.getValue(reversal.key))!!)
            assertTrue(debit.id, engine.pendingRefunds(reversedOn).items.none { it.transactionId == ours })
        }
        val returns = money.pendingAtEnd.count { it.type == "REFUND" }
        println(
            "[$persona] pending refunds: ${atEnd.items.size} found of ${reversals.size} unreversed failed debits " +
                "(${failed.size} failed debits tracked over the year); $returns merchant returns pending at the end " +
                "leave no message, so can't be found. ${answers.pendingRefunds(atEnd)}",
        )
    }

    @Test
    fun `avoidable costs are exactly the fees and interest charged`() {
        val costs = MoneyWaitingEngine(full.snapshot).avoidableCosts(year)
        val charged = fixture.transactions.filter {
            it.direction == Direction.DEBIT && it.kind in setOf(TxnKind.FEE, TxnKind.INTEREST) && it.id in full.ours
        }
        assertEquals(charged.map { it.id }.toSet(), full.truthIds(costs.items.map { it.transactionId }))
        val currency = costs.total.currency
        fun total(of: List<PersonaFixture.TruthTransaction>): Money = of.map { it.amount }.sum(currency)
        assertEquals(total(charged), costs.total)
        val zero = Money.zero(currency)
        assertEquals(total(charged.filter { it.kind == TxnKind.INTEREST }), costs.byType[CostType.INTEREST] ?: zero)
        assertEquals(
            total(charged.filter { it.kind == TxnKind.FEE && typeOf(it.instrumentId) != InstrumentType.BANK_ACCOUNT }),
            costs.byType[CostType.CARD_FEE] ?: zero,
        )
        assertEquals(
            total(charged.filter { it.kind == TxnKind.FEE && typeOf(it.instrumentId) == InstrumentType.BANK_ACCOUNT }),
            costs.byType[CostType.BANK_FEE] ?: zero,
        )
        println("[$persona] avoidable costs: ${costs.items.size} charges. ${answers.avoidableCosts(costs)}")
    }

    @Test
    fun `no duplicate is flagged where the generator made none`() {
        val view = AnomalyEngine(full.snapshot).anomalies(year)
        assertEquals(
            emptyList<String>(),
            view.items.filter {
                it.type == AnomalyType.POSSIBLE_DUPLICATE
            }.map { it.transactionId },
        )
        val byType = view.items.groupingBy { it.type }.eachCount()
        println("[$persona] anomalies over the year: $byType. ${answers.anomalies(view)}")
    }

    @Test
    fun `safe to spend on the 11th of each month holds the true balances and bills`() {
        drift.clear()
        (1..12).forEach { month ->
            val day = LocalDate(2026, month, 11)
            val seen = seen(day)
            val result = SafeToSpendEngine(seen.snapshot).today(day, PaydayDetector(seen.snapshot).detect())
            if (persona ==
                "freelancer"
            ) {
                assertEquals(SafeToSpend.Unavailable(day, SafeToSpend.Reason.NO_PAYDAY), result)
            }
            if (result is SafeToSpend.Available) check(day, seen, result)
            println("[$persona] $day: ${describe(result)} ${answers.safeToSpend(result)}")
        }
        println("[$persona] balances off the generator's only by what reached no message yet: ${drift.size} $drift")
    }

    /**
     * Each known balance equals the generator's, less what reached no message or statement by
     * then (a transfer credit only the next statement prints, an unlogged wallet spend): those
     * the app can't know, and they are counted in [drift].
     */
    private fun check(day: LocalDate, seen: Seen, result: SafeToSpend.Available) {
        val end = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        result.balances.filter { it.balance != null }.forEach { checkBalance(day, seen, it) }
        val cardBills = fixture.cycles.filter { cycle ->
            typeOf(cycle.instrumentId) == InstrumentType.CREDIT_CARD && cycle.statementDate <= day &&
                cycle.dueDate < result.payday
        }.mapNotNull { cycle ->
            val paid = fixture.transactions.filter { money.extras.getValue(it.id).paysCycle == cycle.id && it.at < end }
                .map { it.amount }.sum(cycle.totalDue.currency)
            (cycle.totalDue - paid).takeIf { it.minor > 0 && (cycle.dueDate >= day || isLatest(cycle, day)) }
        }
        assertEquals("card bills on $day", cardBills.sum(result.held.currency), result.cardBillsTotal)
    }

    private fun checkBalance(day: LocalDate, seen: Seen, held: HeldBalance) {
        val end = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        val truthId = seen.reconciled.truthInstrumentOf(seen.snapshot.instrument(held.instrumentId)!!)!!
        val last = fixture.transactions.lastOrNull { it.instrumentId == truthId && it.at < end }
        val actual = last?.let { money.extras.getValue(it.id).balanceAfter }
            ?: fixture.instruments.first { it.id == truthId }.openingBalance!!
        val reportedAt = reportedAt(seen, held.instrumentId, day)
        val unseen = fixture.transactions.filter {
            it.instrumentId == truthId && it.at < end && it.id !in seen.ours &&
                (reportedAt == null || it.at >= reportedAt)
        }
        val missed = unseen.map { if (it.direction == Direction.CREDIT) it.amount else -it.amount }.sum(actual.currency)
        assertEquals("$truthId on $day", actual - missed, held.balance)
        if (!missed.isZero) drift += "$truthId on $day: ${unseen.size} unseen (${missed.minor})"
    }

    /** The latest cycle of its card stated by [day]. */
    private fun isLatest(cycle: PersonaFixture.TruthCycle, day: LocalDate): Boolean = fixture.cycles.none {
        it.instrumentId == cycle.instrumentId && it.statementDate > cycle.statementDate && it.statementDate <= day
    }

    /** When the balance [held]'s number starts from was reported: the truth time of our last transaction with one. */
    private fun reportedAt(seen: Seen, holder: String, day: LocalDate): kotlin.time.Instant? {
        val family = setOf(holder) + seen.snapshot.instruments.filter { it.fundedBy == holder }.map { it.id }
        val reported = seen.snapshot.transactions
            .filter { it.instrumentId in family && it.balanceAfter != null && seen.snapshot.dateOf(it) <= day }
            .maxByOrNull { it.occurredAt } ?: return null
        return seen.truthIds(listOf(reported.id)).maxOf { truth.getValue(it).at }
    }

    private fun describe(result: SafeToSpend): String = when (result) {
        is SafeToSpend.Unavailable -> "unavailable (${result.reason})"

        is SafeToSpend.Available ->
            "held ${result.held.minor} − card bills ${result.cardBillsTotal.minor} (${result.cardBills.size}) − " +
                "bills ${result.billsTotal.minor} (${result.bills.size}) = ${result.available.minor} over " +
                "${result.daysLeft} days → ${result.perDay.minor}/day."
    }

    companion object {
        /** The generator's `fixed` rules (personas.py, personas_v1.py) that repeat at least three times by payee. */
        val FIXED = mapOf(
            "salaried" to listOf("ravi_kumar", "city_power", "mobitel"),
            "freelancer" to listOf("kiran_rao", "city_power", "mobitel"),
            "student" to listOf("hostel_mess", "mobitel"),
            // Family's milk is paid in cash monthly too, but cash payments reach no message.
            "family" to listOf("imran_shaikh", "city_power", "little_oaks", "gas_agency"),
            // Not the investor's SIP by net banking: money into a fund isn't a bill (#294).
            "investor" to listOf("ravi_kumar", "lakshmi_iyer", "city_power", "netnova", "mobitel"),
        )

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun personas(): List<Array<Any>> = PersonaFixture.V1_GOLDEN.map { arrayOf<Any>(it) }
    }
}
