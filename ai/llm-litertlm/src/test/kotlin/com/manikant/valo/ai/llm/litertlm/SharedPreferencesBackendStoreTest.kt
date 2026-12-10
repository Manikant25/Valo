package com.manikant.valo.ai.llm.litertlm

import android.content.SharedPreferences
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

    /** Strings only, which is all the store uses. */
    private class FakeSharedPreferences : SharedPreferences {
        val values = mutableMapOf<String, String>()
        var commits = 0

        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = unsupported()
        override fun getInt(key: String, defValue: Int): Int = unsupported()
        override fun getLong(key: String, defValue: Long): Long = unsupported()
        override fun getFloat(key: String, defValue: Float): Float = unsupported()
        override fun getBoolean(key: String, defValue: Boolean): Boolean = unsupported()
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = unsupported()

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = unsupported()

        private inner class Editor : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, String?>()

            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun remove(key: String) = apply { changes[key] = null }
            override fun putStringSet(key: String, values: Set<String>?) = unsupported()
            override fun putInt(key: String, value: Int) = unsupported()
            override fun putLong(key: String, value: Long) = unsupported()
            override fun putFloat(key: String, value: Float) = unsupported()
            override fun putBoolean(key: String, value: Boolean) = unsupported()
            override fun clear() = unsupported()

            override fun commit(): Boolean {
                commits++
                apply()
                return true
            }

            override fun apply() {
                changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
            }
        }

        private fun unsupported(): Nothing = throw UnsupportedOperationException()
    }
}
