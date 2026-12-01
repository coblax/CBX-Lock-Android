package com.coblax.examlock.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import com.coblax.examlock.persistence.TelegramDestinationStore
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val MessageQueueTag = "TelegramMessageQueue"

internal class TelegramMessageQueue(
    context: Context,
    private val retryExecutor: TelegramRetryExecutor = TelegramRetryExecutor(),
    private val rateLimiter: TelegramRateLimiter = TelegramRateLimiter(),
    private val persistentQueue: TelegramPersistentQueue = TelegramPersistentQueue(context.applicationContext),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) {
    private val appContext: Context = context.applicationContext
    private val flusher = TelegramQueueFlusher(
        context = appContext,
        queue = persistentQueue,
        retryExecutor = retryExecutor,
        rateLimiter = rateLimiter,
        scope = scope
    )

    suspend fun send(
        token: String,
        chatId: String,
        message: String,
        authorizationRevision: Long = TelegramDiagnosticsConsentStore.currentRevision
    ): Result<Unit> {
        val canSend = {
            TelegramDiagnosticsConsentStore.currentRevision == authorizationRevision &&
                TelegramDiagnosticsConsentStore.isRemoteReportingConfigured(appContext) &&
                TelegramDiagnosticsConsentStore.isConsentGranted(appContext) &&
                TelegramDestinationStore.get(appContext).read().credentials.let {
                    it?.token == token && it.chatId == chatId
                }
        }
        if (!canSend()) return Result.failure(IllegalStateException("Reporting is unavailable for this session."))
        rateLimiter.acquire()

        val result = retryExecutor.execute(token, chatId, message, canSend)

        if (result.isFailure && canSend()) {
            val entry = QueuedTelegramMessage(
                id = UUID.randomUUID().toString(),
                token = token,
                chatId = chatId,
                message = message,
                enqueuedAt = System.currentTimeMillis()
            )
            persistentQueue.enqueue(entry, canSend)
            Log.i(MessageQueueTag, "Message queued for later delivery: ${entry.id}")
        }

        return result
    }

    fun sendAsync(token: String, chatId: String, message: String): Job {
        return scope.launch {
            send(token, chatId, message)
        }
    }

    fun startNetworkListener() {
        flusher.register()
        // Flush on startup if queue has pending messages and network is available
        if (persistentQueue.size() > 0 && isNetworkAvailable()) {
            flusher.triggerFlush()
        }
    }

    fun shutdown() {
        flusher.unregister()
        scope.cancel()
    }

    private fun isNetworkAvailable(): Boolean {
        val connectivityManager = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

/**
 * Singleton holder for the app-wide TelegramMessageQueue instance.
 * Initialized only after remote diagnostics consent is granted.
 */
internal object TelegramMessageQueueHolder {
    @Volatile
    private var _instance: TelegramMessageQueue? = null

    val instance: TelegramMessageQueue
        get() = _instance ?: error("TelegramMessageQueue not initialized. Call initialize() first.")

    fun getOrInitialize(context: Context): TelegramMessageQueue {
        initialize(context)
        return instance
    }

    fun initialize(context: Context) {
        check(TelegramDiagnosticsConsentStore.isRemoteReportingConfigured(context) &&
            TelegramDiagnosticsConsentStore.isConsentGranted(context))
        if (_instance == null) {
            synchronized(this) {
                if (_instance == null) {
                    _instance = TelegramMessageQueue(context.applicationContext).also {
                        it.startNetworkListener()
                    }
                }
            }
        }
    }

    @Synchronized
    fun shutdown() {
        _instance?.shutdown()
        _instance = null
    }
}
