package com.coblax.examlock.runtime

import com.coblax.examlock.AlarmAcknowledgePayload
import com.coblax.examlock.AlarmAcknowledgeType
import com.coblax.examlock.ExamParticipantContext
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
    fun clipboardAlarmAcknowledgeMessageNeverLeaksRawClipboardText() {
        val payload = AlarmAcknowledgePayload(
            timestamp = "2026-11-26 20:00:00",
            alarmType = AlarmAcknowledgeType.Clipboard,
            examName = "UTS Matematika",
            examUrlHost = "exam.smkn1tanjungpandan.sch.id",
            examUrlHashShort = "ABCDEF123456",
            deviceLabel = "Samsung SM-A155F",
            appVersion = "3.3.12",
            adminOverridesSummary = "none",
            examSessionStarted = true,
            runtimeGuardsArmed = true,
            violationCount = 1,
            detailRef = "CLIPBOARD_CHANGED",
            participantContext = ExamParticipantContext(
                displayName = "Siswa Uji",
                username = "12345",
                userId = "99",
                role = "SISWA",
                kodeKelas = "XII-RPL",
                kodeRuang = "LAB-1",
                sourceKey = "cbt_exam_frontend_auth_v1"
            ),
            lastConfirmedAt = "2026-11-26 20:00:00",
            lastDecision = "ConfirmedForeignCopy",
            clipboardBaselineSemanticSignature = "item0=text|PersonalSecretPassword123",
            clipboardDetectedSemanticSignature = "item0=text|CheatingAnswerKeyParagraph",
            clipboardCurrentSemanticSignature = "item0=text|CheatingAnswerKeyParagraph"
        )

        val message = buildTelegramAlarmAcknowledgeMessage(payload)

        assertTrue(message.contains("[ALARM ACKNOWLEDGED]"))
        assertTrue(message.contains("Baseline semantic signature: sha256:"))
        assertTrue(message.contains("Detected semantic signature: sha256:"))
        assertFalse(message.contains("PersonalSecretPassword123"))
        assertFalse(message.contains("CheatingAnswerKeyParagraph"))
    }

    @Test
    fun geofenceAlarmAcknowledgeMessageStripsRawCoordinatesButKeepsDistanceAndVerdict() {
        val payload = AlarmAcknowledgePayload(
            timestamp = "2026-11-26 20:05:00",
            alarmType = AlarmAcknowledgeType.Geofence,
            examName = "UTS Matematika",
            examUrlHost = "exam.smkn1tanjungpandan.sch.id",
            examUrlHashShort = "ABCDEF123456",
            deviceLabel = "Samsung SM-A155F",
            appVersion = "3.3.12",
            adminOverridesSummary = "none",
            examSessionStarted = true,
            runtimeGuardsArmed = true,
            violationCount = 2,
            detailRef = "GEOFENCE_RUNTIME_OUTSIDE",
            geofencePolicySource = "qr",
            geofenceEnabled = true,
            geofenceShapeType = "circle",
            geofenceCircleCenterCount = 1,
            geofenceCircleCentersSummary = "-2.741234, 107.634567",
            geofenceVerdict = "Outside",
            geofenceCurrentCoordinates = "-2.759999, 107.649999",
            geofenceCenterCoordinates = "-2.741234, 107.634567",
            geofenceRadiusMeters = "120.0",
            geofenceDistanceMeters = "245.5",
            geofenceProvider = "fused",
            geofenceAccuracyMeters = "8.4",
            geofenceFixQuality = "Good",
            geofenceFixAge = "2s",
            geofencePermissionGranted = true,
            geofenceServicesEnabled = true,
            geofencePreciseGranted = true
        )

        val message = buildTelegramAlarmAcknowledgeMessage(payload)

        assertTrue(message.contains("Geofence verdict: Outside"))
        assertTrue(message.contains("Distance from closest center: 245.5"))
        assertTrue(message.contains("Shared radius meters: 120.0"))
        assertFalse(message.contains("-2.759999"))
        assertFalse(message.contains("107.649999"))
        assertFalse(message.contains("-2.741234"))
        assertFalse(message.contains("107.634567"))
        assertFalse(message.contains("Current coordinates:"))
        assertFalse(message.contains("Closest / primary center:"))
    }

    @Test
    fun diagnosticEventFormatterRedactsWifiSsidBssidAndCoordinates() {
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
        assertTrue(formatted.contains("[coord]"))
        assertTrue(formatted.contains("bssid=**:**:**:**:**:**"))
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
