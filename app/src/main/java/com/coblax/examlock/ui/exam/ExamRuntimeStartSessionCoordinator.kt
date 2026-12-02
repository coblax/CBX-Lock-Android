package com.coblax.examlock.ui.exam

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.MutableState
import com.coblax.examlock.AccessibilityExamGuardStore
import com.coblax.examlock.ActivityLockTaskBridge
import com.coblax.examlock.AdbInspection
import com.coblax.examlock.AppSwitchSuppressionReason
import com.coblax.examlock.DeviceTimeSecurityStatus
import com.coblax.examlock.DeviceCompatibilityProfile
import com.coblax.examlock.DpcRuntimeStatus
import com.coblax.examlock.ExamAlarmSeverity
import com.coblax.examlock.ExamPolicyEngine
import com.coblax.examlock.ExamQrPayload
import com.coblax.examlock.ExamScheduleValidator
import com.coblax.examlock.FakeLocationBypassState
import com.coblax.examlock.GeofenceBypassState
import com.coblax.examlock.GeofenceConfigParseResult
import com.coblax.examlock.GeofenceSecurityStatus
import com.coblax.examlock.LocationPolicySource
import com.coblax.examlock.LocationSpoofSecurityStatus
import com.coblax.examlock.OverlayRiskResult
import com.coblax.examlock.PinningActivationGraceWindowMillis
import com.coblax.examlock.PinningActivationPurpose
import com.coblax.examlock.PinningActivationState
import com.coblax.examlock.RootSecurityStatus
import com.coblax.examlock.ScreenPinningEnforcer
import com.coblax.examlock.ScreenPinningMode
import com.coblax.examlock.ScreenPinningSignals
import com.coblax.examlock.SignatureIntegrityResult
import com.coblax.examlock.SplitLocationSecurityStatus
import com.coblax.examlock.TrustedNetworkTimeCoordinator
import com.coblax.examlock.WebViewCompatibilityStatus
import com.coblax.examlock.evaluateFakeLocationSecurity
import com.coblax.examlock.evaluateGeofenceSecurity
import com.coblax.examlock.evaluateLocationFixQuality
import com.coblax.examlock.i18n.localized
import com.coblax.examlock.isExamGuardAccessibilityAvailable
import com.coblax.examlock.isExamGuardAccessibilityEnabled
import com.coblax.examlock.resolveLockTaskSecurityRequirement
import com.coblax.examlock.model.ExamBatteryStatus
import com.coblax.examlock.model.DiagnosticEventLevel
import com.coblax.examlock.model.NetworkReadinessStatus
import com.coblax.examlock.model.NetworkReadinessUserVerdict
import com.coblax.examlock.runtime.SecurityDetectorCache
import com.coblax.examlock.runtime.getExternalDisplayCount
import com.coblax.examlock.runtime.getVirtualEnvironmentDiagnosticsOnIo
import com.coblax.examlock.runtime.hasFineLocationPermission
import com.coblax.examlock.runtime.hasLocationPermissionForWifi
import com.coblax.examlock.runtime.isInAnySplitMode
import com.coblax.examlock.runtime.isLocationServicesEnabled
import com.coblax.examlock.runtime.readNetworkReadinessStatusWithExamHostProbe
import com.coblax.examlock.runtime.requiresBluetoothExamPermission
import com.coblax.examlock.requiresAppUpdate
import com.coblax.examlock.ui.preparation.PreExamHealthCategory
import com.coblax.examlock.ui.preparation.PreExamHealthCheckInput
import com.coblax.examlock.ui.preparation.buildPreExamHealthSnapshot
import com.coblax.examlock.ui.preparation.preExamHealthStartBlocker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val StartNetworkRecoveryAttempts = 3
private const val StartNetworkRecoveryRetryDelayMillis = 1_000L

internal class ExamRuntimeStartBlockCallbacks(
    val recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    val setSecurityIssueDialogTitle: (String) -> Unit,
    val setSecurityIssueDialogMessage: (String) -> Unit,
    val setSecurityIssueDialogCode: (String?) -> Unit
)

internal fun applyExamRuntimeStartBlockMessage(
    message: StartExamBlockMessage,
    level: DiagnosticEventLevel = DiagnosticEventLevel.WARNING,
    callbacks: ExamRuntimeStartBlockCallbacks
) {
    callbacks.recordAction(message.code, message.details, level)
    callbacks.setSecurityIssueDialogTitle(message.title)
    callbacks.setSecurityIssueDialogMessage(message.message)
    callbacks.setSecurityIssueDialogCode(message.code)
}

internal class ExamRuntimeStartPrecheckCallbacks(
    val recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    val applyVirtualEnvironmentDiagnostics: (com.coblax.examlock.model.VirtualEnvironmentDiagnostics, Boolean) -> Unit,
    val refreshReverseEngineeringStatus: suspend () -> Unit,
    val refreshIntegrityGuard: suspend () -> Unit,
    val refreshScreenPinningDiagnostics: () -> Unit,
    val refreshKeyboardSecurity: (Boolean) -> Unit,
    val refreshBluetoothSecurity: (Boolean) -> Unit,
    val refreshDeviceIntegritySecurity: (Boolean) -> Unit,
    val updateStartExamPreflight: (StartExamPreflightStep, String?) -> Unit,
    val hideStartExamPreflight: () -> Unit,
    val applyStartExamBlockMessage: (StartExamBlockMessage) -> Unit,
    val refreshDeviceTimeSecurity: (String, Boolean) -> DeviceTimeSecurityStatus,
    val applyNetworkReadinessStatus: (String, NetworkReadinessStatus) -> Unit,
    val checkSignatureIntegrity: (Boolean) -> SignatureIntegrityResult,
    val currentGeofenceEventDetails: (String, GeofenceSecurityStatus) -> String,
    val currentFakeLocationEventDetails: (String, LocationSpoofSecurityStatus) -> String,
    val ensureDeviceOwnerLockTaskActive: () -> Boolean,
    val refreshDpcRuntimeStatus: () -> DpcRuntimeStatus,
    val requestBluetoothPermission: () -> Unit,
    val requestLocationPermission: () -> Unit,
    val launchFinalLocationValidation: (Long) -> Unit,
    val debugLogExamStart: (String) -> Unit
)

internal fun shouldRetryStartExamNetworkStatus(status: NetworkReadinessStatus): Boolean {
    return when (status.userFacingVerdict) {
        NetworkReadinessUserVerdict.Offline,
        NetworkReadinessUserVerdict.CaptivePortal,
        NetworkReadinessUserVerdict.AirplaneMode -> true
        NetworkReadinessUserVerdict.Stable,
        NetworkReadinessUserVerdict.Unvalidated,
        NetworkReadinessUserVerdict.DnsFailed,
        NetworkReadinessUserVerdict.Slow,
        NetworkReadinessUserVerdict.VpnActive,
        NetworkReadinessUserVerdict.Unstable -> false
    }
}

internal fun startHealthBlockerStudentMessage(
    uiLanguage: com.coblax.examlock.model.UiLanguage,
    category: PreExamHealthCategory
): String = when (category) {
    PreExamHealthCategory.ScreenPinning -> localized(
        uiLanguage,
        "Screen pinning is not active. Go back to Preparation and turn on Screen Pinning first.",
        "Screen pinning belum aktif. Kembali ke Persiapan dan aktifkan Screen Pinning dulu."
    )
    PreExamHealthCategory.FloatingAppOverlay -> localized(
        uiLanguage,
        "A floating app is covering the screen. Close chat bubbles, floating windows and screen filters, then press Start again.",
        "Ada aplikasi melayang yang menutupi layar. Tutup bubble chat, jendela melayang, dan filter layar, lalu tekan Mulai lagi."
    )
    PreExamHealthCategory.Network -> localized(
        uiLanguage,
        "The network is not ready for the exam. Turn off VPN and check the internet connection.",
        "Jaringan belum siap untuk ujian. Matikan VPN dan periksa koneksi internet."
    )
    PreExamHealthCategory.WebView -> localized(
        uiLanguage,
        "The exam browser (Android System WebView) is not available. Enable or update it in Settings, then reopen CBX Lock.",
        "Browser ujian (Android System WebView) tidak tersedia. Aktifkan atau perbarui di Setelan, lalu buka ulang CBX Lock."
    )
    PreExamHealthCategory.Location -> localized(
        uiLanguage,
        "The location check has not passed. Allow precise location, turn on location, and turn off fake GPS apps.",
        "Pemeriksaan lokasi belum lulus. Izinkan lokasi presisi, nyalakan lokasi, dan matikan aplikasi GPS palsu."
    )
    PreExamHealthCategory.DeviceTime -> localized(
        uiLanguage,
        "The phone clock is not set automatically. Turn on automatic date, time and time zone.",
        "Jam HP belum otomatis. Aktifkan tanggal, waktu, dan zona waktu otomatis."
    )
    PreExamHealthCategory.BatteryPower -> localized(
        uiLanguage,
        "The battery is too low for the exam. Charge the phone, then press Start again.",
        "Baterai terlalu rendah untuk ujian. Isi daya HP, lalu tekan Mulai lagi."
    )
}

internal suspend fun readStartExamNetworkStatusWithRecovery(
    attempts: Int = StartNetworkRecoveryAttempts,
    retryDelayMillis: Long = StartNetworkRecoveryRetryDelayMillis,
    readStatus: suspend () -> NetworkReadinessStatus
): NetworkReadinessStatus {
    var latestStatus = readStatus()
    repeat(attempts.coerceAtLeast(1) - 1) {
        if (!shouldRetryStartExamNetworkStatus(latestStatus)) {
            return latestStatus
        }
        if (retryDelayMillis > 0L) {
            delay(retryDelayMillis)
        }
        latestStatus = readStatus()
    }
    return latestStatus
}

internal suspend fun runExamRuntimeStartPrechecks(
    context: Context,
    uiLanguage: com.coblax.examlock.model.UiLanguage,
    payload: ExamQrPayload,
    lockTaskBridge: ActivityLockTaskBridge,
    screenPinningMode: ScreenPinningMode,
    screenPinningAvailable: Boolean,
    deviceCompatibilityProfile: DeviceCompatibilityProfile,
    overlayRiskResult: OverlayRiskResult,
    webViewCompatibilityStatus: WebViewCompatibilityStatus,
    webViewRecoveryStateName: String,
    batteryStatus: ExamBatteryStatus,
    geofenceConfigParseResult: GeofenceConfigParseResult,
    effectiveLocationPolicySource: LocationPolicySource,
    geofenceBypassState: GeofenceBypassState,
    fakeLocationBypassState: FakeLocationBypassState,
    flowUiState: ExamRuntimeFlowUiState,
    securityUiState: ExamRuntimeSecurityUiState,
    adminUiState: ExamRuntimeAdminUiState,
    accessibilityGuardEnabledState: MutableState<Boolean>,
    bypassScreenPinning: Boolean,
    bypassOverlay: Boolean,
    bypassVpn: Boolean,
    bypassDeviceTime: Boolean,
    bypassKeyboardPolicy: Boolean,
    bypassBluetooth: Boolean,
    bypassAccessibility: Boolean,
    bypassAdb: Boolean,
    bypassVirtualEnvironment: Boolean,
    bypassRoot: Boolean,
    bypassReverseEngineering: Boolean,
    bypassApkIntegrity: Boolean,
    bypassScreenRecorder: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    bypassGeofence: Boolean,
    bypassFakeLocation: Boolean,
    callbacks: ExamRuntimeStartPrecheckCallbacks
) {
    if (flowUiState.webViewSessionResetInFlight.value) {
        return
    }
    fun updatePreflight(step: StartExamPreflightStep, detail: String? = null) {
        // Cancel on the dialog ends the start here, at the next step.
        flowUiState.startExamPreflight.throwIfCancelledByStudent()
        callbacks.updateStartExamPreflight(step, detail)
    }

    fun applyBlock(message: StartExamBlockMessage) {
        flowUiState.startExamPreflight.throwIfCancelledByStudent()
        callbacks.hideStartExamPreflight()
        callbacks.applyStartExamBlockMessage(message)
    }

    val startExamPressedAt = SystemClock.elapsedRealtime()
    flowUiState.webViewSessionResetError.value = null
    try {
        runExamRuntimeStartPrechecksBody(
            context = context,
            uiLanguage = uiLanguage,
            payload = payload,
            lockTaskBridge = lockTaskBridge,
            screenPinningMode = screenPinningMode,
            screenPinningAvailable = screenPinningAvailable,
            deviceCompatibilityProfile = deviceCompatibilityProfile,
            overlayRiskResult = overlayRiskResult,
            webViewCompatibilityStatus = webViewCompatibilityStatus,
            webViewRecoveryStateName = webViewRecoveryStateName,
            batteryStatus = batteryStatus,
            geofenceConfigParseResult = geofenceConfigParseResult,
            effectiveLocationPolicySource = effectiveLocationPolicySource,
            geofenceBypassState = geofenceBypassState,
            fakeLocationBypassState = fakeLocationBypassState,
            flowUiState = flowUiState,
            securityUiState = securityUiState,
            adminUiState = adminUiState,
            accessibilityGuardEnabledState = accessibilityGuardEnabledState,
            bypassScreenPinning = bypassScreenPinning,
            bypassOverlay = bypassOverlay,
            bypassVpn = bypassVpn,
            bypassDeviceTime = bypassDeviceTime,
            bypassKeyboardPolicy = bypassKeyboardPolicy,
            bypassBluetooth = bypassBluetooth,
            bypassAccessibility = bypassAccessibility,
            bypassAdb = bypassAdb,
            bypassVirtualEnvironment = bypassVirtualEnvironment,
            bypassRoot = bypassRoot,
            bypassReverseEngineering = bypassReverseEngineering,
            bypassApkIntegrity = bypassApkIntegrity,
            bypassScreenRecorder = bypassScreenRecorder,
            bypassDisplayMirror = bypassDisplayMirror,
            bypassMultiWindow = bypassMultiWindow,
            bypassGeofence = bypassGeofence,
            bypassFakeLocation = bypassFakeLocation,
            startExamPressedAt = startExamPressedAt,
            { step, detail -> updatePreflight(step, detail) },
            { message -> applyBlock(message) },
            callbacks = callbacks
        )
    } catch (throwable: Throwable) {
        if (throwable is CancellationException) {
            throw throwable
        }
        callbacks.hideStartExamPreflight()
        callbacks.applyStartExamBlockMessage(
            resolveStartExamUnexpectedFailureBlockMessage(
                uiLanguage = uiLanguage,
                phase = "start_prechecks",
                throwable = throwable
            )
        )
    }
}

/**
 * The device time check for Start. A clock change is first checked against network time, so
 * a student who just turned automatic time back on is not refused for the jump that caused.
 */
private suspend fun refreshDeviceTimeConfirmingClockChange(
    context: Context,
    trigger: String,
    emitDiagnosticEvent: Boolean,
    refresh: (String, Boolean) -> DeviceTimeSecurityStatus
): DeviceTimeSecurityStatus {
    val status = refresh(trigger, emitDiagnosticEvent)
    if (!status.clockChangeMayBeAFix) {
        return status
    }
    TrustedNetworkTimeCoordinator.currentNetworkNowMillis(context, forceRefresh = true) ?: return status
    return refresh("_network_confirm", emitDiagnosticEvent)
}

private suspend fun runExamRuntimeStartPrechecksBody(
    context: Context,
    uiLanguage: com.coblax.examlock.model.UiLanguage,
    payload: ExamQrPayload,
    lockTaskBridge: ActivityLockTaskBridge,
    screenPinningMode: ScreenPinningMode,
    screenPinningAvailable: Boolean,
    deviceCompatibilityProfile: DeviceCompatibilityProfile,
    overlayRiskResult: OverlayRiskResult,
    webViewCompatibilityStatus: WebViewCompatibilityStatus,
    webViewRecoveryStateName: String,
    batteryStatus: ExamBatteryStatus,
    geofenceConfigParseResult: GeofenceConfigParseResult,
    effectiveLocationPolicySource: LocationPolicySource,
    geofenceBypassState: GeofenceBypassState,
    fakeLocationBypassState: FakeLocationBypassState,
    flowUiState: ExamRuntimeFlowUiState,
    securityUiState: ExamRuntimeSecurityUiState,
    adminUiState: ExamRuntimeAdminUiState,
    accessibilityGuardEnabledState: MutableState<Boolean>,
    bypassScreenPinning: Boolean,
    bypassOverlay: Boolean,
    bypassVpn: Boolean,
    bypassDeviceTime: Boolean,
    bypassKeyboardPolicy: Boolean,
    bypassBluetooth: Boolean,
    bypassAccessibility: Boolean,
    bypassAdb: Boolean,
    bypassVirtualEnvironment: Boolean,
    bypassRoot: Boolean,
    bypassReverseEngineering: Boolean,
    bypassApkIntegrity: Boolean,
    bypassScreenRecorder: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    bypassGeofence: Boolean,
    bypassFakeLocation: Boolean,
    startExamPressedAt: Long,
    updatePreflight: (StartExamPreflightStep, String?) -> Unit,
    applyBlock: (StartExamBlockMessage) -> Unit,
    callbacks: ExamRuntimeStartPrecheckCallbacks
) {
    val qrBypassDetail = if (payload.securityBypasses.isEmpty()) {
        "-"
    } else {
        "qr_bypass=" + payload.securityBypasses.joinToString(",") { it.key }
    }
    callbacks.recordAction("START_EXAM_PRESSED", qrBypassDetail, DiagnosticEventLevel.INFO)
    if (payload.requiresAppUpdate()) {
        val required = payload.minAppVersionName.ifBlank { payload.minAppVersionCode.toString() }
        applyBlock(
            StartExamBlockMessage(
                code = "START_EXAM_BLOCKED_APP_UPDATE_REQUIRED",
                details = "required_code=${payload.minAppVersionCode} | required=$required | " +
                    "installed_code=${com.coblax.examlock.BuildConfig.VERSION_CODE} | " +
                    "installed=${com.coblax.examlock.BuildConfig.VERSION_NAME}",
                title = localized(uiLanguage, "Update CBX Lock", "Perbarui CBX Lock"),
                message = localized(
                    uiLanguage,
                    "This exam needs CBX Lock v$required or newer. Installed: v${com.coblax.examlock.BuildConfig.VERSION_NAME}. Download the latest version, install it, then scan the QR again.",
                    "Ujian ini memerlukan CBX Lock v$required atau lebih baru. Terpasang: v${com.coblax.examlock.BuildConfig.VERSION_NAME}. Unduh versi terbaru, pasang, lalu scan QR lagi."
                )
            )
        )
        return
    }
    updatePreflight(StartExamPreflightStep.TamperAndIntegrity, null)
    val startVirtualEnvironmentDiagnostics = getVirtualEnvironmentDiagnosticsOnIo(
        context = context,
        forceRefresh = true
    )
    callbacks.applyVirtualEnvironmentDiagnostics(startVirtualEnvironmentDiagnostics, false)
    debugMeasureExamStartSuspendWork("startExamSession:tampers") {
        callbacks.refreshReverseEngineeringStatus()
        callbacks.refreshIntegrityGuard()
    }
    val reverseEngineeringDetected = securityUiState.tamperDetected.value
    val apkIntegrityDetected = securityUiState.integrityTamperDetected.value
    val tamperBlock = resolveStartExamTamperBlockMessage(
        uiLanguage = uiLanguage,
        reverseEngineeringDetected = reverseEngineeringDetected,
        reverseEngineeringSummary = securityUiState.tamperSummary.value,
        reverseEngineeringBypassActive = bypassReverseEngineering,
        apkIntegrityDetected = apkIntegrityDetected,
        apkIntegritySummary = securityUiState.integritySummary.value,
        apkIntegrityBypassActive = bypassApkIntegrity
    )
    if (tamperBlock != null) {
        applyBlock(tamperBlock)
        return
    }
    if (reverseEngineeringDetected && bypassReverseEngineering) {
        callbacks.recordAction(
            "REVERSE_ENGINEERING_BYPASS_ACTIVE",
            securityUiState.tamperSummary.value.ifBlank { "-" },
            DiagnosticEventLevel.SECURITY
        )
    }
    if (apkIntegrityDetected && bypassApkIntegrity) {
        callbacks.recordAction(
            "APK_INTEGRITY_BYPASS_ACTIVE",
            securityUiState.integritySummary.value.ifBlank { "-" },
            DiagnosticEventLevel.SECURITY
        )
    }
    if ((reverseEngineeringDetected && bypassReverseEngineering) ||
        (apkIntegrityDetected && bypassApkIntegrity)
    ) {
        callbacks.recordAction(
            "START_EXAM_TAMPER_BYPASSED",
            "reverse_detected=$reverseEngineeringDetected reverse_bypass=$bypassReverseEngineering | " +
                "apk_integrity_detected=$apkIntegrityDetected apk_integrity_bypass=$bypassApkIntegrity",
            DiagnosticEventLevel.SECURITY
        )
    }

    updatePreflight(StartExamPreflightStep.DeviceSecurity, null)
    callbacks.refreshScreenPinningDiagnostics()
    var startDpcRuntimeStatus = callbacks.refreshDpcRuntimeStatus()
    var managedLockTaskRequired = startDpcRuntimeStatus.deviceOwner
    var lockTaskRequirement = resolveLockTaskSecurityRequirement(managedLockTaskRequired)
    if (screenPinningMode == ScreenPinningMode.Enforced && !lockTaskBridge.satisfies(lockTaskRequirement)) {
        callbacks.ensureDeviceOwnerLockTaskActive()
        startDpcRuntimeStatus = callbacks.refreshDpcRuntimeStatus()
        managedLockTaskRequired = managedLockTaskRequired || startDpcRuntimeStatus.deviceOwner
        lockTaskRequirement = resolveLockTaskSecurityRequirement(managedLockTaskRequired)
    }
    val latestAccessibilityGuardAvailable = isExamGuardAccessibilityAvailable(context)
    val latestAccessibilityGuardEnabled = isExamGuardAccessibilityEnabled(context)
    accessibilityGuardEnabledState.value = latestAccessibilityGuardEnabled
    val screenPinningBlock = resolveStartExamScreenPinningBlockMessage(
        uiLanguage = uiLanguage,
        screenPinningMode = screenPinningMode,
        screenPinningAvailable = screenPinningAvailable,
        lockTaskState = lockTaskBridge.state(),
        lockTaskRequirement = lockTaskRequirement,
        accessibilityGuardAvailable = latestAccessibilityGuardAvailable,
        accessibilityGuardEnabled = latestAccessibilityGuardEnabled
    )
    if (screenPinningBlock != null) {
        applyBlock(screenPinningBlock)
        return
    } else if (
        screenPinningMode == ScreenPinningMode.Enforced &&
        !screenPinningAvailable &&
        latestAccessibilityGuardEnabled
    ) {
        callbacks.recordAction(
            "ACCESSIBILITY_GUARD_ENABLED_REQUIRED",
            "screen_pinning_available=false | accessibility_guard_enabled=true",
            DiagnosticEventLevel.INFO
        )
    }

    debugMeasureExamStartWork("startExamSession:device_prechecks") {
        callbacks.refreshScreenPinningDiagnostics()
        if (screenPinningMode == ScreenPinningMode.Enforced && !lockTaskBridge.satisfies(lockTaskRequirement)) {
            callbacks.ensureDeviceOwnerLockTaskActive()
            startDpcRuntimeStatus = callbacks.refreshDpcRuntimeStatus()
            managedLockTaskRequired = managedLockTaskRequired || startDpcRuntimeStatus.deviceOwner
            lockTaskRequirement = resolveLockTaskSecurityRequirement(managedLockTaskRequired)
        }
        accessibilityGuardEnabledState.value = isExamGuardAccessibilityEnabled(context)
        callbacks.refreshKeyboardSecurity(false)
        callbacks.refreshBluetoothSecurity(false)
        callbacks.refreshDeviceIntegritySecurity(false)
    }
    val devicePrecheckScreenPinningBlock = resolveStartExamScreenPinningBlockMessage(
        uiLanguage = uiLanguage,
        screenPinningMode = screenPinningMode,
        screenPinningAvailable = screenPinningAvailable,
        lockTaskState = lockTaskBridge.state(),
        lockTaskRequirement = lockTaskRequirement,
        accessibilityGuardAvailable = isExamGuardAccessibilityAvailable(context),
        accessibilityGuardEnabled = accessibilityGuardEnabledState.value,
        phaseSuffix = "phase=device_prechecks"
    )
    if (devicePrecheckScreenPinningBlock != null) {
        applyBlock(devicePrecheckScreenPinningBlock)
        return
    }

    updatePreflight(StartExamPreflightStep.DeviceTime, null)
    val startDeviceTimeStatus = refreshDeviceTimeConfirmingClockChange(
        context = context,
        trigger = "start_exam_precheck",
        emitDiagnosticEvent = true,
        refresh = callbacks.refreshDeviceTimeSecurity
    )
    val startDeviceTimeBlock = resolveStartExamDeviceTimeBlockMessage(
        uiLanguage = uiLanguage,
        trigger = "start_exam_precheck",
        status = startDeviceTimeStatus
    )
    if (startDeviceTimeBlock != null) {
        applyBlock(startDeviceTimeBlock)
        return
    }

    updatePreflight(
        StartExamPreflightStep.NetworkDns,
        localized(uiLanguage, "Checking global DNS and the exam host DNS.", "Cek DNS global dan DNS host ujian.")
    )
    val startNetworkStatus = readStartExamNetworkStatusWithRecovery {
        readNetworkReadinessStatusWithExamHostProbe(context, payload.examUrl)
    }
    callbacks.applyNetworkReadinessStatus("start_exam_precheck", startNetworkStatus)
    if (!bypassVpn) {
        val startVpnBlock = resolveStartExamVpnBlockMessage(
            uiLanguage = uiLanguage,
            status = startNetworkStatus
        )
        if (startVpnBlock != null) {
            applyBlock(startVpnBlock)
            return
        }
    }
    resolveStartExamNetworkReachabilityBlockMessage(
        uiLanguage = uiLanguage,
        status = startNetworkStatus
    )?.let { networkBlock ->
        applyBlock(networkBlock)
        return
    }
    updatePreflight(StartExamPreflightStep.ServerProbe, null)
    val startServerProbe = probeExamServerFooterStatus(payload.examUrl)
    callbacks.recordAction(
        startServerProbe.eventCode,
        buildExamServerProbeDetails(
            trigger = "start_exam_precheck",
            host = startServerProbe.host,
            method = startServerProbe.method,
            code = startServerProbe.code,
            latencyMs = startServerProbe.latencyMs,
            reason = startServerProbe.reason
        ),
        startServerProbe.eventLevel
    )
    resolveStartExamLocalServerOverMobileDataBlockMessage(
        uiLanguage = uiLanguage,
        examUrl = payload.examUrl,
        status = startNetworkStatus,
        serverProbe = startServerProbe
    )?.let { localServerBlock ->
        applyBlock(localServerBlock)
        return
    }
    resolveStartExamServerProbeBlockMessage(
        uiLanguage = uiLanguage,
        result = startServerProbe
    )?.let { serverBlock ->
        applyBlock(serverBlock)
        return
    }
    startDpcRuntimeStatus = callbacks.refreshDpcRuntimeStatus()
    managedLockTaskRequired = managedLockTaskRequired || startDpcRuntimeStatus.deviceOwner
    lockTaskRequirement = resolveLockTaskSecurityRequirement(managedLockTaskRequired)

    updatePreflight(StartExamPreflightStep.HealthSnapshot, null)
    val startHealthSnapshot = buildPreExamHealthSnapshot(
        PreExamHealthCheckInput(
            compatibilityProfile = deviceCompatibilityProfile,
            screenPinningAvailable = screenPinningAvailable,
            screenPinningActive = lockTaskBridge.active(),
            lockTaskState = lockTaskBridge.state(),
            screenPinningBypassed = bypassScreenPinning,
            accessibilityGuardAvailable = isExamGuardAccessibilityAvailable(context),
            accessibilityGuardEnabled = accessibilityGuardEnabledState.value,
            overlayRiskResult = overlayRiskResult,
            overlayBypassed = bypassOverlay,
            networkReadinessStatus = startNetworkStatus,
            vpnBypassed = bypassVpn,
            webViewCompatibilityStatus = webViewCompatibilityStatus,
            webViewRecoveryState = webViewRecoveryStateName,
            webViewSessionResetInFlight = flowUiState.webViewSessionResetInFlight.value,
            webViewSessionResetError = flowUiState.webViewSessionResetError.value,
            geofenceRuntimeStatus = buildExamRuntimeGeofenceStatus(
                geofenceStatus = securityUiState.geofenceSecurityStatus.value,
                policySource = effectiveLocationPolicySource,
                violationCount = flowUiState.geofenceViolationCount.intValue,
                lastTrigger = flowUiState.lastGeofenceTrigger.value,
                lastDetectedAt = flowUiState.lastGeofenceAt.value,
                lastContext = flowUiState.lastGeofenceContext.value
            ),
            geofenceBypassed = bypassGeofence,
            fakeLocationRuntimeStatus = buildExamRuntimeFakeLocationStatus(
                fakeLocationStatus = securityUiState.fakeLocationSecurityStatus.value,
                violationCount = flowUiState.fakeLocationViolationCount.intValue,
                lastTrigger = flowUiState.lastFakeLocationTrigger.value,
                lastDetectedAt = flowUiState.lastFakeLocationAt.value,
                lastContext = flowUiState.lastFakeLocationContext.value
            ),
            fakeLocationBypassed = bypassFakeLocation,
            deviceTimeSecurityStatus = startDeviceTimeStatus,
            deviceTimeBypassed = bypassDeviceTime,
            batteryStatus = batteryStatus,
            dpcRuntimeStatus = startDpcRuntimeStatus,
            generatedAtElapsedMs = SystemClock.elapsedRealtime()
        )
    )
    val healthBlocker = preExamHealthStartBlocker(startHealthSnapshot)
    if (healthBlocker != null) {
        callbacks.recordAction(
            ExamRuntimeHardeningDiagnostics.StartExamBlockedHealthCheck,
            "category=${healthBlocker.category.name} | verdict=${healthBlocker.verdict.name} | detail=${healthBlocker.detail}",
            DiagnosticEventLevel.WARNING
        )
        adminUiState.securityIssueDialogCode.value = null
        adminUiState.securityIssueDialogTitle.value = localized(
            uiLanguage,
            "Pre-Exam Health Check",
            "Health Check Sebelum Ujian"
        )
        adminUiState.securityIssueDialogMessage.value = buildString {
            // Health items are written in English for admins; the student gets the category
            // and what to do in their language, with the admin text kept below it.
            append(startHealthBlockerStudentMessage(uiLanguage, healthBlocker.category))
            append("\n\n")
            append(localized(uiLanguage, "Technical detail: ", "Detail teknis: "))
            append(healthBlocker.title)
            append(" - ")
            append(healthBlocker.detail)
        }
        callbacks.hideStartExamPreflight()
        return
    }

    updatePreflight(StartExamPreflightStep.StaticSecurity, null)
    val signatureResult = debugMeasureExamStartWork("startExamSession:signature_check") {
        callbacks.checkSignatureIntegrity(!bypassApkIntegrity)
    }
    if (ExamPolicyEngine.shouldBlock(signatureResult) && !bypassApkIntegrity) {
        callbacks.recordAction(
            "START_EXAM_BLOCKED_SIGNATURE",
            signatureResult.reason,
            DiagnosticEventLevel.WARNING
        )
        callbacks.hideStartExamPreflight()
        return
    }
    if (ExamPolicyEngine.shouldBlock(signatureResult) && bypassApkIntegrity) {
        callbacks.recordAction(
            "APK_INTEGRITY_BYPASS_ACTIVE",
            "signature=${signatureResult.reason}",
            DiagnosticEventLevel.SECURITY
        )
    }

    val builtInKeyboardNeeded = !bypassKeyboardPolicy && !flowUiState.lastKeyboardAllowed.value
    val bluetoothPermissionReady =
        securityUiState.bluetoothPermissionGranted.value || !requiresBluetoothExamPermission()
    flowUiState.useBuiltInExamKeyboard.value = builtInKeyboardNeeded
    // Shown only once the page reports a focused text field (ExamKeyboardBridge); it used
    // to come up with the exam, over a page nobody had tapped yet.
    flowUiState.showBuiltInExamKeyboard.value = false
    flowUiState.builtInKeyboardShiftEnabled.value = false

    if (!bypassBluetooth) {
        if (!bluetoothPermissionReady) {
            updatePreflight(StartExamPreflightStep.DeviceSecurity, null)
            callbacks.hideStartExamPreflight()
            callbacks.requestBluetoothPermission()
            return
        }
        if (securityUiState.bluetoothEnabled.value) {
            securityUiState.showBluetoothViolationDialog.value = true
            callbacks.hideStartExamPreflight()
            return
        }
    }

    val staticSecurityBlock = resolveStartExamStaticSecurityBlockMessage(
        uiLanguage = uiLanguage,
        bypassAccessibility = bypassAccessibility,
        accessibilityServiceEnabled = securityUiState.accessibilityServiceEnabled.value,
        bypassAdb = bypassAdb,
        developerOptionsEnabled = securityUiState.developerOptionsEnabled.value,
        bypassVirtualEnvironment = bypassVirtualEnvironment,
        virtualEnvironmentDetected = securityUiState.virtualEnvironmentDetected.value,
        adbEnabled = securityUiState.adbEnabled.value,
        wirelessAdbEnabled = securityUiState.wirelessAdbEnabled.value,
        bypassRoot = bypassRoot,
        rootSecurityStatus = securityUiState.rootSecurityStatus.value,
        bypassScreenRecorder = bypassScreenRecorder,
        screenRecorderPackages = SecurityDetectorCache.readScreenRecorderPackages(
            context = context,
            forceRefresh = true
        ),
        bypassDisplayMirror = bypassDisplayMirror,
        externalDisplayDetected = getExternalDisplayCount(context) > 0,
        bypassMultiWindow = bypassMultiWindow,
        multiWindowDetected = isInAnySplitMode(context)
    )
    if (staticSecurityBlock != null) {
        applyBlock(staticSecurityBlock)
        return
    }

    securityUiState.overlayGuardPermissionGranted.value =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    securityUiState.overlayAppsDetected.value = emptyList()
    securityUiState.showOverlayAppViolationDialog.value = false

    val geofenceEnabled = geofenceConfigParseResult.enabled
    if (geofenceEnabled && !bypassGeofence && geofenceConfigParseResult.config == null) {
        val status = evaluateGeofenceSecurity(
            configResult = geofenceConfigParseResult,
            permissionGranted = hasLocationPermissionForWifi(context),
            preciseLocationGranted = hasFineLocationPermission(context),
            locationServicesEnabled = isLocationServicesEnabled(context),
            locationSnapshot = null,
            bypassState = geofenceBypassState
        )
        securityUiState.geofenceSecurityStatus.value = status
        securityUiState.geofenceEvaluation.value = status.geofenceEvaluation
        applyBlock(
            resolveStartExamGeofenceConfigBlockMessage(
                uiLanguage = uiLanguage,
                details = callbacks.currentGeofenceEventDetails("start_exam", status)
            )
        )
        return
    }

    val preciseLocationGranted = hasFineLocationPermission(context)
    // Location is only asked for when a geofence is enforced. Anti fake-location guards that
    // geofence, so without one there is no position to check and nothing to ask the student.
    val preciseLocationRequiredForStart = geofenceEnabled && !bypassGeofence
    if (preciseLocationRequiredForStart && !preciseLocationGranted) {
        updatePreflight(StartExamPreflightStep.LocationPermission, null)
        flowUiState.pendingStartExamAfterLocationPermission.value = true
        flowUiState.geofencePermissionRequestInFlight.value = true
        callbacks.recordAction(
            "LOCATION_PERMISSION_REQUESTED",
            "trigger=start_exam",
            DiagnosticEventLevel.WARNING
        )
        callbacks.hideStartExamPreflight()
        callbacks.requestLocationPermission()
        callbacks.debugLogExamStart(
            "startExamSession waiting for location permission after ${SystemClock.elapsedRealtime() - startExamPressedAt} ms"
        )
        return
    }

    if (!bypassGeofence && geofenceEnabled && !isLocationServicesEnabled(context)) {
        val status = evaluateGeofenceSecurity(
            configResult = geofenceConfigParseResult,
            permissionGranted = true,
            preciseLocationGranted = true,
            locationServicesEnabled = false,
            locationSnapshot = null,
            bypassState = geofenceBypassState
        )
        securityUiState.geofenceSecurityStatus.value = status
        securityUiState.geofenceEvaluation.value = status.geofenceEvaluation
        applyBlock(
            resolveStartExamGeofenceLocationDisabledBlockMessage(
                uiLanguage = uiLanguage,
                details = callbacks.currentGeofenceEventDetails("start_exam", status)
            )
        )
        return
    }

    if (preciseLocationRequiredForStart && !bypassFakeLocation && !isLocationServicesEnabled(context)) {
        val status = evaluateFakeLocationSecurity(
            monitoringEnabled = true,
            permissionGranted = hasLocationPermissionForWifi(context),
            locationServicesEnabled = false,
            locationSnapshot = null,
            fixQualityStatus = evaluateLocationFixQuality(null),
            developerOptionsEnabled = securityUiState.developerOptionsEnabled.value,
            suspiciousFakeLocationPackages =
                SecurityDetectorCache.readSuspiciousFakeLocationPackages(
                    context = context,
                    forceRefresh = true
                ),
            bypassState = fakeLocationBypassState
        )
        securityUiState.fakeLocationSecurityStatus.value = status
        applyBlock(
            resolveStartExamFakeLocationServicesDisabledBlockMessage(
                uiLanguage = uiLanguage,
                details = callbacks.currentFakeLocationEventDetails("start_exam", status)
            )
        )
        return
    }

    if (preciseLocationRequiredForStart) {
        updatePreflight(StartExamPreflightStep.LocationValidation, null)
    }
    callbacks.launchFinalLocationValidation(startExamPressedAt)
}

internal class ExamRuntimeCompleteStartCallbacks(
    val setAccessibilityGuardFallbackActive: (Boolean) -> Unit,
    val setAccessibilityGuardLastReason: (String?) -> Unit,
    val setAccessibilityGuardLastForeignPackage: (String?) -> Unit,
    val setAccessibilityGuardLastEventType: (String?) -> Unit,
    val setAccessibilityGuardLastDetectedAt: (String?) -> Unit,
    val setAccessibilityGuardAlarmSeverity: (String) -> Unit,
    val setForcedExitViolationCount: (Int) -> Unit,
    val setPendingForcedExitViolation: (Boolean) -> Unit,
    val setShowForcedExitAlarm: (Boolean) -> Unit,
    val setLockTaskStateBeforePinningRequest: (String) -> Unit,
    val setLockTaskStateAfterPinningRequest: (String) -> Unit,
    val setScreenPinningRequestOutcome: (String) -> Unit,
    val setScreenPinningDialogLikelyShown: (Boolean) -> Unit,
    val setScreenPinningUserActionInference: (String) -> Unit,
    val setScreenPinningActivationDurationMs: (Long?) -> Unit,
    val setExamSessionCancelledByPinningFailure: (Boolean) -> Unit,
    val setLockTaskRequestPending: (Boolean) -> Unit,
    val setPinningActivationState: (PinningActivationState) -> Unit,
    val setPinningActivationStartedAtElapsedMs: (Long?) -> Unit,
    val setPinningSuppressedTransitionCount: (Int) -> Unit,
    val setScreenPinningMessage: (String?) -> Unit,
    val setWebViewErrorMessage: (String?) -> Unit,
    val setExitOnSecurityIssueDialogDismiss: (Boolean) -> Unit,
    val resetPreparationSecurityEpisodes: () -> Unit,
    val prepareCleanExamWebViewSessionForStart: suspend () -> Boolean,
    val armExamRuntimeMonitoring: (String) -> Unit,
    val finalizeExamSessionStart: (Boolean) -> Unit,
    val ensureDeviceOwnerLockTaskActive: () -> Boolean,
    val refreshDpcRuntimeStatus: () -> DpcRuntimeStatus,
    val clearAppSwitchSuppression: () -> Unit,
    val setAppSwitchSuppression: (AppSwitchSuppressionReason) -> Unit,
    val hideStartExamPreflight: () -> Unit,
    val applyStartExamBlockMessage: (StartExamBlockMessage) -> Unit,
    val recordAction: (String, String, DiagnosticEventLevel) -> Unit
)

internal fun completeExamRuntimeStartAfterPrechecks(
    context: Context,
    lockTaskBridge: ActivityLockTaskBridge,
    coroutineScope: CoroutineScope,
    uiLanguage: com.coblax.examlock.model.UiLanguage,
    isIndonesian: Boolean,
    screenPinningMode: ScreenPinningMode,
    screenPinningAvailable: Boolean,
    accessibilityGuardEnabled: Boolean,
    lockTaskRequestPending: Boolean,
    geofenceStartValidationInFlight: Boolean,
    webViewSessionResetInFlight: Boolean,
    examGuardArmed: Boolean,
    deviceCompatibilityProfile: com.coblax.examlock.DeviceCompatibilityProfile,
    callbacks: ExamRuntimeCompleteStartCallbacks
) {
    val launchExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e(
            ExamRuntimeHardeningLogTag,
            "StartSessionCoordinator uncaught coroutine exception: ${throwable.javaClass.simpleName}",
            throwable
        )
    }
    if (lockTaskRequestPending || geofenceStartValidationInFlight || webViewSessionResetInFlight) {
        return
    }

    if (
        screenPinningMode == ScreenPinningMode.Enforced &&
        !screenPinningAvailable &&
        accessibilityGuardEnabled
    ) {
        launchAccessibilityGuardFallbackExamStart(
            context = context,
            lockTaskBridge = lockTaskBridge,
            coroutineScope = coroutineScope,
            examGuardArmed = examGuardArmed,
            updateFallbackUiState = { beforeState ->
                callbacks.setAccessibilityGuardFallbackActive(true)
                callbacks.setAccessibilityGuardLastReason(null)
                callbacks.setAccessibilityGuardLastForeignPackage(null)
                callbacks.setAccessibilityGuardLastEventType(null)
                callbacks.setAccessibilityGuardLastDetectedAt(null)
                callbacks.setAccessibilityGuardAlarmSeverity(ExamAlarmSeverity.Warning.name)
                callbacks.setForcedExitViolationCount(0)
                callbacks.setPendingForcedExitViolation(false)
                callbacks.setShowForcedExitAlarm(false)
                callbacks.setLockTaskStateBeforePinningRequest(beforeState)
                callbacks.setLockTaskStateAfterPinningRequest(beforeState)
                callbacks.setScreenPinningRequestOutcome("Accessibility guard fallback")
                callbacks.setScreenPinningDialogLikelyShown(false)
                callbacks.setScreenPinningUserActionInference("Tidak diminta; Accessibility Exam Guard aktif")
                callbacks.setScreenPinningActivationDurationMs(0L)
                callbacks.setExamSessionCancelledByPinningFailure(false)
                callbacks.setLockTaskRequestPending(false)
                callbacks.setPinningActivationState(PinningActivationState.ActiveConfirmed)
                callbacks.setPinningActivationStartedAtElapsedMs(null)
                callbacks.setPinningSuppressedTransitionCount(0)
                callbacks.setScreenPinningMessage(null)
                callbacks.setWebViewErrorMessage(null)
                callbacks.setExitOnSecurityIssueDialogDismiss(false)
            },
            recordAction = { code, details, level -> callbacks.recordAction(code, details, level) },
            clearAppSwitchSuppression = callbacks.clearAppSwitchSuppression,
            resetPreparationSecurityEpisodes = callbacks.resetPreparationSecurityEpisodes,
            prepareCleanExamWebViewSessionForStart = callbacks.prepareCleanExamWebViewSessionForStart,
            armExamRuntimeMonitoring = callbacks.armExamRuntimeMonitoring,
            finalizeExamSessionStart = callbacks.finalizeExamSessionStart,
            onCleanSessionFailed = {
                callbacks.setAccessibilityGuardFallbackActive(false)
                callbacks.hideStartExamPreflight()
            },
            onStartFailed = { throwable ->
                callbacks.setAccessibilityGuardFallbackActive(false)
                callbacks.hideStartExamPreflight()
                callbacks.applyStartExamBlockMessage(
                    resolveStartExamUnexpectedFailureBlockMessage(
                        uiLanguage = uiLanguage,
                        phase = "accessibility_guard_fallback",
                        throwable = throwable
                    )
                )
            },
            exceptionHandler = launchExceptionHandler
        )
        return
    }

    AccessibilityExamGuardStore.disarm(context)
    callbacks.setAccessibilityGuardFallbackActive(false)

    if (screenPinningMode == ScreenPinningMode.Bypassed) {
        val bypassState = ScreenPinningEnforcer.launchState(screenPinningMode, lockTaskBridge)
        callbacks.recordAction(bypassState.eventCode, bypassState.eventDetails, DiagnosticEventLevel.INFO)
        callbacks.setLockTaskStateBeforePinningRequest(bypassState.beforeState)
        callbacks.setLockTaskStateAfterPinningRequest(bypassState.afterState)
        callbacks.setScreenPinningRequestOutcome(bypassState.outcome)
        callbacks.setScreenPinningDialogLikelyShown(bypassState.dialogLikelyShown)
        callbacks.setScreenPinningUserActionInference(bypassState.userActionInference)
        callbacks.setScreenPinningActivationDurationMs(bypassState.activationDurationMs)
        callbacks.setExamSessionCancelledByPinningFailure(false)
        callbacks.setLockTaskRequestPending(false)
        callbacks.setPinningActivationState(PinningActivationState.Idle)
        callbacks.setPinningActivationStartedAtElapsedMs(null)
        callbacks.setPinningSuppressedTransitionCount(0)
        callbacks.clearAppSwitchSuppression()
        callbacks.setScreenPinningMessage(null)
        callbacks.setWebViewErrorMessage(null)
        callbacks.setExitOnSecurityIssueDialogDismiss(false)
        callbacks.resetPreparationSecurityEpisodes()
        coroutineScope.launch(launchExceptionHandler) {
            try {
                if (!callbacks.prepareCleanExamWebViewSessionForStart()) {
                    return@launch
                }
                if (!examGuardArmed) {
                    callbacks.armExamRuntimeMonitoring("start_exam_pressed")
                }
                callbacks.finalizeExamSessionStart(false)
            } catch (throwable: Throwable) {
                if (throwable is CancellationException) {
                    throw throwable
                }
                callbacks.hideStartExamPreflight()
                callbacks.applyStartExamBlockMessage(
                    resolveStartExamUnexpectedFailureBlockMessage(
                        uiLanguage = uiLanguage,
                        phase = "screen_pinning_bypassed_start",
                        throwable = throwable
                    )
                )
            }
        }
        return
    }

    var dpcStatus = callbacks.refreshDpcRuntimeStatus()
    var managedLockTaskRequired = dpcStatus.deviceOwner
    var lockTaskRequirement = resolveLockTaskSecurityRequirement(managedLockTaskRequired)
    if (screenPinningMode == ScreenPinningMode.Enforced && !lockTaskBridge.satisfies(lockTaskRequirement)) {
        callbacks.ensureDeviceOwnerLockTaskActive()
        dpcStatus = callbacks.refreshDpcRuntimeStatus()
        managedLockTaskRequired = managedLockTaskRequired || dpcStatus.deviceOwner
        lockTaskRequirement = resolveLockTaskSecurityRequirement(managedLockTaskRequired)
    }

    if (lockTaskBridge.satisfies(lockTaskRequirement)) {
        val activeState = lockTaskBridge.stateLabel()
        callbacks.setLockTaskStateBeforePinningRequest(activeState)
        callbacks.setLockTaskStateAfterPinningRequest(activeState)
        callbacks.setScreenPinningRequestOutcome(ScreenPinningSignals.successOutcome())
        callbacks.setScreenPinningDialogLikelyShown(false)
        callbacks.setScreenPinningUserActionInference("Sudah aktif; request pinning dilewati")
        callbacks.setScreenPinningActivationDurationMs(0L)
        callbacks.setExamSessionCancelledByPinningFailure(false)
        callbacks.setLockTaskRequestPending(false)
        callbacks.setPinningActivationState(PinningActivationState.ActiveConfirmed)
        callbacks.setPinningActivationStartedAtElapsedMs(null)
        callbacks.setPinningSuppressedTransitionCount(0)
        callbacks.clearAppSwitchSuppression()
        callbacks.setScreenPinningMessage(null)
        callbacks.setWebViewErrorMessage(null)
        callbacks.setExitOnSecurityIssueDialogDismiss(false)
        callbacks.recordAction(
            ScreenPinningSignals.eventActive(),
            "already_active_before_request | state=$activeState",
            DiagnosticEventLevel.INFO
        )
        callbacks.recordAction(
            ExamRuntimeHardeningDiagnostics.ScreenPinningAlreadyActive,
            "state=$activeState | request_pending=false",
            DiagnosticEventLevel.INFO
        )
        callbacks.recordAction(
            ExamRuntimeHardeningDiagnostics.ScreenPinningRequestSkippedAlreadyActive,
            "state=$activeState | policy_skip_if_active=${deviceCompatibilityProfile.skipScreenPinningRequestWhenAlreadyActive}",
            DiagnosticEventLevel.INFO
        )
        callbacks.recordAction(
            ExamRuntimeHardeningDiagnostics.PinningActiveConfirmed,
            "already_active_before_request=true | state=$activeState | duration_ms=0",
            DiagnosticEventLevel.INFO
        )
        callbacks.resetPreparationSecurityEpisodes()
        if (!examGuardArmed) {
            callbacks.armExamRuntimeMonitoring("start_exam_pressed_pinning_already_active")
        }
        lockTaskBridge.engage(allowLockTask = false)
        coroutineScope.launch(launchExceptionHandler) {
            try {
                if (!callbacks.prepareCleanExamWebViewSessionForStart()) {
                    return@launch
                }
                callbacks.finalizeExamSessionStart(true)
            } catch (throwable: Throwable) {
                if (throwable is CancellationException) {
                    throw throwable
                }
                callbacks.hideStartExamPreflight()
                callbacks.applyStartExamBlockMessage(
                    resolveStartExamUnexpectedFailureBlockMessage(
                        uiLanguage = uiLanguage,
                        phase = "screen_pinning_active_start",
                        throwable = throwable
                    )
                )
            }
        }
        return
    }

    if (screenPinningMode == ScreenPinningMode.Enforced && screenPinningAvailable) {
        callbacks.hideStartExamPreflight()
        callbacks.applyStartExamBlockMessage(
            resolveStartExamScreenPinningBlockMessage(
                uiLanguage = uiLanguage,
                screenPinningMode = screenPinningMode,
                screenPinningAvailable = screenPinningAvailable,
                lockTaskState = lockTaskBridge.state(),
                lockTaskRequirement = lockTaskRequirement,
                accessibilityGuardAvailable = isExamGuardAccessibilityAvailable(context),
                accessibilityGuardEnabled = accessibilityGuardEnabled,
                phaseSuffix = "phase=final_precheck"
            ) ?: StartExamBlockMessage(
                code = ExamRuntimeHardeningDiagnostics.StartExamBlockedScreenPinningInactive,
                details = "screen_pinning_available=true | lock_task_active=false | bypass=false | phase=final_precheck",
                title = localized(uiLanguage, "Start Screen Pinning First", "Start Screen Pinning Dulu"),
                message = localized(
                    uiLanguage,
                    "Start Screen Pinning first from Preparation, confirm the Android dialog, then press Start Exam.",
                    "Jalankan Start Screen Pinning dulu dari Preparation, konfirmasi dialog Android, lalu tekan Mulai Ujian."
                )
            )
        )
        return
    }

    if (!examGuardArmed) {
        callbacks.armExamRuntimeMonitoring("start_exam_pressed")
    }

    val requestState = ScreenPinningEnforcer.launchState(screenPinningMode, lockTaskBridge)
    callbacks.setLockTaskStateBeforePinningRequest(requestState.beforeState)
    callbacks.setLockTaskStateAfterPinningRequest(requestState.afterState)
    callbacks.setScreenPinningRequestOutcome(requestState.outcome)
    callbacks.setScreenPinningDialogLikelyShown(requestState.dialogLikelyShown)
    callbacks.setScreenPinningUserActionInference(requestState.userActionInference)
    callbacks.setScreenPinningActivationDurationMs(requestState.activationDurationMs)
    callbacks.setExamSessionCancelledByPinningFailure(false)
    callbacks.setLockTaskRequestPending(true)
    callbacks.setPinningActivationState(PinningActivationState.Requested)
    callbacks.setPinningActivationStartedAtElapsedMs(SystemClock.elapsedRealtime())
    callbacks.setPinningSuppressedTransitionCount(0)
    callbacks.recordAction(requestState.eventCode, requestState.eventDetails, DiagnosticEventLevel.INFO)
    callbacks.recordAction(
        ExamRuntimeHardeningDiagnostics.PinningStartRequested,
        "before=${requestState.beforeState} | state=${requestState.afterState} | grace_ms=$PinningActivationGraceWindowMillis",
        DiagnosticEventLevel.INFO
    )
    callbacks.recordAction(
        ExamRuntimeHardeningDiagnostics.PinningDialogExpected,
        "screen_pinning_dialog_expected=true | keep_app_foreground=true",
        DiagnosticEventLevel.INFO
    )
    callbacks.setAppSwitchSuppression(AppSwitchSuppressionReason.ScreenPinningRequest)
    callbacks.setScreenPinningMessage(
        ScreenPinningEnforcer.activatingMessage(
            isIndonesian = isIndonesian,
            purpose = PinningActivationPurpose.ExamStart
        )
    )
    callbacks.setWebViewErrorMessage(null)
    callbacks.setExitOnSecurityIssueDialogDismiss(false)
    callbacks.hideStartExamPreflight()
}

internal class ExamRuntimeStartLocationValidationCallbacks(
    val isGeofenceStartValidationInFlight: () -> Boolean,
    val setGeofenceStartValidationInFlight: (Boolean) -> Unit,
    val resolveStartExamLocationValidation: suspend () -> SplitLocationSecurityStatus,
    val currentGeofenceEventDetails: (String, GeofenceSecurityStatus) -> String,
    val currentFakeLocationEventDetails: (String, LocationSpoofSecurityStatus) -> String,
    val updateStartExamPreflight: (StartExamPreflightStep, String?) -> Unit,
    val hideStartExamPreflight: () -> Unit,
    val applyStartExamBlockMessage: (StartExamBlockMessage) -> Unit,
    val refreshDeviceTimeSecurity: (String, Boolean) -> DeviceTimeSecurityStatus,
    val completeStartExamSessionAfterPrechecks: () -> Unit,
    val debugLogExamStart: (String) -> Unit,
    val isStartCancelledByStudent: () -> Boolean = { false }
)

internal fun launchExamRuntimeStartLocationValidation(
    context: Context,
    coroutineScope: CoroutineScope,
    uiLanguage: com.coblax.examlock.model.UiLanguage,
    payload: ExamQrPayload,
    bypassGeofence: Boolean,
    bypassFakeLocation: Boolean,
    startExamPressedAt: Long,
    locationCheckRequired: Boolean = true,
    callbacks: ExamRuntimeStartLocationValidationCallbacks
) {
    if (callbacks.isGeofenceStartValidationInFlight()) {
        return
    }

    val launchExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e(
            ExamRuntimeHardeningLogTag,
            "StartSessionCoordinator location validation uncaught coroutine exception: ${throwable.javaClass.simpleName}",
            throwable
        )
    }

    fun throwIfCancelled() {
        if (callbacks.isStartCancelledByStudent()) {
            throw CancellationException(StartExamCancelledByStudent)
        }
    }

    fun updatePreflight(step: StartExamPreflightStep, detail: String? = null) {
        throwIfCancelled()
        callbacks.updateStartExamPreflight(step, detail)
    }

    fun applyBlock(message: StartExamBlockMessage) {
        throwIfCancelled()
        callbacks.hideStartExamPreflight()
        callbacks.applyStartExamBlockMessage(message)
    }

    // Without a geofence no location is read here, so the student is not told it is.
    updatePreflight(
        if (locationCheckRequired) StartExamPreflightStep.LocationValidation else StartExamPreflightStep.DeviceTime
    )
    callbacks.setGeofenceStartValidationInFlight(true)
    coroutineScope.launch(launchExceptionHandler) {
        try {
            val latestLocationStatus = debugMeasureExamStartSuspendWork("startExamSession:location_validation") {
                callbacks.resolveStartExamLocationValidation()
            }
            callbacks.setGeofenceStartValidationInFlight(false)
            val locationBlockMessage = resolveStartExamLocationBlockMessage(
                uiLanguage = uiLanguage,
                latestLocationStatus = latestLocationStatus,
                bypassGeofence = bypassGeofence,
                bypassFakeLocation = bypassFakeLocation,
                geofenceDetails = { geofenceStatus ->
                    callbacks.currentGeofenceEventDetails("start_exam", geofenceStatus)
                },
                fakeLocationDetails = { fakeLocationStatus ->
                    callbacks.currentFakeLocationEventDetails("start_exam", fakeLocationStatus)
                }
            )
            if (locationBlockMessage != null) {
                applyBlock(locationBlockMessage)
                return@launch
            }

            updatePreflight(StartExamPreflightStep.DeviceTime)
            val finalDeviceTimeStatus = refreshDeviceTimeConfirmingClockChange(
                context = context,
                trigger = "start_exam_final",
                emitDiagnosticEvent = false,
                refresh = callbacks.refreshDeviceTimeSecurity
            )
            val finalDeviceTimeBlock = resolveStartExamDeviceTimeBlockMessage(
                uiLanguage = uiLanguage,
                trigger = "start_exam_final",
                status = finalDeviceTimeStatus
            )
            if (finalDeviceTimeBlock != null) {
                applyBlock(finalDeviceTimeBlock)
                return@launch
            }
            val networkNowMillis = TrustedNetworkTimeCoordinator.currentNetworkNowMillis(context)
            val scheduleValidationResult = ExamScheduleValidator.validateAfterDeviceTimeCheck(
                payload = payload,
                deviceTimeStatus = finalDeviceTimeStatus,
                networkNowMillis = networkNowMillis
            )
            val scheduleBlock = resolveStartExamScheduleBlockMessage(
                uiLanguage = uiLanguage,
                payload = payload,
                validationResult = scheduleValidationResult,
                networkNowMillis = networkNowMillis,
                deviceTimeStatus = finalDeviceTimeStatus
            )
            if (scheduleBlock != null) {
                applyBlock(scheduleBlock)
                return@launch
            }
            callbacks.debugLogExamStart(
                "startExamSession passed all prechecks in ${SystemClock.elapsedRealtime() - startExamPressedAt} ms"
            )
            updatePreflight(StartExamPreflightStep.PreparingWebView)
            callbacks.completeStartExamSessionAfterPrechecks()
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) {
                throw throwable
            }
            callbacks.setGeofenceStartValidationInFlight(false)
            applyBlock(
                resolveStartExamUnexpectedFailureBlockMessage(
                    uiLanguage = uiLanguage,
                    phase = "location_validation",
                    throwable = throwable
                )
            )
        } finally {
            // Cancelled or not, a validation left "in flight" kept Start disabled for good.
            callbacks.setGeofenceStartValidationInFlight(false)
        }
    }
}
