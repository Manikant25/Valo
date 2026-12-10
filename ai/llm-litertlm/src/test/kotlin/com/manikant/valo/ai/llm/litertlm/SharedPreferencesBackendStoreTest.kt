package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.litertlm.LiteRtBackend.Cpu
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend.Gpu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedPreferencesBackendStoreTest {

    private val preferences = FakeSharedPreferences()

    @Test
    fun `round-trips a record`() {
        val store = SharedPreferencesBackendStore(preferences, deviceBuild = "fold4/1")
        val record = BackendRecord(chosen = Cpu, failed = setOf(Gpu), loading = Cpu)

        store.write("gemma-4-E2B@abc", record)

        assertEquals(record, store.read("gemma-4-E2B@abc"))
        assertEquals(1, preferences.commits)
    }

    @Test
    fun `an empty record is not the same as no record`() {
        val store = SharedPreferencesBackendStore(preferences, deviceBuild = "fold4/1")
        assertNull(store.read("v1"))

        store.write("v1", BackendRecord())

        assertEquals(BackendRecord(), store.read("v1"))
    }

    @Test
    fun `records are scoped to the device build`() {
        SharedPreferencesBackendStore(
            preferences,
            deviceBuild = "fold4/1",
        ).write("v1", BackendRecord(failed = setOf(Gpu)))

        assertNull(SharedPreferencesBackendStore(preferences, deviceBuild = "fold4/2").read("v1"))
    }

    @Test
    fun `clear forgets one model version`() {
        val store = SharedPreferencesBackendStore(preferences, deviceBuild = "fold4/1")
        store.write("v1", BackendRecord(chosen = Cpu))
        store.write("v2", BackendRecord(chosen = Gpu))

        store.clear("v1")

        assertNull(store.read("v1"))
        assertEquals(BackendRecord(chosen = Gpu), store.read("v2"))
    }
}
