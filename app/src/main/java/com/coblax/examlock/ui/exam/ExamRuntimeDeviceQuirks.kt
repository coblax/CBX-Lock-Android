package com.coblax.examlock.ui.exam

import android.os.Build
import com.coblax.examlock.DeviceCompatibilityProfile
import com.coblax.examlock.resolveDeviceCompatibilityProfile

internal data class ExamRuntimeDeviceQuirkProfile(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val sdkInt: Int,
    val samsungLegacyTablet: Boolean,
    val overlayFocusLossConfirmWindowMillis: Long,
    val overlayChromeActionSuppressionMillis: Long,
    val screenPinningLostConfirmWindowMillis: Long,
    val allowPartialObscuredWebViewTouch: Boolean
)

internal data class ExamOverlayTouchSignal(
    val fullyObscured: Boolean,
    val partiallyObscured: Boolean,
    val actionMasked: Int
) {
    val obscured: Boolean
        get() = fullyObscured || partiallyObscured
}

internal enum class ExamOverlayTouchSource {
    WebViewContent,
    RuntimeChrome
}

internal enum class ExamOverlayTouchDecision {
    Allow,
    WarnAndAllow,
    SuppressAndAllow,
    BlockAndReport
}

internal enum class ExamOverlayFocusLossDecision {
    SuppressCoveredByAppSwitch,
    WarnAndAllow,
    TriggerViolationAlarm
}

internal data class ExamTrustedChromeActionSuppression(
    val reason: String,
    val ageMs: Long
)

internal fun currentExamRuntimeDeviceQuirkProfile(): ExamRuntimeDeviceQuirkProfile {
    return resolveExamRuntimeDeviceQuirkProfile(
        manufacturer = Build.MANUFACTURER,
        brand = Build.BRAND,
        model = Build.MODEL,
        sdkInt = Build.VERSION.SDK_INT
    )
}

internal fun resolveExamRuntimeDeviceQuirkProfile(
    manufacturer: String?,
    brand: String?,
    model: String?,
    sdkInt: Int
): ExamRuntimeDeviceQuirkProfile {
    return resolveDeviceCompatibilityProfile(
        manufacturer = manufacturer,
        brand = brand,
        model = model,
        sdkInt = sdkInt
    ).toExamRuntimeDeviceQuirkProfile()
}

internal fun DeviceCompatibilityProfile.toExamRuntimeDeviceQuirkProfile(): ExamRuntimeDeviceQuirkProfile {
    return ExamRuntimeDeviceQuirkProfile(
        manufacturer = manufacturer,
        brand = brand,
        model = model,
        sdkInt = sdkInt,
        samsungLegacyTablet = samsungLegacyTablet,
        overlayFocusLossConfirmWindowMillis = overlayFocusLossConfirmWindowMillis,
        overlayChromeActionSuppressionMillis = overlayChromeActionSuppressionMillis,
        screenPinningLostConfirmWindowMillis = screenPinningLostConfirmWindowMillis,
        allowPartialObscuredWebViewTouch = allowPartialObscuredWebViewTouch
    )
}

internal fun decideExamOverlayTouch(
    signal: ExamOverlayTouchSignal,
    profile: ExamRuntimeDeviceQuirkProfile,
    source: ExamOverlayTouchSource,
    elapsedSinceTrustedChromeActionMs: Long?
): ExamOverlayTouchDecision {
    if (!signal.obscured) {
        return ExamOverlayTouchDecision.Allow
    }

    val withinTrustedChromeWindow =
        elapsedSinceTrustedChromeActionMs != null &&
            elapsedSinceTrustedChromeActionMs >= 0L &&
            elapsedSinceTrustedChromeActionMs <= profile.overlayChromeActionSuppressionMillis

    if (
        source == ExamOverlayTouchSource.RuntimeChrome &&
        withinTrustedChromeWindow
    ) {
        return ExamOverlayTouchDecision.SuppressAndAllow
    }

    if (
        withinTrustedChromeWindow &&
        signal.partiallyObscured &&
        !signal.fullyObscured
    ) {
        return ExamOverlayTouchDecision.SuppressAndAllow
    }

    if (
        profile.allowPartialObscuredWebViewTouch &&
        signal.partiallyObscured &&
        !signal.fullyObscured
    ) {
        return ExamOverlayTouchDecision.WarnAndAllow
    }

    return ExamOverlayTouchDecision.BlockAndReport
}

/** A second covered tap within this time raises the alarm. */
internal const val ExamObscuredTouchRepeatWindowMillis = 30_000L

/**
 * Whether a fully covered tap raises the alarm. One alone is usually a notification or system
 * popup passing over the page, so that tap is only blocked; a second one soon after means
 * something stays over the exam (a bubble over the answers).
 */
internal fun isRepeatedExamObscuredTouch(nowElapsedMs: Long, previousElapsedMs: Long?): Boolean =
    previousElapsedMs != null && nowElapsedMs - previousElapsedMs in 0L..ExamObscuredTouchRepeatWindowMillis

internal fun decideExamOverlayWindowFocusLoss(
    appSwitchRuntimeMonitoringActive: Boolean,
    pendingForcedExitViolation: Boolean,
    appSwitchLifecycleResumePending: Boolean,
    hasOverlayAppsDetected: Boolean
): ExamOverlayFocusLossDecision {
    val coveredByAppSwitch =
        appSwitchRuntimeMonitoringActive &&
            (pendingForcedExitViolation || appSwitchLifecycleResumePending)
    return when {
        coveredByAppSwitch -> ExamOverlayFocusLossDecision.SuppressCoveredByAppSwitch
        hasOverlayAppsDetected -> ExamOverlayFocusLossDecision.TriggerViolationAlarm
        else -> ExamOverlayFocusLossDecision.WarnAndAllow
    }
}

internal fun resolveExamTrustedChromeActionSuppression(
    profile: ExamRuntimeDeviceQuirkProfile,
    nowElapsedMs: Long,
    lastTrustedActionElapsedMs: Long?,
    lastTrustedActionReason: String?
): ExamTrustedChromeActionSuppression? {
    val lastActionAt = lastTrustedActionElapsedMs ?: return null
    val ageMs = (nowElapsedMs - lastActionAt).coerceAtLeast(0L)
    if (ageMs > profile.overlayChromeActionSuppressionMillis) {
        return null
    }
    return ExamTrustedChromeActionSuppression(
        reason = lastTrustedActionReason?.ifBlank { null } ?: "runtime_chrome",
        ageMs = ageMs
    )
}
