package com.manikant.valo.ai.llm.litertlm

import android.content.SharedPreferences

/** In-memory [SharedPreferences] for the stores' tests. Strings only, which is all they use. */
internal class FakeSharedPreferences : SharedPreferences {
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
