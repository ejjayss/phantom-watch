package dev.phantomwatch.social

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// session tokens sit encrypted under an Android Keystore AES-GCM key; values written in
// plaintext by older builds are rewritten on first read so an existing login survives
internal object TokenVault {
    internal interface Codec {
        fun seal(plain: String): String?

        fun open(sealed: String): String?
    }

    private const val PREFIX = "v1:"

    internal var codec: Codec = KeyStoreCodec

    fun get(p: SharedPreferences, key: String): String? {
        val raw = p.getString(key, null) ?: return null
        if (!raw.startsWith(PREFIX)) {
            codec.seal(raw)?.let { p.edit().putString(key, PREFIX + it).apply() }
            return raw
        }
        val opened = runCatching { codec.open(raw.removePrefix(PREFIX)) }
        if (opened.isFailure) return null
        val plain = opened.getOrNull()
        if (plain == null) p.edit().remove(key).apply()
        return plain
    }

    fun put(edit: SharedPreferences.Editor, key: String, value: String): Boolean {
        val sealed = codec.seal(value)
        if (sealed == null) {
            edit.remove(key)
            return false
        }
        edit.putString(key, PREFIX + sealed)
        return true
    }

    private object KeyStoreCodec : Codec {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "pw_session_tokens"
        private const val IV_LEN = 12
        private const val TAG_BITS = 128

        @Volatile
        private var cached: SecretKey? = null

        private fun key(): SecretKey {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
                val existing = (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
                val secret = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
                    init(
                        KeyGenParameterSpec.Builder(
                            ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build(),
                    )
                    generateKey()
                }
                cached = secret
                return secret
            }
        }

        override fun seal(plain: String): String? = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }.getOrNull()

        override fun open(sealed: String): String? {
            val all = try {
                Base64.getDecoder().decode(sealed)
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (all.size <= IV_LEN) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, all, 0, IV_LEN))
            return try {
                String(cipher.doFinal(all, IV_LEN, all.size - IV_LEN), Charsets.UTF_8)
            } catch (_: AEADBadTagException) {
                null
            }
        }
    }
}
