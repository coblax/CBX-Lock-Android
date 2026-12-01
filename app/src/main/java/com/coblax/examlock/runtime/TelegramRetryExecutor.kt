package com.coblax.examlock.runtime

import com.coblax.examlock.config.TelegramRetryBaseDelayMs
import com.coblax.examlock.config.TelegramRetryJitterFraction
import com.coblax.examlock.config.TelegramRetryMaxAttempts
import com.coblax.examlock.config.TelegramRetryMultiplier
import java.io.IOException
import kotlin.math.pow
import kotlin.random.Random
import kotlinx.coroutines.delay

internal class TelegramRetryExecutor(
    private val maxAttempts: Int = TelegramRetryMaxAttempts,
    private val baseDelayMs: Long = TelegramRetryBaseDelayMs,
    private val multiplier: Double = TelegramRetryMultiplier,
    private val jitterFraction: Double = TelegramRetryJitterFraction
) {
    suspend fun execute(
        token: String,
        chatId: String,
        message: String,
        canSend: () -> Boolean = { true }
    ): Result<Unit> {
        var lastException: Exception? = null

        for (attempt in 1..maxAttempts) {
            if (!canSend()) return Result.failure(IllegalStateException("Reporting authorization expired."))
            try {
                sendTelegramTextMessage(token, chatId, message)
                return Result.success(Unit)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastException = e

                if (isPermanentFailure(e)) {
                    return Result.failure(e)
                }

                if (attempt < maxAttempts) {
                    val baseDelay = (baseDelayMs * multiplier.pow((attempt - 1).toDouble())).toLong()
                    val jitter = (baseDelay * jitterFraction * Random.nextDouble(-1.0, 1.0)).toLong()
                    delay(baseDelay + jitter)
                }
            }
        }

        return Result.failure(lastException ?: IOException("All retry attempts exhausted"))
    }

    private fun isPermanentFailure(e: Exception): Boolean {
        if (e is TelegramHttpException) {
            return e.statusCode in 400..499 && e.statusCode != 429
        }
        return false
    }
}
