package com.manikant.valo.ai.llm.litertlm.process

import android.app.ApplicationExitInfo
import com.manikant.valo.ai.llm.litertlm.BackendFallback
import com.manikant.valo.ai.llm.litertlm.BackendFallback.Candidate
import com.manikant.valo.ai.llm.litertlm.BackendRecord
import com.manikant.valo.ai.llm.litertlm.InMemoryBackendStore
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend.Cpu
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend.Gpu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KilledInitTest {

    private val store = InMemoryBackendStore()
    private val order = listOf(Candidate(Gpu, "model.litertlm"), Candidate(Cpu, "model.litertlm"))

    @Test
    fun `a kill during the GPU init doesn't take the GPU away`() {
        store.write("v1", BackendRecord(chosen = Gpu, loading = Gpu))

        forgiveKilledInit(store, "v1", LastExit.KILLED)
        val (_, choice) = BackendFallback(store, "v1").load(order) { it.backend.name }

        assertEquals(Gpu, choice.backend)
    }

    @Test
    fun `a crash during the GPU init still skips the GPU next time`() {
        store.write("v1", BackendRecord(chosen = Gpu, loading = Gpu))

        forgiveKilledInit(store, "v1", LastExit.CRASHED)
        val (_, choice) = BackendFallback(store, "v1").load(order) { it.backend.name }

        assertEquals(Cpu, choice.backend)
    }

    @Test
    fun `nothing changes without a loading marker`() {
        val record = BackendRecord(chosen = Cpu, failed = setOf(Gpu))
        store.write("v1", record)

        forgiveKilledInit(store, "v1", LastExit.KILLED)

        assertEquals(record, store.read("v1"))
        forgiveKilledInit(store, "v2", LastExit.KILLED)
        assertNull(store.read("v2"))
    }

    @Test
    fun `exit reasons read as kills or crashes`() {
        assertEquals(LastExit.KILLED, lastExitOf(ApplicationExitInfo.REASON_LOW_MEMORY, 0))
        assertEquals(LastExit.KILLED, lastExitOf(ApplicationExitInfo.REASON_OTHER, 0))
        assertEquals(LastExit.KILLED, lastExitOf(ApplicationExitInfo.REASON_SIGNALED, 9))
        assertEquals(LastExit.CRASHED, lastExitOf(ApplicationExitInfo.REASON_SIGNALED, 11))
        assertEquals(LastExit.CRASHED, lastExitOf(ApplicationExitInfo.REASON_CRASH_NATIVE, 0))
        assertEquals(LastExit.CRASHED, lastExitOf(ApplicationExitInfo.REASON_UNKNOWN, 0))
    }
}
