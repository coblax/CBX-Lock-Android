package com.coblax.examlock.persistence

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.coblax.examlock.SecureStrings
import com.coblax.examlock.runtime.TelegramMessageQueueHolder
import com.coblax.examlock.runtime.TelegramPersistentQueue
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** Never include credentials in generated toString(), logs, or saved UI state. */
internal class TelegramCredentials(val token: String, val chatId: String) {
    override fun toString(): String = "TelegramCredentials(redacted)"
}

internal enum class TelegramDestinationSource { Default, Custom, Unavailable }

internal class TelegramDestination(
    val source: TelegramDestinationSource,
    val credentials: TelegramCredentials?
)

/** The override is AES-GCM encrypted with a non-exportable Android Keystore key. */
internal class TelegramDestinationStore(
    context: Context,
    fileName: String = "telegram_destination.bin",
    private val keyAlias: String = "cbx_telegram_destination_v1"
) {
    private val appContext = context.applicationContext
    private val file = AtomicFile(File(appContext.noBackupFilesDir, fileName))
    private var cached: TelegramDestination? = null

    @Synchronized
    fun read(): TelegramDestination {
        cached?.let { return it }
        val result = if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) {
            val token = SecureStrings.telegramBotToken.trim()
            val chatId = SecureStrings.telegramBugChatId.trim()
            TelegramDestination(
                TelegramDestinationSource.Default,
                if (token.isNotBlank() && chatId.isNotBlank()) TelegramCredentials(token, chatId) else null
            )
        } else {
            runCatching {
                val envelope = file.readFully()
                require(envelope.size > 29 && envelope[0] == 1.toByte())
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey(create = false), GCMParameterSpec(128, envelope.copyOfRange(1, 13)))
                cipher.updateAAD(keyAlias.toByteArray(Charsets.UTF_8))
                val payload = JSONObject(String(cipher.doFinal(envelope.copyOfRange(13, envelope.size)), Charsets.UTF_8))
                val token = payload.getString("token")
                val chatId = payload.getString("chatId")
                require(isValidTelegramDestination(token, chatId))
                TelegramDestination(TelegramDestinationSource.Custom, TelegramCredentials(token, chatId))
            }.getOrElse {
                // A damaged override must not silently redirect reports to the bundled destination.
                TelegramDestination(TelegramDestinationSource.Unavailable, null)
            }
        }
        cached = result
        return result
    }

    fun save(token: String, chatId: String) {
        val normalizedToken = token.trim()
        val normalizedChatId = chatId.trim()
        require(isValidTelegramDestination(normalizedToken, normalizedChatId)) { "Invalid Telegram configuration." }
        revokeDelivery()
        synchronized(this) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey(create = true))
            cipher.updateAAD(keyAlias.toByteArray(Charsets.UTF_8))
            val plain = JSONObject().put("token", normalizedToken).put("chatId", normalizedChatId)
                .toString().toByteArray(Charsets.UTF_8)
            val envelope = byteArrayOf(1) + cipher.iv + cipher.doFinal(plain)
            val stream = file.startWrite()
            try {
                stream.write(envelope)
                file.finishWrite(stream)
            } catch (error: Exception) {
                file.failWrite(stream)
                throw error
            }
            cached = TelegramDestination(
                TelegramDestinationSource.Custom, TelegramCredentials(normalizedToken, normalizedChatId)
            )
        }
    }

    fun restoreDefault() {
        revokeDelivery()
        synchronized(this) {
            file.delete()
            check(!file.baseFile.exists()) { "Could not remove Telegram configuration." }
            cached = null
        }
    }

    private fun revokeDelivery() {
        TelegramDiagnosticsConsentStore.revokeConsent(appContext)
        TelegramMessageQueueHolder.shutdown()
        TelegramPersistentQueue(appContext).clear()
    }

    private fun secretKey(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        check(create) { "Telegram encryption key is unavailable." }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
        }.generateKey()
    }

    companion object {
        @Volatile private var instance: TelegramDestinationStore? = null

        fun get(context: Context): TelegramDestinationStore = instance ?: synchronized(this) {
            instance ?: TelegramDestinationStore(context).also { instance = it }
        }
    }
}

internal fun isValidTelegramDestination(token: String, chatId: String): Boolean =
    token.length <= 512 && Regex("[0-9]+:[A-Za-z0-9_-]{20,}").matches(token) &&
        chatId.length <= 128 && Regex("-?[0-9]+|@[A-Za-z][A-Za-z0-9_]{4,}").matches(chatId)
