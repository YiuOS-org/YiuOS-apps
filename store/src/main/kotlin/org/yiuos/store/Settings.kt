package org.yiuos.store

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the GitHub sign-in so that only this app on this phone can read it. */
interface Safe {
    fun close(text: String): String
    fun open(text: String): String?
}

class PhoneSafe : Safe {
    private fun key(): SecretKey {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keys.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    override fun close(text: String): String {
        val cipher = Cipher.getInstance(KIND).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    override fun open(text: String): String? = try {
        val data = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(KIND).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12)) }
        String(cipher.doFinal(data, 12, data.size - 12))
    } catch (_: GeneralSecurityException) {
        null // the key is gone, for example after the app's data was copied to another phone
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object { const val NAME = "github"; const val KIND = "AES/GCM/NoPadding" }
}

class Settings(context: Context, private val safe: Safe) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var automatic: Boolean
        get() = prefs.getBoolean("automatic", true)
        set(value) = prefs.edit().putBoolean("automatic", value).apply()

    fun uses(source: String) = prefs.getBoolean("uses_$source", true)
    fun use(source: String, on: Boolean) = prefs.edit().putBoolean("uses_$source", on).apply()

    var gitHub: String?
        get() = prefs.getString("github", null)?.let(safe::open)
        set(value) = prefs.edit().apply { if (value == null) remove("github") else putString("github", safe.close(value)) }.apply()

    /** The developer's projects that have nothing to download yet. */
    var soon: Set<String>
        get() = prefs.getStringSet("soon", null)?.toSet() ?: Own.soon
        set(value) = prefs.edit().putStringSet("soon", value).apply()

    var lastLook: Long
        get() = prefs.getLong("look", 0)
        set(value) = prefs.edit().putLong("look", value).apply()
}
