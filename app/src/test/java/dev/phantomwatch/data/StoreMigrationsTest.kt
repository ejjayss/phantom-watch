package dev.phantomwatch.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreMigrationsTest {
    private class FakePrefs(val map: MutableMap<String, Any?> = mutableMapOf()) : SharedPreferences {
        override fun getAll(): MutableMap<String, Any?> = map

        override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            map[key] as? MutableSet<String> ?: defValues

        override fun getInt(key: String, defValue: Int): Int = map[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long = map[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float): Float = map[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = map.containsKey(key)

        override fun edit(): SharedPreferences.Editor = FakeEditor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val puts = mutableMapOf<String, Any?>()
            private val drops = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { puts[key] = value }

            override fun putStringSet(
                key: String,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = apply { puts[key] = values }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { puts[key] = value }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { puts[key] = value }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { puts[key] = value }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { puts[key] = value }

            override fun remove(key: String): SharedPreferences.Editor = apply { drops += key }

            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

            override fun commit(): Boolean {
                applyPuts()
                return true
            }

            override fun apply() = applyPuts()

            private fun applyPuts() {
                if (clearAll) map.clear()
                drops.forEach { map.remove(it) }
                map.putAll(puts)
            }
        }
    }

    @Test
    fun legacyStoreGetsStampedAndKeepsData() {
        val prefs = FakePrefs(mutableMapOf<String, Any?>("recent" to "[]"))
        StoreMigrations.stamp(prefs, "resume")
        assertEquals(StoreMigrations.VERSION, prefs.getInt(StoreMigrations.KEY, 0))
        assertEquals("[]", prefs.getString("recent", null))
    }

    @Test
    fun currentStoreIsLeftAlone() {
        val prefs = FakePrefs(mutableMapOf<String, Any?>(StoreMigrations.KEY to StoreMigrations.VERSION))
        StoreMigrations.stamp(prefs, "settings")
        assertEquals(StoreMigrations.VERSION, prefs.getInt(StoreMigrations.KEY, 0))
    }

    @Test
    fun newerStoreKeepsItsStamp() {
        val prefs = FakePrefs(mutableMapOf<String, Any?>(StoreMigrations.KEY to 99))
        StoreMigrations.stamp(prefs, "cfg")
        assertEquals(99, prefs.getInt(StoreMigrations.KEY, 0))
    }

    @Test
    fun decisionMapsStoredVersions() {
        assertEquals(StoreMigrations.Decision.Stamp, StoreMigrations.decision(0))
        assertEquals(StoreMigrations.Decision.Current, StoreMigrations.decision(StoreMigrations.VERSION))
        assertEquals(StoreMigrations.Decision.NewerThanApp, StoreMigrations.decision(StoreMigrations.VERSION + 1))
    }

    @Test
    fun currentResumeJsonStillDecodes() {
        val stored = """[{"kind":"tv","id":"7","title":"Show","poster":"","backdrop":"","season":"1","episode":"2","pos":5000,"dur":60000}]"""
        val entries = ResumePolicy.decodeEntries(stored)
        assertEquals(1, entries.size)
        assertTrue(entries[0].positionMs == 5000L)
    }
}
