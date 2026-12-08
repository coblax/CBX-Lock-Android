package com.coblax.examlock

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

internal object DeviceAdminCredential {
    private const val Alias = "cbx.local.admin.v1"
    private fun prefs(context: Context) = context.getSharedPreferences("device_admin_auth", Context.MODE_PRIVATE)

    private fun tag(key: SecretKey, input: String) = Mac.getInstance("HmacSHA256").run {
        init(key)
        doFinal(input.toByteArray())
    }

    // Only a device that has never enrolled may use the bundled bootstrap verifier.
    fun verifyIfConfigured(context: Context, input: String): Boolean? = try {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val stored = prefs(context).getString("tag", null)
        val key = store.getKey(Alias, null) as? SecretKey
        when {
            stored == null && key == null -> null
            stored == null || key == null -> false
            else -> MessageDigest.isEqual(Base64.decode(stored, Base64.NO_WRAP), tag(key, input))
        }
    } catch (_: Exception) { false }

    fun save(context: Context, input: String): Boolean = runCatching {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(Alias, null) as? SecretKey
        val key = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_SIGN).build())
            generateKey()
        }
        try {
            check(prefs(context).edit().putString("tag", Base64.encodeToString(tag(key, input), Base64.NO_WRAP)).commit())
            true
        } catch (error: Exception) {
            if (existing == null) store.deleteEntry(Alias)
            throw error
        }
    }.getOrDefault(false)
}
