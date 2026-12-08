package com.coblax.examlock.ui.exam

import com.coblax.examlock.MemoryPressureCoordinator
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.coblax.examlock.FakeLocationBypassState
import com.coblax.examlock.LocationFixQualityStatus
import com.coblax.examlock.LocalLowRamProfile
import com.coblax.examlock.LowRamProfile
import com.coblax.examlock.MainActivity
import com.coblax.examlock.RootSecurityStatus
import com.coblax.examlock.buildRootSecurityStatus
import com.coblax.examlock.evaluateFakeLocationSecurity
import com.coblax.examlock.model.DiagnosticEventLevel
import com.coblax.examlock.runtime.ExternalDisplayInfo
import com.coblax.examlock.runtime.ExternalDisplaySnapshot
import com.coblax.examlock.runtime.LowRamDispatchers
import com.coblax.examlock.runtime.MultiWindowModeInfo
import com.coblax.examlock.runtime.SecurityDetectorCache
import com.coblax.examlock.runtime.readMultiWindowModeInfo
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

private const val RuntimeFastStaticSecurityPollIntervalMillis = 2_000L

internal fun runtimeFastStaticSecurityPollIntervalMillis(lowRamProfile: LowRamProfile): Long =
    RuntimeFastStaticSecurityPollIntervalMillis * lowRamProfile.slowPollingMultiplier.coerceAtMost(2)

internal data class RuntimeStaticSecurityUiMessage(
    val key: String,
    val title: String,
    val message: String
)

internal data class InitialStaticSecuritySnapshot(
    val rootSecurityStatus: RootSecurityStatus,
    val screenRecorderPackages: List<String>,
    val externalDisplaySnapshot: ExternalDisplaySnapshot,
    val suspiciousFakeLocationPackages: List<String>
)

internal data class RuntimeFastStaticSecuritySnapshot(
    val externalDisplayCount: Int,
    val externalDisplayInfoList: List<ExternalDisplayInfo>,
    val multiWindowModeInfo: MultiWindowModeInfo
) {
    val externalDisplayDetected: Boolean
        get() = externalDisplayCount > 0
    val multiWindowDetected: Boolean
        get() = multiWindowModeInfo.inAnySplitMode
}

internal data class RuntimeScreenRecorderSnapshot(
    val screenRecorderPackages: List<String>
)

internal data class RuntimeStaticSecuritySnapshot(
    val screenRecorderPackages: List<String>,
    val externalDisplayCount: Int,
    val externalDisplayInfoList: List<ExternalDisplayInfo>,
    val multiWindowModeInfo: MultiWindowModeInfo
) {
    val externalDisplayDetected: Boolean
        get() = externalDisplayCount > 0
    val multiWindowDetected: Boolean
        get() = multiWindowModeInfo.inAnySplitMode
}

internal suspend fun readInitialStaticSecuritySnapshotOnIo(
    context: Context,
    forceRefresh: Boolean = false
): InitialStaticSecuritySnapshot = withContext(LowRamDispatchers.detectorIo) {
    val appContext = context.applicationContext
    InitialStaticSecuritySnapshot(
        rootSecurityStatus = buildRootSecurityStatus(
            SecurityDetectorCache.readRootDetectionDetails(
                context = appContext,
                forceRefresh = forceRefresh
            )
        ),
        screenRecorderPackages = SecurityDetectorCache.readScreenRecorderPackages(
            context = appContext,
            forceRefresh = forceRefresh
        ),
        externalDisplaySnapshot = SecurityDetectorCache.readExternalDisplaySnapshot(
            context = appContext,
            forceRefresh = forceRefresh
        ),
        suspiciousFakeLocationPackages = SecurityDetectorCache.readSuspiciousFakeLocationPackages(
            context = appContext,
            forceRefresh = forceRefresh
        )
    )
}

internal fun applyInitialStaticSecuritySnapshot(
    snapshot: InitialStaticSecuritySnapshot,
    securityUiState: ExamRuntimeSecurityUiState,
    permissionGranted: Boolean,
    locationServicesEnabled: Boolean,
    fixQualityStatus: LocationFixQualityStatus,
    developerOptionsEnabled: Boolean,
    fakeLocationBypassState: FakeLocationBypassState,
    fakeLocationMonitoringEnabled: Boolean
) {
    securityUiState.rootSecurityStatus.setIfChanged(snapshot.rootSecurityStatus)
    securityUiState.rootDetected.setIfChanged(snapshot.rootSecurityStatus.detected)
    securityUiState.selinuxPermissiveWarning.setIfChanged(snapshot.rootSecurityStatus.selinuxPermissive)
    securityUiState.screenRecorderPackages.setIfChanged(snapshot.screenRecorderPackages)
    securityUiState.externalDisplayCount.setIfChanged(snapshot.externalDisplaySnapshot.count)
    securityUiState.externalDisplayInfoList.setIfChanged(snapshot.externalDisplaySnapshot.infoList)
    securityUiState.externalDisplayDetected.setIfChanged(snapshot.externalDisplaySnapshot.detected)
    securityUiState.overlayAppsDetected.setIfChanged(emptyList())
    securityUiState.showOverlayAppViolationDialog.setIfChanged(false)
    securityUiState.fakeLocationSecurityStatus.setIfChanged(
        evaluateFakeLocationSecurity(
            monitoringEnabled = fakeLocationMonitoringEnabled,
            permissionGranted = permissionGranted,
            locationServicesEnabled = locationServicesEnabled,
            locationSnapshot = fixQualityStatus.snapshot,
            fixQualityStatus = fixQualityStatus,
            developerOptionsEnabled = developerOptionsEnabled,
            suspiciousFakeLocationPackages = snapshot.suspiciousFakeLocationPackages,
            bypassState = fakeLocationBypassState
        )
    )
    securityUiState.staticSecurityInitialScanComplete.setIfChanged(true)
}

internal fun readRuntimeFastStaticSecuritySnapshot(
    displaySnapshotReader: () -> ExternalDisplaySnapshot,
    multiWindowInfoReader: () -> MultiWindowModeInfo
): RuntimeFastStaticSecuritySnapshot {
    val displaySnapshot = displaySnapshotReader()
    return RuntimeFastStaticSecuritySnapshot(
        externalDisplayCount = displaySnapshot.count,
        externalDisplayInfoList = displaySnapshot.infoList,
        multiWindowModeInfo = multiWindowInfoReader()
    )
}

internal fun readRuntimeFastStaticSecuritySnapshot(
    context: Context,
    forceRefresh: Boolean = false
): RuntimeFastStaticSecuritySnapshot {
    return readRuntimeFastStaticSecuritySnapshot(
        displaySnapshotReader = {
            SecurityDetectorCache.readExternalDisplaySnapshot(
                context = context,
                forceRefresh = forceRefresh
            )
        },
        multiWindowInfoReader = { readMultiWindowModeInfo(context) }
    )
}

internal suspend fun readRuntimeFastStaticSecuritySnapshotOnIo(
    context: Context,
    forceRefresh: Boolean = false
): RuntimeFastStaticSecuritySnapshot = withContext(LowRamDispatchers.detectorIo) {
    readRuntimeFastStaticSecuritySnapshot(
        context = context.applicationContext,
        forceRefresh = forceRefresh
    )
}

internal fun readRuntimeScreenRecorderSnapshot(
    screenRecorderPackagesReader: () -> List<String>
): RuntimeScreenRecorderSnapshot {
    return RuntimeScreenRecorderSnapshot(
        screenRecorderPackages = screenRecorderPackagesReader()
    )
}

internal fun readRuntimeScreenRecorderSnapshot(
    context: Context,
    forceRefresh: Boolean = false
): RuntimeScreenRecorderSnapshot {
    return readRuntimeScreenRecorderSnapshot(
        screenRecorderPackagesReader = {
            SecurityDetectorCache.readScreenRecorderPackages(
                context = context,
                forceRefresh = forceRefresh
            )
        }
    )
}

internal suspend fun readRuntimeScreenRecorderSnapshotOnIo(
    context: Context,
    forceRefresh: Boolean = false
): RuntimeScreenRecorderSnapshot = withContext(LowRamDispatchers.detectorIo) {
    readRuntimeScreenRecorderSnapshot(
        context = context.applicationContext,
        forceRefresh = forceRefresh
    )
}

internal fun readRuntimeStaticSecuritySnapshot(
    context: Context,
    forceRefresh: Boolean = false
): RuntimeStaticSecuritySnapshot {
    val fastSnapshot = readRuntimeFastStaticSecuritySnapshot(
        context = context,
        forceRefresh = forceRefresh
    )
    val screenRecorderSnapshot = readRuntimeScreenRecorderSnapshot(
        context = context,
        forceRefresh = forceRefresh
    )
    return RuntimeStaticSecuritySnapshot(
        screenRecorderPackages = screenRecorderSnapshot.screenRecorderPackages,
        externalDisplayCount = fastSnapshot.externalDisplayCount,
        externalDisplayInfoList = fastSnapshot.externalDisplayInfoList,
        multiWindowModeInfo = fastSnapshot.multiWindowModeInfo
    )
}

@Composable
internal fun RuntimeStaticSecurityEffects(
    context: Context,
    mainActivity: MainActivity?,
    examSessionStarted: Boolean,
    bypassScreenRecorder: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    bypassOverlay: Boolean,
    packageInventoryChangeNonce: Int,
    securityUiState: ExamRuntimeSecurityUiState,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit
) {
    val initialScanComplete = securityUiState.staticSecurityInitialScanComplete.value
    val lowRamProfile = LocalLowRamProfile.current
    val runtimeSecurityScope = rememberCoroutineScope()
    val fastRefreshInFlight = remember { AtomicBoolean(false) }
    val screenRecorderRefreshInFlight = remember { AtomicBoolean(false) }

    suspend fun refreshRuntimeFastStaticSecurity(trigger: String, forceRefresh: Boolean = false) {
        refreshRuntimeFastStaticSecurityStateOnIo(
            context = context,
            examSessionStarted = examSessionStarted,
            bypassDisplayMirror = bypassDisplayMirror,
            bypassMultiWindow = bypassMultiWindow,
            securityUiState = securityUiState,
            trigger = trigger,
            recordAction = recordAction,
            startAlarm = startAlarm,
            forceRefresh = forceRefresh,
            inFlight = fastRefreshInFlight
        )
    }

    suspend fun refreshRuntimeScreenRecorder(forceRefresh: Boolean = false) {
        refreshRuntimeScreenRecorderStateOnIo(
            context = context,
            securityUiState = securityUiState,
            forceRefresh = forceRefresh,
            inFlight = screenRecorderRefreshInFlight
        )
    }

    LaunchedEffect(
        examSessionStarted,
        bypassDisplayMirror,
        bypassMultiWindow,
        initialScanComplete,
        lowRamProfile
    ) {
        if (!initialScanComplete) {
            return@LaunchedEffect
        }
        refreshRuntimeFastStaticSecurity("static_security_fast_effect_start")
        if (!examSessionStarted) {
            return@LaunchedEffect
        }
        // Stagger: offset this loop by 300ms to prevent CPU burst
        // when multiple polling loops wake up simultaneously.
        delay(300L)
        while (true) {
            delay(runtimeFastStaticSecurityPollIntervalMillis(lowRamProfile))
            refreshRuntimeFastStaticSecurity("runtime_static_security_fast_poll")
        }
    }

    // Installed recorder apps are only a named warning now (owner decision: the exam window is
    // FLAG_SECURE, so they record black), so the exam no longer polls the package list. The
    // list is read once and again after a package install/remove, for reports and the checklist.
    LaunchedEffect(examSessionStarted, initialScanComplete) {
        if (initialScanComplete) {
            refreshRuntimeScreenRecorder()
        }
    }

    LaunchedEffect(packageInventoryChangeNonce, initialScanComplete) {
        if (packageInventoryChangeNonce > 0 && initialScanComplete) {
            refreshRuntimeScreenRecorder(forceRefresh = true)
        }
    }

    // Android 15+: a real recording of the exam window raises the recorder dialog and alarm.
    DisposableEffect(mainActivity, examSessionStarted, bypassScreenRecorder) {
        val hostActivity = mainActivity
        if (hostActivity == null || !examSessionStarted || bypassScreenRecorder) {
            securityUiState.showScreenRecorderViolationDialog.value = false
            onDispose { }
        } else {
            var recordingVisible = false
            val registration = ExamScreenRecordingWatcher.register(hostActivity) { visible ->
                val wasVisible = recordingVisible
                recordingVisible = visible
                applyScreenRecordingState(
                    visible = visible,
                    wasVisible = wasVisible,
                    securityUiState = securityUiState,
                    recordAction = recordAction,
                    startAlarm = startAlarm
                )
            }
            onDispose { registration?.invoke() }
        }
    }

    LaunchedEffect(initialScanComplete, packageInventoryChangeNonce) {
        if (initialScanComplete) {
            securityUiState.overlayAppsDetected.value = emptyList()
            securityUiState.showOverlayAppViolationDialog.value = false
        }
    }

    DisposableEffect(mainActivity, examSessionStarted, bypassMultiWindow) {
        val hostActivity = mainActivity
        if (hostActivity == null || !examSessionStarted) {
            hostActivity?.setOnExamMultiWindowModeChangedHandler(null)
            onDispose { hostActivity?.setOnExamMultiWindowModeChangedHandler(null) }
        } else {
            hostActivity.setOnExamMultiWindowModeChangedHandler {
                if (securityUiState.staticSecurityInitialScanComplete.value) {
                    val launchExceptionHandler = CoroutineExceptionHandler { _, throwable ->
                        android.util.Log.e(
                            ExamRuntimeHardeningLogTag,
                            "StaticSecurityEffects multi_window_mode_changed uncaught coroutine exception: ${throwable.javaClass.simpleName}",
                            throwable
                        )
                    }
                    runtimeSecurityScope.launch(launchExceptionHandler) {
                        refreshRuntimeFastStaticSecurity("multi_window_mode_changed")
                    }
                }
            }
            onDispose {
                hostActivity.setOnExamMultiWindowModeChangedHandler(null)
            }
        }
    }
}

internal fun refreshRuntimeStaticSecurityForSession(
    context: Context,
    examSessionStarted: Boolean,
    bypassScreenRecorder: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    trigger: String,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit,
    forceRefresh: Boolean = false
) {
    refreshRuntimeStaticSecurityState(
        context = context,
        examSessionStarted = examSessionStarted,
        bypassScreenRecorder = bypassScreenRecorder,
        bypassDisplayMirror = bypassDisplayMirror,
        bypassMultiWindow = bypassMultiWindow,
        securityUiState = securityUiState,
        trigger = trigger,
        recordAction = recordAction,
        startAlarm = startAlarm,
        forceRefresh = forceRefresh
    )
}

internal suspend fun refreshRuntimeStaticSecurityForSessionOnIo(
    context: Context,
    examSessionStarted: Boolean,
    bypassScreenRecorder: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    trigger: String,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit,
    forceRefresh: Boolean = false
) {
    refreshRuntimeFastStaticSecurityStateOnIo(
        context = context,
        examSessionStarted = examSessionStarted,
        bypassDisplayMirror = bypassDisplayMirror,
        bypassMultiWindow = bypassMultiWindow,
        securityUiState = securityUiState,
        trigger = trigger,
        recordAction = recordAction,
        startAlarm = startAlarm,
        forceRefresh = forceRefresh
    )
    refreshRuntimeScreenRecorderStateOnIo(
        context = context,
        securityUiState = securityUiState,
        forceRefresh = forceRefresh
    )
}

internal fun refreshRuntimeStaticSecurityState(
    context: Context,
    examSessionStarted: Boolean,
    bypassScreenRecorder: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    trigger: String,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit,
    forceRefresh: Boolean = false
) {
    refreshRuntimeFastStaticSecurityState(
        context = context,
        examSessionStarted = examSessionStarted,
        bypassDisplayMirror = bypassDisplayMirror,
        bypassMultiWindow = bypassMultiWindow,
        securityUiState = securityUiState,
        trigger = trigger,
        recordAction = recordAction,
        startAlarm = startAlarm,
        forceRefresh = forceRefresh
    )
    refreshRuntimeScreenRecorderState(
        context = context,
        securityUiState = securityUiState,
        forceRefresh = forceRefresh
    )
}

internal fun refreshRuntimeFastStaticSecurityState(
    context: Context,
    examSessionStarted: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    trigger: String,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit,
    forceRefresh: Boolean = false
) {
    val previousDisplayMirrorDetected = securityUiState.externalDisplayDetected.value
    val previousMultiWindowDetected = securityUiState.multiWindowDetected.value

    val latestSnapshot = readRuntimeFastStaticSecuritySnapshot(
        context = context,
        forceRefresh = forceRefresh
    )
    applyRuntimeFastStaticSecuritySnapshot(
        snapshot = latestSnapshot,
        previousDisplayMirrorDetected = previousDisplayMirrorDetected,
        previousMultiWindowDetected = previousMultiWindowDetected,
        examSessionStarted = examSessionStarted,
        bypassDisplayMirror = bypassDisplayMirror,
        bypassMultiWindow = bypassMultiWindow,
        securityUiState = securityUiState,
        trigger = trigger,
        recordAction = recordAction,
        startAlarm = startAlarm
    )
}

internal suspend fun refreshRuntimeFastStaticSecurityStateOnIo(
    context: Context,
    examSessionStarted: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    trigger: String,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit,
    forceRefresh: Boolean = false,
    inFlight: AtomicBoolean? = null
) {
    if (!tryEnterRuntimeDetectorRefresh(inFlight)) {
        return
    }
    try {
        val (previousDisplayMirrorDetected, previousMultiWindowDetected) = withContext(Dispatchers.Main.immediate) {
            securityUiState.externalDisplayDetected.value to securityUiState.multiWindowDetected.value
        }
        val latestSnapshot = readRuntimeFastStaticSecuritySnapshotOnIo(
            context = context,
            forceRefresh = forceRefresh
        )
        withContext(Dispatchers.Main.immediate) {
            applyRuntimeFastStaticSecuritySnapshot(
                snapshot = latestSnapshot,
                previousDisplayMirrorDetected = previousDisplayMirrorDetected,
                previousMultiWindowDetected = previousMultiWindowDetected,
                examSessionStarted = examSessionStarted,
                bypassDisplayMirror = bypassDisplayMirror,
                bypassMultiWindow = bypassMultiWindow,
                securityUiState = securityUiState,
                trigger = trigger,
                recordAction = recordAction,
                startAlarm = startAlarm
            )
        }
    } finally {
        exitRuntimeDetectorRefresh(inFlight)
    }
}

internal fun tryEnterRuntimeDetectorRefresh(inFlight: AtomicBoolean?): Boolean =
    inFlight?.compareAndSet(false, true) != false

internal fun exitRuntimeDetectorRefresh(inFlight: AtomicBoolean?) {
    inFlight?.set(false)
}

private fun applyRuntimeFastStaticSecuritySnapshot(
    snapshot: RuntimeFastStaticSecuritySnapshot,
    previousDisplayMirrorDetected: Boolean,
    previousMultiWindowDetected: Boolean,
    examSessionStarted: Boolean,
    bypassDisplayMirror: Boolean,
    bypassMultiWindow: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    trigger: String,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit
) {
    val latestExternalDisplayCount = snapshot.externalDisplayCount
    val latestExternalDisplayDetected = snapshot.externalDisplayDetected
    val latestMultiWindowDetected = snapshot.multiWindowDetected

    securityUiState.externalDisplayCount.setIfChanged(latestExternalDisplayCount)
    securityUiState.externalDisplayInfoList.setIfChanged(snapshot.externalDisplayInfoList)
    securityUiState.externalDisplayDetected.setIfChanged(latestExternalDisplayDetected)
    securityUiState.multiWindowModeInfo.setIfChanged(snapshot.multiWindowModeInfo)
    securityUiState.multiWindowDetected.setIfChanged(latestMultiWindowDetected)

    fun boolLabel(value: Boolean): String = if (value) "yes" else "no"
    fun displayMirrorDetails(): String =
        "trigger=$trigger | external_display_count=$latestExternalDisplayCount | " +
            "bypass=${boolLabel(bypassDisplayMirror)}"
    fun multiWindowDetails(): String =
        "trigger=$trigger | detected=${boolLabel(latestMultiWindowDetected)} | " +
            "bypass=${boolLabel(bypassMultiWindow)}"

    if (trigger == "multi_window_mode_changed" && previousMultiWindowDetected != latestMultiWindowDetected) {
        recordAction(
            ExamRuntimeHardeningDiagnostics.MultiWindowModeChanged,
            multiWindowDetails(),
            if (latestMultiWindowDetected && !bypassMultiWindow) {
                DiagnosticEventLevel.SECURITY
            } else {
                DiagnosticEventLevel.INFO
            }
        )
    }

    if (!examSessionStarted) {
        securityUiState.showDisplayMirrorViolationDialog.value = false
        securityUiState.showMultiWindowViolationDialog.value = false
        return
    }

    when {
        latestExternalDisplayDetected && !bypassDisplayMirror -> {
            if (!securityUiState.showDisplayMirrorViolationDialog.value) {
                securityUiState.displayMirrorViolationCount.intValue += 1
                recordAction(
                    ExamRuntimeHardeningDiagnostics.DisplayMirrorDetected,
                    displayMirrorDetails(),
                    DiagnosticEventLevel.SECURITY
                )
            }
            securityUiState.showDisplayMirrorViolationDialog.value = true
            if (!previousDisplayMirrorDetected) {
                startAlarm()
            }
        }
        previousDisplayMirrorDetected && !latestExternalDisplayDetected -> {
            recordAction(
                ExamRuntimeHardeningDiagnostics.DisplayMirrorCleared,
                displayMirrorDetails(),
                DiagnosticEventLevel.INFO
            )
            securityUiState.showDisplayMirrorViolationDialog.value = false
        }
        else -> securityUiState.showDisplayMirrorViolationDialog.value = false
    }

    when {
        latestMultiWindowDetected && !bypassMultiWindow -> {
            if (!securityUiState.showMultiWindowViolationDialog.value) {
                securityUiState.multiWindowViolationCount.intValue += 1
                recordAction(
                    ExamRuntimeHardeningDiagnostics.MultiWindowDetected,
                    multiWindowDetails(),
                    DiagnosticEventLevel.SECURITY
                )
            }
            securityUiState.showMultiWindowViolationDialog.value = true
            if (!previousMultiWindowDetected) {
                startAlarm()
            }
        }
        previousMultiWindowDetected && !latestMultiWindowDetected -> {
            recordAction(
                ExamRuntimeHardeningDiagnostics.MultiWindowCleared,
                multiWindowDetails(),
                DiagnosticEventLevel.INFO
            )
            securityUiState.showMultiWindowViolationDialog.value = false
        }
        else -> securityUiState.showMultiWindowViolationDialog.value = false
    }
}

internal fun refreshRuntimeScreenRecorderState(
    context: Context,
    securityUiState: ExamRuntimeSecurityUiState,
    forceRefresh: Boolean = false
) {
    val latestSnapshot = readRuntimeScreenRecorderSnapshot(
        context = context,
        forceRefresh = forceRefresh
    )
    securityUiState.screenRecorderPackages.setIfChanged(latestSnapshot.screenRecorderPackages)
}

internal suspend fun refreshRuntimeScreenRecorderStateOnIo(
    context: Context,
    securityUiState: ExamRuntimeSecurityUiState,
    forceRefresh: Boolean = false,
    inFlight: AtomicBoolean? = null
) {
    if (!tryEnterRuntimeDetectorRefresh(inFlight)) {
        return
    }
    try {
        val latestSnapshot = readRuntimeScreenRecorderSnapshotOnIo(
            context = context,
            forceRefresh = forceRefresh
        )
        withContext(Dispatchers.Main.immediate) {
            securityUiState.screenRecorderPackages.setIfChanged(latestSnapshot.screenRecorderPackages)
        }
    } finally {
        exitRuntimeDetectorRefresh(inFlight)
    }
}

/**
 * Applies one Android 15+ screen recording callback state. Only a recording that actually
 * captures the exam window counts; an installed recorder app alone does not.
 */
internal fun applyScreenRecordingState(
    visible: Boolean,
    wasVisible: Boolean,
    securityUiState: ExamRuntimeSecurityUiState,
    recordAction: (String, String, DiagnosticEventLevel) -> Unit,
    startAlarm: () -> Unit
) {
    fun details(): String =
        "trigger=screen_recording_callback | recording=${if (visible) "visible" else "stopped"} | " +
            "installed_recorders=${securityUiState.screenRecorderPackages.value.joinToString().ifBlank { "-" }}"
    when {
        visible && !wasVisible -> {
            securityUiState.screenRecorderViolationCount.intValue += 1
            recordAction(
                ExamRuntimeHardeningDiagnostics.ScreenRecorderDetected,
                details(),
                DiagnosticEventLevel.SECURITY
            )
            securityUiState.showScreenRecorderViolationDialog.value = true
            startAlarm()
        }
        !visible && wasVisible -> {
            recordAction(
                ExamRuntimeHardeningDiagnostics.ScreenRecorderCleared,
                details(),
                DiagnosticEventLevel.INFO
            )
            securityUiState.showScreenRecorderViolationDialog.value = false
        }
    }
}

internal fun resolveRuntimeStaticSecurityUiMessage(
    securityUiState: ExamRuntimeSecurityUiState
): RuntimeStaticSecurityUiMessage? {
    return when {
        securityUiState.showScreenRecorderViolationDialog.value ->
            RuntimeStaticSecurityUiMessage(
                key = "screen_recorder",
                title = "Layar Sedang Direkam",
                message = "Layar ujian sedang direkam. Hentikan perekaman layar, lalu refresh status keamanan."
            )
        securityUiState.showDisplayMirrorViolationDialog.value ->
            RuntimeStaticSecurityUiMessage(
                key = "display_mirror",
                title = "Display Mirror Terdeteksi",
                message = "Display eksternal atau casting aktif saat ujian berjalan. Putuskan koneksi display/cast, lalu refresh status keamanan."
            )
        securityUiState.showMultiWindowViolationDialog.value ->
            RuntimeStaticSecurityUiMessage(
                key = "multi_window",
                title = "Split-Screen Aktif",
                message = "Aplikasi ujian berada di mode split-screen atau picture-in-picture. Kembali ke mode satu aplikasi, lalu refresh status keamanan."
            )
        else -> null
    }
}
