package com.manikant.valo.domain.engines.golden

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.OwedEngine
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.ledger.golden.FixtureCorrections
import com.manikant.valo.domain.ledger.golden.FixtureLedger
import com.manikant.valo.domain.ledger.golden.FixtureStatements
import com.manikant.valo.domain.ledger.golden.PersonaFixture
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import kotlinx.datetime.Month
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * G2: for the four generator v1 personas and the investor over 12 months, the monthly totals of
 * the three views equal the ground truth (`totals.json`) to the paisa, and so does what left
 * without being spent (invested, moved to the user's own accounts Valo doesn't read: #294).
 *
 * The whole pipeline runs: every transaction message, read as a perfect extractor would read it,
 * and every monthly statement go through the real [com.manikant.valo.domain.ledger.Reconciler],
 * then the [MerchantResolver] (with one correction per merchant, since the generator's merchants
 * are fictional), then the engines. Nothing from the truth ledger reaches the engines except what
 * the app would also know:
 * - card and BNPL opening balances come from the first imported statement;
 * - cash, UPI Lite and wallet balances at each month's start and end, which the coverage meter
 *   needs to turn money put in into money unexplained, stand for what the user would confirm (a
 *   cash count, a balance message).
 *
 * Two modes, as in the ledger's golden tests: `truth` (the extractor names every kind) and `blind`
 * (moves between own instruments arrive as purchases and income, and the ledger finds them).
 */
@RunWith(Parameterized::class)
class GoldenTotalsTest(private val persona: String, private val mode: String) {

    private val root = PersonaFixture.fixturesDir("v1")
    private val fixture = PersonaFixture.load(persona, root)
    private val statements = FixtureStatements.load(persona, root)
    private val totals = FixtureTotals.load(persona, root)

    private val reconciled = FixtureLedger.reconcile(
        fixture,
        statements,
        if (mode == BLIND) FixtureCorrections::blind else { kind: TxnKind, _: Direction -> kind },
    )
    private val ledger = MerchantResolver(rules = FixtureCorrections.oneRulePerMerchant(fixture))
        .categorize(reconciled.ledger)
    private val snapshot =
        LedgerSnapshot(ledger.instruments, ledger.transactions, ledger.links, ledger.cycles, PersonaFixture.CURRENCY)

    /** Our instrument id → the generator's. */
    private val truthId: Map<String, String> = ledger.instruments.associate {
        it.id to (reconciled.truthInstrumentOf(it) ?: "?${it.id}")
    } + (CoverageEngine.CASH to fixture.instruments.first { it.type == InstrumentType.CASH }.id)

    private fun ourId(truth: String): String =
        truthId.entries.firstOrNull { it.value == truth && it.key != CoverageEngine.CASH }?.key
            ?: CoverageEngine.CASH.takeIf { truthId[it] == truth }
            ?: "?$truth"

    /** What a statement import tells: each card's and BNPL account's balance on the first statement. */
    private val owedAnchors = statements.filter { it.owed }.groupBy { it.truthInstrumentId }.map { (truth, own) ->
        val first = own.minBy { it.periodStart }
        BalanceAnchor(ourId(truth), first.periodStart, first.openingPrinted)
    }

    /** Cash, UPI Lite and wallet balances at each month's start and end. */
    private val gapAnchors = fixture.instruments.filter { it.type in GAP_TYPES }.flatMap { instrument ->
        totals.months.flatMap { month ->
            val range = range(month.month)
            val (opening, closing) = month.balances.getValue(instrument.id)
            listOf(
                BalanceAnchor(ourId(instrument.id), range.start, PersonaFixture.inr(opening)),
                BalanceAnchor(ourId(instrument.id), range.dayAfter, PersonaFixture.inr(closing)),
            )
        }
    }.distinct()

    private val spend = SpendEngine(snapshot)
    private val owed = OwedEngine(snapshot)
    private val coverage = CoverageEngine(snapshot)

    @Test
    fun `Spent matches every month, in total and by category`() = compareMonths { month, range ->
        val view = spend.spent(range)
        listOfNotNull(
            diff("spent", view.total.minor, month.spent),
            diff("spent by category", view.byCategory.mapValues { it.value.minor }, month.spentByCategory),
        )
    }

    @Test
    fun `Cash flow matches every month`() = compareMonths { month, range ->
        val view = spend.cashFlow(range)
        listOfNotNull(
            diff("cash in", view.moneyIn.minor, month.cashIn),
            diff("cash out", view.moneyOut.minor, month.cashOut),
            diff("cash net", view.net.minor, month.cashNet),
        )
    }

    @Test
    fun `money invested or moved to own accounts elsewhere matches every month, and is never spent`() =
        compareMonths { month, range ->
            val expected = month.notSpent ?: FixtureTotals.NotSpent(0, 0)
            val view = spend.notSpent(range)
            listOfNotNull(
                diff("invested", view.invested.minor, expected.invested),
                diff("moved to own accounts elsewhere", view.movedOut.minor, expected.movedOut),
            )
        }

    @Test
    fun `Owed matches every month, in total and by card and BNPL account`() = compareMonths { month, range ->
        val view = owed.owed(range, owedAnchors)
        listOfNotNull(
            diff("owed", view.total.minor, month.owed),
            diff(
                "owed by instrument",
                view.lines.associate {
                    truthId.getValue(it.instrumentId) to it.outstanding.minor
                },
                month.owedByInstrument,
            ),
            diff("charged", view.lines.sumOf { it.charged.minor }, month.charged),
            diff("repaid", view.lines.sumOf { it.repaid.minor }, month.repaid),
            diff("refunded", view.lines.sumOf { it.refunded.minor }, month.refunded),
            diff("other credits", view.lines.sumOf { it.otherCredits.minor }, 0L),
            diff("anchored", view.lines.all { it.anchored }, true),
        )
    }

    @Test
    fun `unexplained cash, UPI Lite and wallet money matches every month`() = compareMonths { month, range ->
        val report = coverage.coverage(range, gapAnchors)
        val byInstrument = report.outflows.filter { it.unexplained.minor != 0L }
            .associate { truthId.getValue(it.instrumentId) to it.unexplained.minor }
        listOfNotNull(
            diff("unexplained", report.unexplained.minor, month.unexplained),
            diff("unexplained by instrument", byInstrument, month.unexplainedByInstrument),
            diff("exact", report.exact, true),
        )
    }

    @Test
    fun `the year matches too, and coverage is reported`() {
        val year = DateRange(range(totals.months.first().month).start, range(totals.months.last().month).endInclusive)
        val spent = spend.spent(year).total.minor
        val net = spend.cashFlow(year).net.minor
        val owedAtEnd = owed.owed(year, owedAnchors).total.minor
        val unexplained = coverage.coverage(year, gapAnchors).unexplained.minor
        val monthly = totals.months.map { coverage.coverage(range(it.month), gapAnchors).percent }
        println(
            "G2 v1/$persona/$mode: 12 months exact; year spent $spent, cash flow net $net, owed at end $owedAtEnd, " +
                "unexplained $unexplained paise; coverage ${monthly.min()}–${monthly.max()}% by month",
        )
        val mismatches = listOfNotNull(
            diff("year spent", spent, totals.year.spent),
            diff("year cash flow net", net, totals.year.cashNet),
            diff("owed at year end", owedAtEnd, totals.year.owedAtEnd),
            diff("year unexplained", unexplained, totals.year.unexplained),
        )
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun compareMonths(check: (FixtureTotals.Month, DateRange) -> List<String>) {
        val mismatches = totals.months.flatMap { month ->
            check(month, range(month.month)).map { "${month.month} $it" }
        }
        assertTrue("${mismatches.size} mismatches:\n" + mismatches.joinToString("\n"), mismatches.isEmpty())
    }

    private fun <T> diff(what: String, actual: T, expected: T): String? =
        "$what: $actual != expected $expected".takeIf { actual != expected }

    private fun range(month: String): DateRange {
        val (year, number) = month.split('-').map { it.toInt() }
        return DateRange.month(year, Month(number))
    }

    companion object {
        private const val BLIND = "blind"
        private val GAP_TYPES = setOf(InstrumentType.CASH, InstrumentType.UPI_LITE, InstrumentType.WALLET)

        @JvmStatic
        @Parameterized.Parameters(name = "{0} {1}")
        fun cases(): List<Array<String>> =
            PersonaFixture.V1_GOLDEN.flatMap { listOf(arrayOf(it, "truth"), arrayOf(it, BLIND)) }
    }
}
