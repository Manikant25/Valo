package com.manikant.valo.core.data

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.fixture.PersonaFixtureReader
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.CaptureQueue
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.PipelineGate
import com.manikant.valo.core.data.pipeline.QueuedMessage
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

/**
 * Capture while the ledger can't be opened (#192: on Android 15 and later, a process started while
 * the phone is locked). What arrives waits in the capture queue, survives the process dying, and
 * reaches the ledger once it opens; nothing is dropped.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LockedCaptureTest {

    private val store = FakeLedgerStore()
    private val queue = FakeCaptureQueue()
    private val notifications by lazy {
        PersonaFixtureReader(TestFixtures.files, INDIA).read("salaried").messages
            .filter { it.sourceType == SourceType.NOTIFICATION }
            .sortedBy { it.receivedAt }
            .take(3)
    }

    private fun TestScope.repository(
        vararg sources: FakeSource,
        scope: CoroutineScope = backgroundScope,
        unlocks: Flow<Unit> = emptyFlow(),
        gate: PipelineGate = PipelineGate(),
    ) = DefaultPipelineRepository(
        regions = INDIA_PACKS,
        fixtureRegions = INDIA,
        homeCurrency = { Currency.INR },
        store = store,
        sources = sources.toList(),
        fixtureFiles = TestFixtures.files,
        statementReader = FakeStatementReader(),
        scope = scope,
        workDispatcher = StandardTestDispatcher(testScheduler),
        captureQueue = queue,
        unlocks = unlocks,
        gate = gate,
    )

    /** A stored ledger, then a restart with the database closed until [FakeLedgerStore.unlock]. */
    private suspend fun TestScope.storedLedgerThenLocked() {
        repository(FakeSource(SourceType.NOTIFICATION)).loadPersona("freelancer", withStatements = false)
        runCurrent()
        store.keepPersonaAsStored()
        store.lock()
    }

    @Test
    fun `what arrives before the ledger opens waits in the queue and survives the process dying`() = runTest {
        storedLedgerThenLocked()
        val process = CoroutineScope(backgroundScope.coroutineContext + Job())
        val source = FakeSource(SourceType.NOTIFICATION)
        val first = repository(source, scope = process)
        runCurrent()

        notifications.forEach { source.liveFeed.emit(it) }
        runCurrent()
        assertEquals(notifications, queue.messages.values.toList())
        assertEquals(ActivityKind.RESTORING, first.state.value.activity?.kind)

        // The process dies before the phone is unlocked; the next one starts locked too.
        process.coroutineContext[Job]!!.cancel()
        val restarted = repository(FakeSource(SourceType.NOTIFICATION))
        runCurrent()
        assertEquals(3, queue.messages.size)

        store.unlock()
        runCurrent()

        val state = restarted.state.value
        assertNull(state.activity)
        assertEquals(notifications.map { it.id }.toSet(), state.messages.map { it.message.id }.toSet())
        assertTrue(state.messages.all { it.origin == MessageOrigin.LIVE })
        assertTrue("each leaves the queue once processed", queue.messages.isEmpty())
    }

    @Test
    fun `what can't be read yet when the ledger opens is processed at the next unlock`() = runTest {
        storedLedgerThenLocked()
        val unlocks = MutableSharedFlow<Unit>()
        val source = FakeSource(SourceType.NOTIFICATION)
        val restarted = repository(source, unlocks = unlocks)
        runCurrent()
        source.liveFeed.emit(notifications.first())
        runCurrent()

        // The ledger opened with the phone still locked (an install not moved yet): the queue can't be read.
        queue.readable = false
        store.unlock()
        runCurrent()
        assertTrue(restarted.state.value.messages.isEmpty())
        assertEquals(1, queue.messages.size)

        queue.readable = true
        unlocks.emit(Unit)
        runCurrent()
        assertEquals(listOf(notifications.first().id), restarted.state.value.messages.map { it.message.id })
        assertTrue(queue.messages.isEmpty())
    }

    @Test
    fun `a queued message is stored with the carried ledger, once, even if it is queued twice`() = runTest {
        // A real ledger from the SMS inbox; nothing it holds is a stored input.
        val salaried = PersonaFixtureReader(TestFixtures.files, INDIA).read("salaried").messages
        val inbox = salaried.filter { it.sourceType == SourceType.SMS }.sortedBy { it.receivedAt }.take(INBOX)
        repository(FakeSource(SourceType.SMS, history = inbox)).backfill(SourceType.SMS)
        runCurrent()
        val before = store.ledger
        store.lock()

        // A restart without SMS access (a Play build) stays on the restored ledger; a notification waits.
        val notification = notifications.first()
        val source = FakeSource(SourceType.NOTIFICATION)
        repository(source)
        runCurrent()
        source.liveFeed.emit(notification)
        runCurrent()
        store.unlock()
        runCurrent()

        assertTrue("stored at once", store.inputs.containsKey(notification.id))
        assertEquals(1, store.ledger.sources.count { it.rawRef == notification.id })
        val refs = store.ledger.sources.map { it.rawRef }.toSet()
        assertTrue("the carried ledger is kept", refs.containsAll(before.sources.map { it.rawRef }))
        val after = store.ledger

        // The process died after processing it but before it left the queue: it comes back once.
        store.lock()
        queue.add(notification)
        repository(FakeSource(SourceType.NOTIFICATION))
        runCurrent()
        store.unlock()
        runCurrent()
        assertTrue(queue.messages.isEmpty())
        assertEquals(1, store.ledger.sources.count { it.rawRef == notification.id })
        assertEquals(after.transactions.size, store.ledger.transactions.size)
    }

    @Test
    fun `while a restore holds the gate nothing is drained and new capture is queued for the restart`() = runTest {
        // An earlier process left a message; this one's gate is closed by a backup restore.
        queue.add(notifications.first())
        val gate = PipelineGate().apply { pause() }
        val source = FakeSource(SourceType.NOTIFICATION)
        val unlocks = MutableSharedFlow<Unit>()
        val paused = repository(source, unlocks = unlocks, gate = gate)
        runCurrent()
        source.liveFeed.emit(notifications[1])
        unlocks.emit(Unit)
        runCurrent()

        assertTrue(paused.state.value.messages.isEmpty())
        assertEquals(notifications.take(2), queue.messages.values.toList())
        assertEquals(0, store.replaces)

        // The restart reads the restored data with an open gate, and takes both.
        val restarted = repository(FakeSource(SourceType.NOTIFICATION))
        runCurrent()
        assertEquals(
            notifications.take(2).map {
                it.id
            }.toSet(),
            restarted.state.value.messages.map { it.message.id }.toSet(),
        )
        assertTrue(queue.messages.isEmpty())
    }

    @Test
    fun `a queue that can't take a message leaves it in memory`() = runTest {
        storedLedgerThenLocked()
        queue.accepting = false
        val source = FakeSource(SourceType.NOTIFICATION)
        val restarted = repository(source)
        runCurrent()
        source.liveFeed.emit(notifications.first())
        runCurrent()
        assertTrue(queue.messages.isEmpty())

        store.unlock()
        runCurrent()
        assertEquals(listOf(notifications.first().id), restarted.state.value.messages.map { it.message.id })
    }

    @Test
    fun `once the ledger is open live messages skip the queue`() = runTest {
        val source = FakeSource(SourceType.NOTIFICATION)
        val repository = repository(source)
        runCurrent()
        source.liveFeed.emit(notifications.first())
        runCurrent()
        assertEquals(0, queue.added)
        assertEquals(listOf(notifications.first().id), repository.state.value.messages.map { it.message.id })
    }

    @Test
    fun `an unlock retries the restore at once instead of waiting out the back-off`() = runTest {
        storedLedgerThenLocked()
        store.openFailures = 3
        store.unlock()
        val unlocks = MutableSharedFlow<Unit>()
        val restarted = repository(FakeSource(SourceType.NOTIFICATION), unlocks = unlocks)

        // Tries at 0, 0.5 s and 1.5 s fail; the next would wait until 3.5 s.
        advanceTimeBy(1_600.milliseconds)
        runCurrent()
        assertEquals(ActivityKind.RESTORING, restarted.state.value.activity?.kind)

        unlocks.emit(Unit)
        runCurrent()
        assertNull(restarted.state.value.activity)
        assertTrue(restarted.state.value.restored)
    }
}

private const val INBOX = 40

/** The capture queue in memory, as if on disk: it outlives a repository. */
internal class FakeCaptureQueue : CaptureQueue {
    val messages = linkedMapOf<String, RawMessage>()
    var accepting = true

    /** `false` plays a locked phone: nothing waiting can be opened. */
    var readable = true
    var added = 0
        private set

    override fun add(message: RawMessage): Boolean {
        if (!accepting) return false
        added++
        messages["q${messages.size}-${message.id}"] = message
        return true
    }

    override fun waiting() =
        if (readable) messages.map { (handle, message) -> QueuedMessage(handle, message) } else emptyList()

    override fun remove(queued: QueuedMessage) {
        messages.remove(queued.handle)
    }
}
