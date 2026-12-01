package com.coblax.examlock.ui.app

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import com.coblax.examlock.LocalDeviceCompatibilityProfile
import com.coblax.examlock.LocalLowRamProfile
import com.coblax.examlock.LowRamProfile
import com.coblax.examlock.MemoryPressureCoordinator
import com.coblax.examlock.StartupTrace
import com.coblax.examlock.applyLowRamProfileOverride
import com.coblax.examlock.config.FastExamName
import com.coblax.examlock.config.SecretTapWindowMs
import com.coblax.examlock.currentDeviceCompatibilityProfile
import com.coblax.examlock.i18n.LocalUiLanguage
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.persistence.HomeAdminSettings
import com.coblax.examlock.persistence.readHomeAdminSettings
import com.coblax.examlock.persistence.readSavedUiLanguage
import com.coblax.examlock.persistence.saveThemeMode
import com.coblax.examlock.persistence.saveUiLanguage
import com.coblax.examlock.resolveDetectedLowRamProfile
import com.coblax.examlock.resolveLowRamProfile
import com.coblax.examlock.runtime.LowRamDispatchers
import com.coblax.examlock.runtime.SecurityDetectorCache
import com.coblax.examlock.saveLowRamProfileOverride
import com.coblax.examlock.ui.admin.ExamLockHomeScreen
import com.coblax.examlock.ui.admin.PublicPerformanceProfileDialog
import com.coblax.examlock.ui.exam.ExamRuntimeHardeningDiagnostics
import com.coblax.examlock.ui.exam.ExamRuntimeHardeningLogTag
import com.coblax.examlock.ui.theme.COBLAXEXAMLOCKTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal fun shouldStartRuntimeImmediately(
    lowRamProfile: LowRamProfile,
    initialHomeActionRaw: String?
): Boolean = !lowRamProfile.deferHeavyUi || initialHomeActionRaw != null

internal fun applyLowRamRuntimeDetectorBudget(lowRamProfile: LowRamProfile) {
    SecurityDetectorCache.cacheTtlMultiplier = when {
        lowRamProfile.ultra -> 3
        lowRamProfile.enabled -> 2
        else -> 1
    }
    SecurityDetectorCache.metadataCacheMaxEntries = lowRamProfile.detectorMetadataCacheMaxEntries
    SecurityDetectorCache.skipDisplayMetadataDefault = lowRamProfile.skipDisplayMetadataInScan
    LowRamDispatchers.detectorParallelism = lowRamProfile.detectorParallelism
}

@Composable
internal fun AppContent(
    initialHomeActionRaw: String? = null,
    initialLowRamProfile: LowRamProfile? = null,
    initialThemeMode: ThemeMode = ThemeMode.System
) {
    val context = LocalContext.current
    val detectedLowRamProfile = remember(context) {
        resolveDetectedLowRamProfile(context)
    }
    var lowRamProfile by remember(context, initialLowRamProfile) {
        mutableStateOf(initialLowRamProfile ?: resolveLowRamProfile(context))
    }
    LaunchedEffect(lowRamProfile) {
        applyLowRamRuntimeDetectorBudget(lowRamProfile)
    }
    val deviceCompatibilityProfile = remember(lowRamProfile) {
        currentDeviceCompatibilityProfile(lowRamProfile)
    }
    val initialUiLanguage = remember { context.readSavedUiLanguage() }
    var shellUiLanguage by rememberSaveable { mutableStateOf(initialUiLanguage) }
    var persistedShellUiLanguage by remember { mutableStateOf(initialUiLanguage) }
    var shellThemeMode by rememberSaveable { mutableStateOf(initialThemeMode) }
    var persistedShellThemeMode by remember { mutableStateOf(initialThemeMode) }
    var shellHomeSettings by remember { mutableStateOf(HomeAdminSettings()) }
    var shellShowDeferredChrome by rememberSaveable { mutableStateOf(false) }
    var shellSecretTapCount by rememberSaveable { mutableStateOf(0) }
    var shellLastSecretTapAt by rememberSaveable { mutableStateOf(0L) }
    var showPerformanceProfileDialog by rememberSaveable { mutableStateOf(false) }
    val startRuntimeInitially = shouldStartRuntimeImmediately(lowRamProfile, initialHomeActionRaw)
    var startRuntime by rememberSaveable {
        mutableStateOf(startRuntimeInitially)
    }
    var pendingHomeActionRaw by rememberSaveable { mutableStateOf(initialHomeActionRaw) }
    val pendingHomeAction = pendingHomeActionRaw?.let { raw ->
        runCatching { PendingHomeAction.valueOf(raw) }.getOrNull()
    }

    // Persist theme mode changes
    LaunchedEffect(shellThemeMode) {
        if (shellThemeMode != persistedShellThemeMode) {
            context.saveThemeMode(shellThemeMode)
            persistedShellThemeMode = shellThemeMode
        }
    }

    remember {
        val startupMode = when {
            startRuntimeInitially -> "shell=runtime action=${initialHomeActionRaw.orEmpty()} low_ram=${lowRamProfile.enabled} severe=${lowRamProfile.severe}"
            else -> "shell=survival low_ram=${lowRamProfile.enabled} severe=${lowRamProfile.severe}"
        }
        StartupTrace.mark("app_content_start", startupMode)
        true
    }

    COBLAXEXAMLOCKTheme(themeMode = shellThemeMode) {
        if (com.coblax.examlock.persistence.UserAgeSession.group ==
            com.coblax.examlock.persistence.UserAgeGroup.Unknown
        ) {
            CompositionLocalProvider(LocalUiLanguage provides shellUiLanguage) {
                com.coblax.examlock.ui.dialog.UserAgeGate { group, rememberOnDevice ->
                    com.coblax.examlock.persistence.UserAgeSession.select(context, group, rememberOnDevice)
                }
            }
            return@COBLAXEXAMLOCKTheme
        }
        if (lowRamProfile.deferHeavyUi && !startRuntime) {
            remember {
                StartupTrace.mark("home_compose_start", "shell=survival")
                true
            }
            LaunchedEffect(context) {
                withFrameNanos { }
                shellHomeSettings = withContext(Dispatchers.IO) {
                    context.readHomeAdminSettings()
                }
                StartupTrace.mark(
                    "home_settings_loaded",
                    "shell=survival | direct_link_label=${
                        shellHomeSettings.fastExamLabel.trim().ifBlank { FastExamName }
                    }"
                )
                delay(900)
                shellShowDeferredChrome = true
                StartupTrace.mark("home_deferred_chrome_shown", "mode=survival")
            }
            LaunchedEffect(shellUiLanguage) {
                if (shellUiLanguage != persistedShellUiLanguage) {
                    context.saveUiLanguage(shellUiLanguage)
                    persistedShellUiLanguage = shellUiLanguage
                }
            }
            LaunchedEffect(deviceCompatibilityProfile) {
                Log.i(
                    ExamRuntimeHardeningLogTag,
                    "code=${ExamRuntimeHardeningDiagnostics.DeviceCompatProfileResolved} " +
                        "level=INFO details=${deviceCompatibilityProfile.diagnosticSummary()} | shell=survival"
                )
            }
            DisposableEffect(lowRamProfile) {
                val listener: (Int) -> Unit = { level ->
                    if (MemoryPressureCoordinator.shouldReleaseUiBitmaps(level)) {
                        shellShowDeferredChrome = false
                        Log.i("HomeMemory", "trim=$level action=hide_survival_home_chrome")
                    }
                }
                MemoryPressureCoordinator.addListener(listener)
                onDispose {
                    MemoryPressureCoordinator.removeListener(listener)
                }
            }
            CompositionLocalProvider(
                LocalUiLanguage provides shellUiLanguage,
                LocalLowRamProfile provides lowRamProfile,
                LocalDeviceCompatibilityProfile provides deviceCompatibilityProfile
            ) {
                ExamLockHomeScreen(
                    uiLanguage = shellUiLanguage,
                    onUiLanguageChange = { shellUiLanguage = it },
                    themeMode = shellThemeMode,
                    onThemeModeChange = { shellThemeMode = it },
                    onScanExam = {
                        pendingHomeActionRaw = PendingHomeAction.ScanExam.name
                        startRuntime = true
                    },
                    onOpenAdmin = {
                        pendingHomeActionRaw = PendingHomeAction.CustomQrAdmin.name
                        startRuntime = true
                    },
                    onOpenFastExam = {
                        pendingHomeActionRaw = PendingHomeAction.DirectLink.name
                        startRuntime = true
                    },
                    directLinkLabel = shellHomeSettings.fastExamLabel.trim().ifBlank { FastExamName },
                    onSecretTap = {
                        val now = SystemClock.elapsedRealtime()
                        if (now - shellLastSecretTapAt > SecretTapWindowMs) {
                            shellSecretTapCount = 0
                        }
                        shellLastSecretTapAt = now
                        shellSecretTapCount += 1
                        if (shellSecretTapCount >= ShellSecretTapRequiredCount) {
                            shellSecretTapCount = 0
                            pendingHomeActionRaw = PendingHomeAction.SecretAdmin.name
                            startRuntime = true
                        }
                    },
                    onOpenPerformanceProfile = { showPerformanceProfileDialog = true },
                    showDeferredChrome = shellShowDeferredChrome,
                    onChangeUser = { com.coblax.examlock.persistence.UserAgeSession.reset(context) }
                )

                if (showPerformanceProfileDialog) {
                    PublicPerformanceProfileDialog(
                        selectedOverride = lowRamProfile.lowRamOverride,
                        detectedProfile = detectedLowRamProfile,
                        effectiveProfile = lowRamProfile,
                        onOverrideChange = { override ->
                            saveLowRamProfileOverride(context, override)
                            val updatedProfile = applyLowRamProfileOverride(
                                detectedProfile = detectedLowRamProfile,
                                override = override
                            )
                            lowRamProfile = updatedProfile
                            applyLowRamRuntimeDetectorBudget(updatedProfile)
                        },
                        onDismiss = { showPerformanceProfileDialog = false }
                    )
                }
            }
            return@COBLAXEXAMLOCKTheme
        }

        AppHostRuntimeContent(
            initialUiLanguageOverride = shellUiLanguage,
            initialThemeModeOverride = shellThemeMode,
            onThemeModeChange = { shellThemeMode = it },
            initialHomeAdminSettings = shellHomeSettings,
            initialLowRamProfile = lowRamProfile,
            initialHomeAction = pendingHomeAction,
            onInitialHomeActionConsumed = { pendingHomeActionRaw = null }
        )
    }
}

private const val ShellSecretTapRequiredCount = 4
