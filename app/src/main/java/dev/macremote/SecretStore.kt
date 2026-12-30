package dev.macremote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Remembers one Mac. The password is encrypted by a hardware-backed key that Android only
 * unlocks for one use after a fingerprint or the phone's PIN.
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("mac", Context.MODE_PRIVATE)

    var address: String
        get() = prefs.getString("address", "")!!
        set(v) = prefs.edit().putString("address", v).apply()
    var user: String
        get() = prefs.getString("user", "")!!
        set(v) = prefs.edit().putString("user", v).apply()
    var apps: List<String>
        get() = prefs.getString("apps", "Finder,Safari,Terminal")!!.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = prefs.edit().putString("apps", v.joinToString(",")).apply()

    val hasPassword get() = prefs.contains("secret")

    fun forgetPassword() {
        prefs.edit().remove("secret").remove("iv").apply()
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    /** Throws [GeneralSecurityException] or [IllegalStateException] if the phone has no screen lock. */
    fun encryptCipher(): Cipher {
        forgetPassword()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                .build()
        )
        return Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, generator.generateKey()) }
    }

    fun save(cipher: Cipher, password: String) {
        val secret = cipher.doFinal(password.toByteArray())
        prefs.edit().putString("secret", b64(secret)).putString("iv", b64(cipher.iv)).apply()
    }

    /** Null when the saved password can no longer be read, e.g. the screen lock was removed. */
    fun decryptCipher(): Cipher? = try {
        val key = keyStore().getKey(ALIAS, null) as SecretKey
        Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64("iv"))) }
    } catch (e: Exception) { forgetPassword(); null }

    fun read(cipher: Cipher): String = cipher.doFinal(unb64("secret")).toString(Charsets.UTF_8)

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(name: String) = Base64.decode(prefs.getString(name, "")!!, Base64.NO_WRAP)

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "mac-password"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
