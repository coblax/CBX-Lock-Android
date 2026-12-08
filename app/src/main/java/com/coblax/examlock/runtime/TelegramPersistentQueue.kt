package com.coblax.examlock.runtime

import android.content.Context
import com.coblax.examlock.persistence.TelegramDestinationStore
import com.coblax.examlock.config.TelegramOfflineQueueMaxSize
import org.json.JSONArray
import org.json.JSONObject

internal const val TelegramOfflineQueueMaxAgeMillis = 24L * 60L * 60L * 1_000L
internal const val TelegramQueuePrivacyVersion = 5

internal data class QueuedTelegramMessage(
    val id: String,
    val token: String,
    val chatId: String,
    val message: String,
    val enqueuedAt: Long,
    val attemptCount: Int = 0,
    val requiresAuditConsent: Boolean = false
)

internal class TelegramPersistentQueue(
    context: Context,
    private val maxSize: Int = TelegramOfflineQueueMaxSize,
    prefsName: String = "telegram_offline_queue",
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val appContext = context.applicationContext
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val lock = QueueLock

    fun enqueue(entry: QueuedTelegramMessage, canEnqueue: () -> Boolean = { true }): Boolean {
        return synchronized(lock) {
            if (entry.requiresAuditConsent || !canEnqueue()) return@synchronized false
            val entries = ensureLoaded()
            pruneExpiredLocked(entries)
            while (entries.size >= maxSize) {
                entries.removeAt(0)
            }
            entries.add(entry)
            persistEntries(entries)
            true
        }
    }

    fun peek(count: Int): List<QueuedTelegramMessage> {
        synchronized(lock) {
            val entries = ensureLoaded()
            if (pruneExpiredLocked(entries)) {
                persistEntries(entries)
            }
            return entries.take(count)
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            val entries = ensureLoaded()
            entries.removeAll { it.id == id }
            persistEntries(entries)
        }
    }

    fun removeAll(ids: List<String>) {
        if (ids.isEmpty()) return
        synchronized(lock) {
            val idSet = ids.toHashSet()
            val entries = ensureLoaded()
            entries.removeAll { it.id in idSet }
            persistEntries(entries)
        }
    }

    fun size(): Int {
        synchronized(lock) {
            val entries = ensureLoaded()
            if (pruneExpiredLocked(entries)) {
                persistEntries(entries)
            }
            return entries.size
        }
    }

    fun clear() {
        synchronized(lock) {
            prefs.edit().remove(KEY_QUEUE).apply()
        }
    }

    private fun pruneExpiredLocked(entries: MutableList<QueuedTelegramMessage>): Boolean {
        val now = nowMillis()
        return entries.removeAll { entry ->
            isTelegramQueueEntryExpired(entry.enqueuedAt, now)
        }
    }

    private fun ensureLoaded(): MutableList<QueuedTelegramMessage> {
        return loadEntriesFromDisk().toMutableList()
    }

    private fun persistEntries(entries: MutableList<QueuedTelegramMessage>) {
        val json = serializeTelegramQueueForDisk(entries)
        prefs.edit().putString(KEY_QUEUE, json).apply()
    }

    private fun loadEntriesFromDisk(): List<QueuedTelegramMessage> {
        val json = prefs.getString(KEY_QUEUE, null) ?: return emptyList()
        return runCatching {
            deserializeTelegramQueueFromDisk(
                json = json,
                fallbackToken = { TelegramDestinationStore.get(appContext).read().credentials?.token.orEmpty() },
                fallbackChatId = { TelegramDestinationStore.get(appContext).read().credentials?.chatId.orEmpty() }
            ).also { entries ->
                val sanitized = serializeTelegramQueueForDisk(entries)
                if (sanitized != json) prefs.edit().putString(KEY_QUEUE, sanitized).apply()
            }
        }.getOrElse {
            prefs.edit().remove(KEY_QUEUE).apply()
            emptyList()
        }
    }

    private companion object {
        const val KEY_QUEUE = "queued_messages"
        val QueueLock = Any()
    }
}

internal fun isTelegramQueueEntryExpired(
    enqueuedAtMillis: Long,
    nowMillis: Long,
    maxAgeMillis: Long = TelegramOfflineQueueMaxAgeMillis
): Boolean {
    if (enqueuedAtMillis <= 0L) return true
    return nowMillis - enqueuedAtMillis > maxAgeMillis
}

/**
 * Serializes queued messages without persisting plaintext bot token or chat ID on disk.
 * Only the original destination's current credentials can restore an offline entry.
 */
internal fun serializeTelegramQueueForDisk(entries: List<QueuedTelegramMessage>): String {
    val array = JSONArray()
    entries.forEach { entry ->
        array.put(JSONObject().apply {
            put("privacyVersion", TelegramQueuePrivacyVersion)
            put("destination", telegramDestinationFingerprint(entry.token, entry.chatId))
            put("id", entry.id)
            put("message", entry.message)
            put("requiresAuditConsent", entry.requiresAuditConsent)
            put("enqueuedAt", entry.enqueuedAt)
            put("attemptCount", entry.attemptCount)
        })
    }
    return array.toString()
}

internal fun deserializeTelegramQueueFromDisk(
    json: String,
    fallbackToken: () -> String,
    fallbackChatId: () -> String
): List<QueuedTelegramMessage> {
    val array = JSONArray(json)
    val entries = mutableListOf<QueuedTelegramMessage>()
    for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        if (obj.optInt("privacyVersion", 0) != TelegramQueuePrivacyVersion ||
            obj.optBoolean("requiresAuditConsent", true)) continue
        val token = fallbackToken()
        val chatId = fallbackChatId()
        if (token.isBlank() || chatId.isBlank() ||
            obj.optString("destination") != telegramDestinationFingerprint(token, chatId)) continue
        entries.add(
            QueuedTelegramMessage(
                id = obj.getString("id"),
                token = token,
                chatId = chatId,
                message = obj.getString("message"),
                enqueuedAt = obj.getLong("enqueuedAt"),
                attemptCount = obj.optInt("attemptCount", 0)
            )
        )
    }
    return entries
}
