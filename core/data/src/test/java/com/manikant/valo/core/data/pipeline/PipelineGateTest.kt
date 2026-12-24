package com.manikant.valo.core.data.pipeline

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PipelineGateTest {

    @Test
    fun `pausing waits for the change in progress, then holds every later one until resumed`() = runTest {
        val gate = PipelineGate()
        val events = mutableListOf<String>()
        val finish = CompletableDeferred<Unit>()
        backgroundScope.launch {
            gate.write {
                events += "rebuild started"
                finish.await()
                events += "rebuild done"
            }
        }
        runCurrent()
        val pausing = backgroundScope.launch { gate.pause().also { events += "paused" } }
        runCurrent()
        assertFalse("the pause waits for the rebuild", gate.isPaused)

        finish.complete(Unit)
        runCurrent()
        assertTrue(gate.isPaused)
        assertTrue(pausing.isCompleted)

        backgroundScope.launch { gate.write { events += "live message" } }
        runCurrent()
        assertEquals(listOf("rebuild started", "rebuild done", "paused"), events)

        gate.resume()
        runCurrent()
        assertEquals("live message", events.last())
        assertFalse(gate.lock.isLocked)
    }

    @Test
    fun `a closed gate still lets reads take the lock`() = runTest {
        val gate = PipelineGate()
        gate.pause()
        assertTrue(gate.lock.tryLock())
        gate.lock.unlock()
    }
}
