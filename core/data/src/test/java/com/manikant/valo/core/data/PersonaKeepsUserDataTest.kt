package com.manikant.valo.core.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.portability.inMemoryDatabase
import com.manikant.valo.core.database.RoomChatStore
import com.manikant.valo.core.database.RoomLedgerStore
import com.manikant.valo.core.database.RoomPlanStore
import com.manikant.valo.core.database.RoomProfileStore
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.rawMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

/**
 * #243 QA-43: "Load persona" (and leaving it for real capture) replaces the ledger only. The
 * user's goals, budgets, chats and profile, in the same database, stay. Synthetic data only.
 */
@RunWith(AndroidJUnit4::class)
class PersonaKeepsUserDataTest {

    private val db = inMemoryDatabase()
    private val plan = RoomPlanStore({ db }, Dispatchers.IO)
    private val profile = RoomProfileStore({ db }, Dispatchers.IO)
    private val chat = RoomChatStore({ db }, Dispatchers.IO)
    private val goal =
        Goal("g1", "Bike", Money(80_000_00L, Currency.INR), LocalDate(2027, 3, 31), GoalTracking.VIRTUAL_ENVELOPE)
    private val budget = Budget("dining_out", Money(4_000_00L, Currency.INR))

    @After
    fun tearDown() = db.close()

    private fun TestScope.repository(vararg sources: FakeSource) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = RoomLedgerStore({ db }, Dispatchers.IO),
        sources = sources.toList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = backgroundScope,
        workDispatcher = Dispatchers.IO,
    )

    private suspend fun setUpUserData() {
        plan.saveGoal(goal)
        plan.saveBudget(budget)
        profile.save("""{"name":"Asha"}""")
        val conversation = chat.create("Rent", T0)
        chat.save(conversation.id, ChatRecord(0, "q", "Rent?"), T0, keepMessages = 100)
    }

    private suspend fun assertUserDataKept() {
        val kept = plan.inputs.first()
        assertEquals(listOf(goal), kept.goals)
        assertEquals(listOf(budget), kept.budgets)
        assertEquals("""{"name":"Asha"}""", profile.get())
        assertEquals(listOf("Rent"), chat.conversations().map { it.conversation.title })
    }

    @Test
    fun `loading a persona keeps goals, budgets, chats and the profile`() = runTest {
        setUpUserData()
        val repository = repository()

        repository.loadPersona("student", withStatements = false)

        assertTrue(repository.state.value.ledger.transactions.isNotEmpty())
        assertUserDataKept()
    }

    @Test
    fun `leaving a persona for real capture keeps them too`() = runTest {
        setUpUserData()
        val inbox = rawMessage(
            sourceType = SourceType.SMS,
            sender = "VM-KSTRBK",
            body = "Rs.250.00 debited from A/c XX4417 on 02-03-26 to VPA tiffin@kestrel. Ref 612345678901",
            receivedAt = T0,
        )
        val repository = repository(FakeSource(SourceType.SMS, listOf(inbox)))
        repository.loadPersona("student", withStatements = false)

        repository.backfill(SourceType.SMS, limit = null)

        assertEquals(null, repository.state.value.fixture)
        assertUserDataKept()
    }

    private companion object {
        val T0 = Instant.fromEpochMilliseconds(1_766_000_000_000)
    }
}
