package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.entity.FxRateEntity
import com.manikant.valo.core.database.fixtures.Fixtures
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.InstrumentChoice
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class LedgerStoreTest {

    private val db = inMemoryDatabase()
    private val store = RoomLedgerStore({ db }, Dispatchers.IO)

    @After
    fun tearDown() = db.close()

    private val purchase = Fixtures.transaction(id = "t1", instrumentId = Fixtures.creditCard.id)
    private val payment = Fixtures.transaction(id = "t2", kind = TxnKind.CARD_BILL_PAYMENT)
    private val cycle = CardCycle(
        instrumentId = Fixtures.creditCard.id,
        statementDate = LocalDate(2026, 3, 12),
        dueDate = LocalDate(2026, 4, 1),
        totalDue = Money(45_000L, Currency.INR),
        minDue = null,
        paid = Money(45_000L, Currency.INR),
    )
    private val ledger = StoredLedger(
        instruments = listOf(Fixtures.creditCard, Fixtures.savings),
        transactions = listOf(purchase, payment),
        sources = listOf(
            TxnSource("t1", SourceType.SMS, "m1", ParsedBy.TEMPLATE),
            TxnSource("t1", SourceType.STATEMENT, "s1#1", ParsedBy.STATEMENT),
            TxnSource("t2", SourceType.NOTIFICATION, "m2", ParsedBy.LEARNED_TEMPLATE),
        ),
        links = listOf(TxnLink("t2", "cycle:card:2026-03-12", LinkType.BILL_PAYMENT_FOR_CYCLE)),
        cycles = listOf(cycle),
    )

    @Test
    fun openingTwiceIsHarmless() = runTest {
        store.open()
        store.replaceLedger(ledger)
        store.open()

        assertEquals(ledger.transactions.toSet(), store.loadLedger().transactions.toSet())
    }

    @Test
    fun aReplacedLedgerReadsBackWhole() = runTest {
        store.replaceLedger(ledger)

        val loaded = store.loadLedger()

        assertEquals(ledger.instruments.toSet(), loaded.instruments.toSet())
        assertEquals(ledger.transactions.toSet(), loaded.transactions.toSet())
        assertEquals(ledger.sources.toSet(), loaded.sources.toSet())
        assertEquals(ledger.links, loaded.links)
        assertEquals(ledger.cycles, loaded.cycles)
    }

    @Test
    fun replacingDropsWhatTheNewLedgerNoLongerHas() = runTest {
        store.replaceLedger(ledger)
        val smaller = StoredLedger(
            instruments = listOf(Fixtures.savings),
            transactions = listOf(payment),
            sources = listOf(ledger.sources.last()),
            links = emptyList(),
            cycles = emptyList(),
        )

        store.replaceLedger(smaller)

        assertEquals(smaller, store.loadLedger())
    }

    @Test
    fun learnedTemplatesAndRulesSurviveALedgerRebuildButNotClearAll() = runTest {
        val template = LearnedTemplate("lt1", "KSTRBK", "^Spent (?<amount>[0-9.]+)$", mapOf("amount" to "amount"), 1)
        val rule = Rule("r1", "Udupi Tiffin House", "dining_out", null)
        store.saveLearnedTemplate(template)
        store.replaceRules(listOf(rule))

        store.replaceLedger(ledger)
        assertEquals(listOf(template), store.learnedTemplates())
        assertEquals(listOf(rule), store.rules())

        store.clearAll()
        assertEquals(StoredLedger.EMPTY, store.loadLedger())
        assertEquals(emptyList<LearnedTemplate>(), store.learnedTemplates())
        assertEquals(emptyList<Rule>(), store.rules())
    }

    @Test
    fun instrumentChoicesSurviveALedgerRebuildButNotClearAll() = runTest {
        val confirmed = InstrumentChoice(
            Fixtures.creditCard.copy(label = "Travel card", type = InstrumentType.CREDIT_CARD, confirmedByUser = true),
        )
        val merged = InstrumentChoice(Fixtures.savings.copy(id = "old"), mergedInto = Fixtures.savings.id)
        val notMine = InstrumentChoice(Fixtures.savings.copy(id = "parent", last4 = "4321"), notMine = true)
        store.saveInstrumentChoice(confirmed)
        store.saveInstrumentChoice(merged)
        store.saveInstrumentChoice(notMine)
        store.saveInstrumentChoice(notMine.copy(notMine = false, mergedInto = Fixtures.savings.id))

        store.replaceLedger(ledger)
        assertEquals(
            listOf(confirmed, merged, notMine.copy(notMine = false, mergedInto = Fixtures.savings.id))
                .sortedBy { it.instrumentId },
            store.instrumentChoices(),
        )

        store.deleteInstrumentChoice("old")
        assertEquals(listOf(confirmed.instrumentId, "parent"), store.instrumentChoices().map { it.instrumentId })

        store.clearAll()
        assertEquals(emptyList<InstrumentChoice>(), store.instrumentChoices())
    }

    @Test
    fun ledgerInputsSurviveALedgerRebuildReplaceByIdAndGoWithClearAll() = runTest {
        val notification = StoredInput("m1", "notification", "{}")
        val statement = StoredInput("s1", "statement", """{"name":"a.csv"}""")
        store.saveLedgerInputs(listOf(statement, notification))
        store.saveLedgerInputs(listOf(statement.copy(body = """{"name":"b.csv"}""")))
        store.saveLedgerInputs(emptyList())

        store.replaceLedger(ledger)
        assertEquals(listOf(notification, statement.copy(body = """{"name":"b.csv"}""")), store.ledgerInputs())

        store.clearAll()
        assertEquals(emptyList<StoredInput>(), store.ledgerInputs())
    }

    /**
     * #243 QA-43: "Load persona" replaces the ledger and what it is built from, never what the
     * user set up: goals, budgets, the profile, chats, notes and downloaded rates stay.
     */
    @Test
    fun clearLedgerKeepsWhatTheUserSetUp() = runTest {
        val plan = RoomPlanStore({ db }, Dispatchers.IO)
        val profile = RoomProfileStore({ db }, Dispatchers.IO)
        val chat = RoomChatStore({ db }, Dispatchers.IO)
        val goal =
            Goal("g1", "Bike", Money(80_000_00L, Currency.INR), LocalDate(2027, 3, 31), GoalTracking.VIRTUAL_ENVELOPE)
        val budget = Budget("dining_out", Money(4_000_00L, Currency.INR))
        val reference = FxRate.parse(Currency.EUR, Currency.INR, LocalDate(2026, 3, 2), "90.12")
        val billed = FxRate.parse(Currency.USD, Currency.INR, LocalDate(2026, 3, 2), "84.50")
        store.replaceLedger(ledger.copy(billedRates = listOf(billed)))
        store.saveLearnedTemplate(
            LearnedTemplate("lt1", "KSTRBK", "^Spent (?<amount>[0-9.]+)$", mapOf("amount" to "amount"), 1),
        )
        store.replaceRules(listOf(Rule("r1", "Udupi Tiffin House", "dining_out", null)))
        store.saveInstrumentChoice(InstrumentChoice(Fixtures.savings.copy(confirmedByUser = true)))
        store.saveLedgerInputs(listOf(StoredInput("m1", "notification", "{}")))
        plan.saveGoal(goal)
        plan.saveBudget(budget)
        profile.save("""{"name":"Asha"}""")
        val conversation = chat.create("Rent", Instant.fromEpochMilliseconds(1_766_000_000_000))
        chat.save(conversation.id, ChatRecord(0, "q", "Rent?"), conversation.createdAt, keepMessages = 100)
        db.fxRateDao().upsertAll(listOf(reference.toEntity(FxRateEntity.REFERENCE)))

        store.clearLedger()

        assertEquals(StoredLedger.EMPTY, store.loadLedger())
        assertEquals(emptyList<LearnedTemplate>(), store.learnedTemplates())
        assertEquals(emptyList<Rule>(), store.rules())
        assertEquals(emptyList<InstrumentChoice>(), store.instrumentChoices())
        assertEquals(emptyList<StoredInput>(), store.ledgerInputs())
        val kept = plan.inputs.first()
        assertEquals(listOf(goal), kept.goals)
        assertEquals(listOf(budget), kept.budgets)
        assertEquals("""{"name":"Asha"}""", profile.get())
        assertEquals(listOf("Rent"), chat.conversations().map { it.conversation.title })
        assertEquals(listOf(reference), db.fxRateDao().byOrigin(FxRateEntity.REFERENCE).map { it.toModel() })
    }

    @Test
    fun manualRatesAreOnePerPairAndDayEitherWayRoundAndSurviveALedgerClear() = runTest {
        val day = LocalDate(2026, 3, 12)
        store.saveManualRate(FxRate.parse(Currency.USD, Currency.INR, day, "85"))
        store.saveManualRate(FxRate.parse(Currency.INR, Currency.USD, day, "0.0125"))
        assertEquals(listOf(FxRate.parse(Currency.INR, Currency.USD, day, "0.0125")), store.manualRates())

        store.clearLedger()
        assertEquals("the user's own rate stays", 1, store.manualRates().size)

        store.deleteManualRate(Currency.USD, Currency.INR, day)
        assertEquals(emptyList<FxRate>(), store.manualRates())
    }
}
