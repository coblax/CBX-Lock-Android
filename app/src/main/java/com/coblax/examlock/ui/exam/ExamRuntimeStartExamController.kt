package com.coblax.examlock.ui.exam

import android.content.Context
import android.os.SystemClock
import com.coblax.examlock.ActivityLockTaskBridge
import com.coblax.examlock.ExamWebViewSessionResetStep
import com.coblax.examlock.clearExamWebViewSessionData
import com.coblax.examlock.ClipboardChangeDecision
import com.coblax.examlock.LowRamProfile
import com.coblax.examlock.diagnosticLabel
import com.coblax.examlock.i18n.localized
import com.coblax.examlock.model.DiagnosticEventLevel
import com.coblax.examlock.model.UiLanguage
import com.coblax.examlock.readClipboardSnapshotLite

internal fun resetStartExamPreparationSecurityEpisodes(flowUiState: ExamRuntimeFlowUiState) {
    flowUiState.geofenceViolationCount.intValue = 0
    flowUiState.geofenceRuntimeEpisodeKey.value = null
    flowUiState.lastGeofenceTrigger.value = null
    flowUiState.lastGeofenceAt.value = null
    flowUiState.lastGeofenceContext.value = null
    flowUiState.lastGeofenceRefreshAt.value = null
    flowUiState.showGeofenceViolationDialog.value = false
    flowUiState.fakeLocationViolationCount.intValue = 0
    flowUiState.fakeLocationRuntimeEpisodeKey.value = null
    flowUiState.lastFakeLocationTrigger.value = null
    flowUiState.lastFakeLocationAt.value = null
    flowUiState.lastFakeLocationContext.value = null
    flowUiState.showFakeLocationViolationDialog.value = false
}

internal fun finalizeStartExamSession(
    context: Context,
    lockTaskBridge: ActivityLockTaskBridge,
    flowUiState: ExamRuntimeFlowUiState,
    adminUiState: ExamRuntimeAdminUiState,
    clipboardUiState: ExamRuntimeClipboardUiState,
    securityUiState: ExamRuntimeSecurityUiState,
    lockTaskAlreadyActive: Boolean,
    hideSystemKeyboard: () -> Unit,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit
) {
    flowUiState.webViewSessionResetError.value = null
    adminUiState.examSessionStartedAtElapsedMs.value = SystemClock.elapsedRealtime()
    // Set examSessionStarted BEFORE engage to prevent examGuardArmed from
    // briefly becoming false during the transition (race condition fix).
    flowUiState.examSessionStarted.value = true
    if (!lockTaskAlreadyActive) {
        lockTaskBridge.engage(allowLockTask = false)
    }
    val clipboardSnapshot = readClipboardSnapshotLite(context)
    clipboardUiState.clipboardDecisionFingerprint.value = clipboardSnapshot.decisionFingerprint
    clipboardUiState.clipboardDecisionSemanticSignature.value = clipboardSnapshot.semanticSignature
    clipboardUiState.lastClipboardObservedAt.value = null
    clipboardUiState.lastClipboardConfirmedAt.value = null
    clipboardUiState.lastClipboardObservedSignature.value = null
    clipboardUiState.lastClipboardBaselineSemanticSignature.value = null
    clipboardUiState.lastClipboardDetectedSemanticSignature.value = null
    clipboardUiState.lastClipboardDecision.value = ClipboardChangeDecision.Idle.diagnosticLabel()
    clipboardUiState.clipboardPreBackgroundFingerprint.value = null
    clipboardUiState.clipboardPreBackgroundSignature.value = null
    clipboardUiState.clipboardPreBackgroundSemanticSignature.value = null
    clipboardUiState.clipboardResumeCheckPending.value = false
    if (flowUiState.useBuiltInExamKeyboard.value) {
        hideSystemKeyboard()
    } else {
        flowUiState.showBuiltInExamKeyboard.value = false
    }
    securityUiState.overlayGuardActive.value = false
    recordAction(
        "OVERLAY_GUARD_WINDOW_DISABLED",
        "reason=transparent_overlay_does_not_block_foreign_windows",
        DiagnosticEventLevel.INFO
    )
}

internal suspend fun prepareCleanExamWebViewSessionForStart(
    context: Context,
    existingWebView: SecureExamWebView?,
    lowRamProfile: LowRamProfile,
    flowUiState: ExamRuntimeFlowUiState,
    adminUiState: ExamRuntimeAdminUiState,
    uiLanguage: UiLanguage,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    onRecoveryStateIdle: () -> Unit,
    recoveryScope: String = "",
    keepStorageForRendererRetry: Boolean = false,
    onRestartRecoveryAccepted: () -> Unit = onRecoveryStateIdle,
    onResetProgress: ((ExamWebViewSessionResetStep) -> Unit)? = null
): Boolean {
    if (flowUiState.webViewSessionResetInFlight.value) {
        return false
    }

    // A renderer retry stays on the same exam route. Survive a cancelled Start or pinning
    // attempt without losing the session's cookies, device ID and IndexedDB.
    if (keepStorageForRendererRetry) {
        recordAction("WEBVIEW_SESSION_KEPT_AFTER_RENDERER_STOP", "-", DiagnosticEventLevel.INFO)
        return true
    }

    // Restart recovery requires the one-time code. Keep the recovered session if
    // preflight is cancelled before the student gets back to a pinned exam.
    if (com.coblax.examlock.persistence.ExamStallLogStore.takeKeepWebViewSession(context, System.currentTimeMillis(), recoveryScope)) {
        recordAction("WEBVIEW_SESSION_KEPT_AFTER_RESTART", "-", DiagnosticEventLevel.INFO)
        onRestartRecoveryAccepted()
        return true
    }

    flowUiState.webViewSessionResetInFlight.value = true
    flowUiState.webViewSessionResetError.value = null
    recordAction("WEBVIEW_SESSION_RESET_STARTED", "strict_all", DiagnosticEventLevel.INFO)

    // Cleared in finally: a reset that threw or was cancelled left this true, and every later
    // Start then returned at the first line above, with no way to retry but a restart.
    val resetResult = try {
        // Pre-warm the OS DNS cache for the exam host before clearing session
        // data. When WebView starts loading the URL, the resolved address will
        // already be in the system DNS cache, avoiding a cold-start DNS lookup
        // that might time out on congested school Wi-Fi networks.
        val examHost = existingWebView?.requestedExamUrl?.let { url ->
            runCatching { java.net.URI(url.trim()).host }.getOrNull()
        }
        if (!examHost.isNullOrBlank()) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { java.net.InetAddress.getByName(examHost) }
            }
        }
        debugMeasureExamStartSuspendWork("prepareCleanExamWebViewSessionForStart") {
            clearExamWebViewSessionData(
                context = context,
                existingWebView = existingWebView,
                lowRamProfile = lowRamProfile,
                onProgress = onResetProgress
            )
        }
    } finally {
        flowUiState.webViewSessionResetInFlight.value = false
    }
    if (resetResult.isSuccess) {
        recordAction("WEBVIEW_SESSION_RESET_SUCCEEDED", "strict_all", DiagnosticEventLevel.INFO)
        onRecoveryStateIdle()
        return true
    }

    val failureDetails = resetResult.exceptionOrNull()?.message ?: "unknown"
    val failureCause = when {
        failureDetails.contains("timeout", ignoreCase = true) ->
            localized(uiLanguage, "Cause: session cleanup timed out.", "Penyebab: pembersihan sesi timeout.")
        failureDetails.contains("memory", ignoreCase = true) || failureDetails.contains("oom", ignoreCase = true) ->
            localized(uiLanguage, "Cause: device is low on memory.", "Penyebab: memori perangkat rendah.")
        failureDetails.contains("webview", ignoreCase = true) ->
            localized(uiLanguage, "Cause: the browser engine is busy or unresponsive.", "Penyebab: mesin browser sedang sibuk atau tidak merespons.")
        else ->
            localized(uiLanguage, "Cause: $failureDetails", "Penyebab: $failureDetails")
    }
    // A browser engine that does not answer right after a WebView update the phone has not
    // been restarted for is the webview_zygote failure: only a real phone restart clears it.
    val restartPhone = failureDetails.contains("webview", ignoreCase = true) &&
        com.coblax.examlock.isWebViewUpdatedSinceBoot(context) == true
    val userMessage = if (restartPhone) {
        localized(
            uiLanguage,
            "The app could not clear the previous WebView session data yet. $failureCause The phone's browser (Android System WebView) was updated and the phone has not been restarted since. Press and hold the power button, choose Restart, then start the exam again. Turning the screen off is not enough.",
            "Aplikasi belum bisa membersihkan data sesi WebView sebelumnya. $failureCause Mesin browser HP (Android System WebView) baru diperbarui dan HP belum dimulai ulang sejak itu. Tekan dan tahan tombol daya, pilih Mulai ulang, lalu mulai ujian lagi. Mematikan layar saja tidak cukup."
        )
    } else {
        localized(
            uiLanguage,
            "The app could not clear the previous WebView session data yet. $failureCause Retry Start Exam Mode. If this keeps happening, close and reopen the app.",
            "Aplikasi belum bisa membersihkan data sesi WebView sebelumnya. $failureCause Coba lagi Mulai Ujian. Jika tetap gagal, tutup lalu buka ulang aplikasi."
        )
    }
    recordAction("WEBVIEW_SESSION_RESET_FAILED", failureDetails, DiagnosticEventLevel.ERROR)
    flowUiState.webViewSessionResetError.value = userMessage
    adminUiState.securityIssueDialogCode.value = null
    adminUiState.securityIssueDialogTitle.value = localized(
        uiLanguage,
        "Unable to Prepare Clean Exam Session",
        "Gagal Menyiapkan Sesi Ujian Bersih"
    )
    adminUiState.securityIssueDialogMessage.value = userMessage
    return false
}
