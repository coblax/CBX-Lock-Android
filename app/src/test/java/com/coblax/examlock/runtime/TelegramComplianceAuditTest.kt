package com.coblax.examlock.runtime

import com.coblax.examlock.model.DiagnosticEvent
import com.coblax.examlock.model.DiagnosticEventLevel
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramComplianceAuditTest {

    @Test
    fun consentStoreRequiresCurrentConsentVersion() {
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGrantedFromVersion(0))
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGrantedFromVersion(-1))
        assertTrue(
            TelegramDiagnosticsConsentStore.isConsentGrantedFromVersion(
                TelegramDiagnosticsConsentStore.CurrentConsentVersion
            )
        )
        assertFalse(
            TelegramDiagnosticsConsentStore.isConsentGrantedFromVersion(
                TelegramDiagnosticsConsentStore.CurrentConsentVersion + 1
            )
        )
    }

    @Test
    fun clipboardSignatureRedactionHashesPlaintextAndPreservesChangeDetection() {
        val secretOne = "item0=text|MyBankOtp998877AndPassword!"
        val secretTwo = "item0=text|CopiedAnswerFromOtherApp"

        val redactedOne = redactClipboardSignatureForTelegram(secretOne)
        val redactedOneRepeat = redactClipboardSignatureForTelegram(secretOne)
        val redactedTwo = redactClipboardSignatureForTelegram(secretTwo)

        assertFalse(redactedOne.contains("MyBankOtp998877AndPassword"))
        assertFalse(redactedTwo.contains("CopiedAnswerFromOtherApp"))
        assertTrue(redactedOne.startsWith("sha256:"))
        assertEquals(redactedOne, redactedOneRepeat)
        assertNotEquals(redactedOne, redactedTwo)
        assertEquals("clipboard_empty", redactClipboardSignatureForTelegram("clipboard_empty"))
        assertEquals("-", redactClipboardSignatureForTelegram(""))
        assertEquals("-", redactClipboardSignatureForTelegram(null))
    }

    @Test
    fun helpEventFormatterIncludesOnlyTheEventCodeAndTime() {
        val event = DiagnosticEvent(
            timestamp = "20:10:00.000",
            level = DiagnosticEventLevel.WARNING.name,
            code = "NETWORK_STATE_CHANGED",
            screen = "Exam",
            appElapsedMs = 5_000L,
            sessionElapsedMs = 2_000L,
            details = "ssid=RumahSiswaWiFi | bssid=aa:bb:cc:dd:ee:ff | lat=-2.741234 | lng=107.634567 | token=secret999"
        )

        val formatted = formatDiagnosticEvent(event)

        assertFalse(formatted.contains("RumahSiswaWiFi"))
        assertFalse(formatted.contains("aa:bb:cc:dd:ee:ff"))
        assertFalse(formatted.contains("-2.741234"))
        assertFalse(formatted.contains("107.634567"))
        assertFalse(formatted.contains("secret999"))
        assertEquals("20:10:00.000 | WARNING | NETWORK_STATE_CHANGED", formatted)
    }

    @Test
    fun persistentQueueDiskFormatOmitsPlaintextCredentialsAndExpiresOldEntries() {
        val now = 1_700_100_000_000L
        val entries = listOf(
            QueuedTelegramMessage(
                id = "msg-1",
                token = "123456789:SECRET_BOT_TOKEN_VALUE",
                chatId = "-100987654321",
                message = "DIAGNOSTIK CBX LOCK",
                enqueuedAt = now - 60_000L,
                attemptCount = 1
            )
        )

        val diskJson = serializeTelegramQueueForDisk(entries)

        assertFalse(diskJson.contains("SECRET_BOT_TOKEN_VALUE"))
        assertFalse(diskJson.contains("-100987654321"))
        assertFalse(diskJson.contains("\"token\""))
        assertFalse(diskJson.contains("\"chatId\""))

        val restored = deserializeTelegramQueueFromDisk(
            json = diskJson,
            fallbackToken = { entries.single().token },
            fallbackChatId = { entries.single().chatId }
        )
        assertEquals(1, restored.size)
        assertEquals(entries.single().token, restored[0].token)
        assertEquals(entries.single().chatId, restored[0].chatId)
        assertEquals("DIAGNOSTIK CBX LOCK", restored[0].message)

        assertFalse(isTelegramQueueEntryExpired(now - 60_000L, now))
        assertTrue(isTelegramQueueEntryExpired(now - TelegramOfflineQueueMaxAgeMillis - 1L, now))
    }
}
