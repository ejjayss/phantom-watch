package dev.phantomwatch.social

import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TokenVaultTest {
    private val realCodec = TokenVault.codec

    // reversible stand-in for the keystore: same contract, no Android provider on the test JVM
    private object FakeCodec : TokenVault.Codec {
        override fun seal(plain: String): String = "s:" + plain.reversed()

        override fun open(sealed: String): String? = sealed.removePrefix("s:").takeIf { sealed.startsWith("s:") }?.reversed()
    }

    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values

        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues

        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue

        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue

        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue

        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue

        override fun contains(key: String): Boolean = values.containsKey(key)

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val staged = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var cleared = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { staged[key] = value }

            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply { staged[key] = values }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { staged[key] = value }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { staged[key] = value }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { staged[key] = value }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { staged[key] = value }

            override fun remove(key: String): SharedPreferences.Editor = apply { removed.add(key) }

            override fun clear(): SharedPreferences.Editor = apply { cleared = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (cleared) values.clear()
                removed.forEach { values.remove(it) }
                values.putAll(staged)
            }
        }
    }

    @Before
    fun setUp() {
        TokenVault.codec = FakeCodec
    }

    @After
    fun tearDown() {
        TokenVault.codec = realCodec
    }

    @Test
    fun storedTokenIsSealedUnderTheVersionPrefix() {
        val p = FakePrefs()
        val edit = p.edit()
        TokenVault.put(edit, "at", "jwt-access")
        edit.apply()
        val stored = p.values["at"] as String
        assertTrue(stored.startsWith("v1:"))
        // the plaintext token must not appear anywhere in the stored value
        assertFalse(stored.contains("jwt-access"))
        assertEquals("jwt-access", TokenVault.get(p, "at"))
    }

    @Test
    fun legacyPlaintextReadsAndGetsRewritten() {
        val p = FakePrefs()
        p.values["rt"] = "refresh-token"
        assertEquals("refresh-token", TokenVault.get(p, "rt"))
        val stored = p.values["rt"] as String
        assertTrue(stored.startsWith("v1:"))
        assertFalse(stored.contains("refresh-token"))
        assertEquals("refresh-token", TokenVault.get(p, "rt"))
    }

    @Test
    fun tamperedValueIsDroppedInsteadOfReturned() {
        val p = FakePrefs()
        p.values["at"] = "v1:not-sealed"
        assertNull(TokenVault.get(p, "at"))
        assertFalse(p.contains("at"))
    }

    @Test
    fun missingKeyStaysNull() {
        assertNull(TokenVault.get(FakePrefs(), "at"))
    }

    @Test
    fun putFailureRemovesStaleToken() {
        val p = FakePrefs()
        p.values["at"] = "v1:old"
        TokenVault.codec = object : TokenVault.Codec {
            override fun seal(plain: String): String? = null

            override fun open(sealed: String): String? = null
        }
        val edit = p.edit()
        assertFalse(TokenVault.put(edit, "at", "new-token"))
        edit.apply()
        assertFalse(p.contains("at"))
    }

    @Test
    fun transientOpenFailureKeepsStoredToken() {
        val p = FakePrefs()
        p.values["at"] = "v1:sealed"
        TokenVault.codec = object : TokenVault.Codec {
            override fun seal(plain: String): String? = "x"

            override fun open(sealed: String): String? = error("keystore busy")
        }
        assertNull(TokenVault.get(p, "at"))
        assertTrue(p.contains("at"))
    }
}
