package com.manikant.valo.core.database.dao

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.ValoDatabase
import com.manikant.valo.core.database.entity.UserNoteEntity
import com.manikant.valo.core.database.fixtures.Fixtures
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.database.mapper.toEmbedding
import com.manikant.valo.core.database.mapper.toEmbeddingBlob
import com.manikant.valo.core.database.mapper.toEntity
import com.manikant.valo.core.database.mapper.toModel
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.LearnedTemplate
import com.manikant.valo.core.model.Merchant
import com.manikant.valo.core.model.Rule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SupportingDaosTest {

    private lateinit var db: ValoDatabase

    @Before
    fun setUp() {
        db = inMemoryDatabase()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun instrumentsAreFoundByIdAndLast4() = runTest {
        val other = Fixtures.instrument(id = "other-bank", last4 = "8535").copy(issuer = "Osprey Bank")
        db.instrumentDao().upsertAll(listOf(Fixtures.savings, Fixtures.creditCard, other).map { it.toEntity() })

        assertEquals(Fixtures.creditCard, db.instrumentDao().getById("card")!!.toModel())
        assertEquals(listOf("other-bank", "savings"), db.instrumentDao().getByLast4("8535").map { it.id })
        assertEquals(3, db.instrumentDao().observeAll().first().size)

        db.instrumentDao().upsert(Fixtures.creditCard.copy(confirmedByUser = true).toEntity())
        assertTrue(db.instrumentDao().getById("card")!!.confirmedByUser)
    }

    @Test
    fun cardCyclesComeNewestFirstAndByDueDate() = runTest {
        db.instrumentDao().upsert(Fixtures.creditCard.toEntity())
        val february = cycle(statement = LocalDate(2026, 2, 12), due = LocalDate(2026, 3, 1))
        val march = cycle(statement = LocalDate(2026, 3, 12), due = LocalDate(2026, 4, 1))
        db.cardCycleDao().upsert(february.toEntity())
        db.cardCycleDao().upsert(march.toEntity())

        assertEquals(listOf(march, february), db.cardCycleDao().getForInstrument("card").map { it.toModel() })
        assertEquals(march, db.cardCycleDao().getLatest("card")!!.toModel())
        assertNull(db.cardCycleDao().getLatest("savings"))

        val dueInMarch = db.cardCycleDao().getDueBetween(
            LocalDate(2026, 3, 1).toEpochDays(),
            LocalDate(2026, 4, 1).toEpochDays(),
        )
        assertEquals(listOf(february), dueInMarch.map { it.toModel() })

        val paid = february.copy(paid = Money(4_250_000L, Currency.INR))
        db.cardCycleDao().upsert(paid.toEntity())
        assertEquals(paid, db.cardCycleDao().observeForInstrument("card").first().last().toModel())
    }

    @Test
    fun learnedTemplatesComeMostTrustedFirstAndCountVerifications() = runTest {
        val dao = db.learnedTemplateDao()
        dao.upsert(template("new", verified = 1).toEntity())
        dao.upsert(template("trusted", verified = 9).toEntity())
        dao.upsert(template("other-sender", verified = 50).copy(senderHeader = "VM-OSPREY").toEntity())

        assertEquals(listOf("trusted", "new"), dao.getBySender("CP-KSTRBK-T").map { it.id })

        dao.incrementVerified("new")
        dao.incrementVerified("new")
        assertEquals(3, dao.getBySender("CP-KSTRBK-T").single { it.id == "new" }.verifiedCount)

        dao.delete("trusted")
        assertEquals(listOf("new"), dao.getBySender("CP-KSTRBK-T").map { it.id })
    }

    @Test
    fun merchantsAndRulesRoundTrip() = runTest {
        val merchant = Merchant("m1", "Amazon", listOf("AMZN PAY*IN", "Amazon Pay"), "shopping")
        db.merchantDao().upsert(merchant.toEntity())
        assertEquals(merchant, db.merchantDao().getById("m1")!!.toModel())
        assertEquals(listOf(merchant), db.merchantDao().observeAll().first().map { it.toModel() })

        val rule = Rule("r1", "SWIGGY", "food", null)
        db.ruleDao().upsert(rule.toEntity())
        assertEquals(listOf(rule), db.ruleDao().getAll().map { it.toModel() })
        db.ruleDao().delete("r1")
        assertTrue(db.ruleDao().getAll().isEmpty())
    }

    @Test
    fun goalsAndBudgetsRoundTrip() = runTest {
        val soon =
            Goal(
                "g1",
                "Laptop",
                Money.ofMajor(80_000, Currency.INR),
                LocalDate(2026, 9, 1),
                GoalTracking.SAVINGS_ACCOUNT,
            )
        val later = soon.copy(id = "g2", name = "Trip", targetDate = LocalDate(2027, 1, 1))
        db.goalDao().upsert(later.toEntity())
        db.goalDao().upsert(soon.toEntity())
        assertEquals(listOf(soon, later), db.goalDao().observeAll().first().map { it.toModel() })

        val budget = Budget("food", Money.ofMajor(8_000, Currency.INR))
        db.budgetDao().upsert(budget.toEntity())
        db.budgetDao().upsert(budget.copy(monthly = Money.ofMajor(9_000, Currency.INR)).toEntity())
        assertEquals(listOf(9_000_00L), db.budgetDao().getAll().map { it.monthlyMinor })
    }

    @Test
    fun userNotesKeepTheirEmbedding() = runTest {
        val vector = floatArrayOf(0.25f, -1f, 3e-5f)
        db.userNoteDao().upsert(UserNoteEntity("n1", "Rent is due on the 5th", vector.toEmbeddingBlob()))

        val stored = db.userNoteDao().getAll().single()
        assertEquals("Rent is due on the 5th", stored.text)
        assertArrayEquals(vector, stored.embedding.toEmbedding(), 0f)
        assertEquals(0L, stored.createdAt)
    }

    private fun cycle(statement: LocalDate, due: LocalDate) = CardCycle(
        instrumentId = "card",
        statementDate = statement,
        dueDate = due,
        totalDue = Money(4_250_000L, Currency.INR),
        minDue = Money(212_500L, Currency.INR),
        paid = Money.zero(Currency.INR),
    )

    private fun template(id: String, verified: Int) = LearnedTemplate(
        id = id,
        senderHeader = "CP-KSTRBK-T",
        pattern = "debited by Rs (?<amount>[0-9.,]+)",
        fieldMap = mapOf("amount" to "amount"),
        verifiedCount = verified,
    )
}
