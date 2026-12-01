package com.coblax.examlock.runtime

import android.content.Context
import com.coblax.examlock.AlarmAcknowledgePayload
import com.coblax.examlock.AlarmAcknowledgeType
import com.coblax.examlock.BuildConfig
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import com.coblax.examlock.persistence.TelegramDestinationStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun buildTelegramAlarmAcknowledgeMessage(
    payload: AlarmAcknowledgePayload
): String = buildString {
    appendLine("[ALARM ACKNOWLEDGED]")
    appendLine("Waktu: ${payload.timestamp}")
    appendLine("Action: ${payload.ackAction}")
    appendLine("Alarm: ${payload.alarmType.telegramLabel}")
    appendLine("Ujian: ${payload.examName.ifBlank { "-" }}")
    appendLine("Session URL host: ${payload.examUrlHost.ifBlank { "-" }}")
    appendLine("Session URL hash: ${payload.examUrlHashShort.ifBlank { "-" }}")
    appendLine("Perangkat: ${payload.deviceLabel.ifBlank { "-" }}")
    appendLine("App version: ${payload.appVersion.ifBlank { "-" }}")
    appendLine("Admin overrides: ${payload.adminOverridesSummary.ifBlank { "-" }}")
    appendLine("Sesi ujian dimulai: ${if (payload.examSessionStarted) "Ya" else "Belum"}")
    appendLine("Runtime guards armed: ${if (payload.runtimeGuardsArmed) "Ya" else "Tidak"}")
    payload.participantContext?.appendTelegramLines(this)
    appendLine("Violation count: ${payload.violationCount}")
    appendLine("Detail ref: ${payload.detailRef.ifBlank { "-" }}")

    when (payload.alarmType) {
        AlarmAcknowledgeType.AppSwitch -> {
            appendLine("Last trigger: ${payload.lastTrigger?.ifBlank { "-" } ?: "-"}")
            appendLine(
                "Fallback guard active: ${
                    payload.fallbackGuardActive?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
        }
        AlarmAcknowledgeType.Keyboard -> {
            appendLine("Detected keyboard: ${payload.keyboardLabel?.ifBlank { "-" } ?: "-"}")
        }
        AlarmAcknowledgeType.Overlay -> {
            appendLine(
                "Overlay heuristic risk: ${
                    payload.overlayHeuristicRisk?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Overlay confirmed: ${
                    payload.overlayConfirmed?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine("Overlay last trigger: ${payload.overlayLastTrigger?.ifBlank { "-" } ?: "-"}")
            appendLine("Overlay last timestamp: ${payload.overlayLastDetectedAt?.ifBlank { "-" } ?: "-"}")
            appendLine("Overlay last context: ${redactTelegramContextText(payload.overlayLastContext)}")
            appendLine(
                "Overlay shield active: ${
                    payload.overlayShieldActive?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
        }
        AlarmAcknowledgeType.Bluetooth -> {
            appendLine(
                "Bluetooth enabled: ${
                    payload.bluetoothEnabled?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
        }
        AlarmAcknowledgeType.Clipboard -> {
            appendLine("Last confirmed change: ${payload.lastConfirmedAt?.ifBlank { "-" } ?: "-"}")
            appendLine("Last decision: ${payload.lastDecision?.ifBlank { "-" } ?: "-"}")
            appendLine(
                "Baseline semantic signature: ${
                    redactClipboardSignatureForTelegram(payload.clipboardBaselineSemanticSignature)
                }"
            )
            appendLine(
                "Detected semantic signature: ${
                    redactClipboardSignatureForTelegram(payload.clipboardDetectedSemanticSignature)
                }"
            )
            appendLine(
                "Current semantic signature: ${
                    redactClipboardSignatureForTelegram(payload.clipboardCurrentSemanticSignature)
                }"
            )
        }
        AlarmAcknowledgeType.Geofence -> {
            appendLine("Location policy source: ${payload.geofencePolicySource?.ifBlank { "-" } ?: "-"}")
            appendLine(
                "Geofence enabled: ${
                    payload.geofenceEnabled?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine("Geofence shape: ${payload.geofenceShapeType?.ifBlank { "-" } ?: "-"}")
            appendLine("Polygon vertex count: ${payload.geofencePolygonVertexCount?.toString() ?: "-"}")
            appendLine("Circle center count: ${payload.geofenceCircleCenterCount?.toString() ?: "-"}")
            appendLine("Geofence verdict: ${payload.geofenceVerdict?.ifBlank { "-" } ?: "-"}")
            appendLine("Shared radius meters: ${payload.geofenceRadiusMeters?.ifBlank { "-" } ?: "-"}")
            appendLine("Distance from closest center: ${payload.geofenceDistanceMeters?.ifBlank { "-" } ?: "-"}")
            appendLine("Location provider: ${payload.geofenceProvider?.ifBlank { "-" } ?: "-"}")
            appendLine("Location accuracy meters: ${payload.geofenceAccuracyMeters?.ifBlank { "-" } ?: "-"}")
            appendLine("Location fix quality: ${payload.geofenceFixQuality?.ifBlank { "-" } ?: "-"}")
            appendLine("Location fix age: ${payload.geofenceFixAge?.ifBlank { "-" } ?: "-"}")
            appendLine(
                "Location permission granted: ${
                    payload.geofencePermissionGranted?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Precise location granted: ${
                    payload.geofencePreciseGranted?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Location services enabled: ${
                    payload.geofenceServicesEnabled?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
        }
        AlarmAcknowledgeType.FakeLocation -> {
            appendLine("Fake-location bypass state: ${payload.fakeLocationBypassState?.ifBlank { "-" } ?: "-"}")
            appendLine("Fake-location verdict: ${payload.fakeLocationVerdict?.ifBlank { "-" } ?: "-"}")
            appendLine("Confidence tier: ${payload.fakeLocationConfidenceTier?.ifBlank { "-" } ?: "-"}")
            appendLine("Fix quality: ${payload.fakeLocationFixQuality?.ifBlank { "-" } ?: "-"}")
            appendLine(
                "Fix-quality eligible: ${
                    payload.fakeLocationFixQualityEligible?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Location permission granted: ${
                    payload.fakeLocationPermissionGranted?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Location services enabled: ${
                    payload.fakeLocationServicesEnabled?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Location snapshot available: ${
                    payload.fakeLocationSnapshotAvailable?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Mock location flag: ${
                    payload.fakeLocationMockDetected?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine(
                "Developer options enabled: ${
                    payload.fakeLocationDeveloperOptionsEnabled?.let { if (it) "Ya" else "Tidak" } ?: "-"
                }"
            )
            appendLine("Suspicious fake-location packages: ${payload.fakeLocationSuspiciousPackages?.ifBlank { "-" } ?: "-"}")
            appendLine("Supporting signals: ${payload.fakeLocationSignals?.ifBlank { "-" } ?: "-"}")
        }
    }
}

internal suspend fun sendTelegramAlarmAcknowledge(
    context: Context,
    payload: AlarmAcknowledgePayload
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val authorizationRevision = TelegramDiagnosticsConsentStore.currentRevision
        require(BuildConfig.REMOTE_DIAGNOSTICS_ENABLED) {
            "Diagnostik jarak jauh dinonaktifkan untuk build ini."
        }
        require(TelegramDiagnosticsConsentStore.isAuditConsentGranted(context)) {
            "Persetujuan pelaporan audit ujian belum diberikan."
        }

        val destination = requireNotNull(TelegramDestinationStore.get(context).read().credentials) {
            "Telegram configuration is unavailable."
        }
        val token = destination.token
        val chatId = destination.chatId

        require(token.isNotBlank()) { "Token Telegram belum dikonfigurasi." }
        require(chatId.isNotBlank()) { "Chat ID Telegram belum dikonfigurasi." }

        val message = buildTelegramAlarmAcknowledgeMessage(payload)

        val queue = TelegramMessageQueueHolder.getOrInitialize(context)
        buildTelegramMessageChunks(message).forEach { chunk ->
            queue.send(
                token = token,
                chatId = chatId,
                message = chunk,
                authorizationRevision = authorizationRevision
            )
        }
    }
}
