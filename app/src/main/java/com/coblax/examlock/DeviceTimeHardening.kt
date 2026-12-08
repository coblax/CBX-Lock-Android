package com.coblax.examlock

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.coblax.examlock.runtime.getTimezoneSummary
import kotlin.math.abs

internal const val DeviceTimeDriftThresholdMillis = 120_000L

// How long one network time reading may confirm the clock (see inspectDeviceTimeSecurity).
private const val DeviceTimeNetworkConfirmMaxAgeMillis = 6 * 60 * 60 * 1000L

internal data class DeviceTimeBaseline(
    val wallClockMillis: Long,
    val elapsedRealtimeMillis: Long
)

internal enum class DeviceTimeBypassState {
    Active,
    Inactive,
    Tampered
}

internal object DeviceTimeBypassResolver {
    fun stateOf(enabled: Boolean, tampered: Boolean): DeviceTimeBypassState {
        return when {
            tampered -> DeviceTimeBypassState.Tampered
            enabled -> DeviceTimeBypassState.Active
            else -> DeviceTimeBypassState.Inactive
        }
    }
}

internal enum class DeviceTimeSecurityVerdict {
    Safe,
    AutoTimeDisabled,
    AutoTimeZoneDisabled,
    ClockDriftDetected
}

internal data class DeviceTimeSecurityStatus(
    val autoTimeEnabled: Boolean,
    val autoTimeZoneEnabled: Boolean,
    val clockDriftDetected: Boolean,
    val clockDriftMillis: Long,
    val timezoneSummary: String,
    val wallClockNowMillis: Long,
    val elapsedNowMillis: Long,
    val baselineWallClockMillis: Long,
    val baselineElapsedRealtimeMillis: Long,
    val bypassState: DeviceTimeBypassState,
    val finalVerdict: DeviceTimeSecurityVerdict,
    /** A clock jump this check accepted because network time says the clock is right now. */
    val acceptedClockCorrectionMillis: Long = 0L
) {
    val bypassActive: Boolean
        get() = bypassState == DeviceTimeBypassState.Active

    /**
     * A block that network time can clear: a clock change (most likely the student just turned
     * automatic time back on as told) or automatic date/time/zone being off while the clock
     * itself may be right. Network time is worth asking before blocking.
     */
    val clockChangeMayBeAFix: Boolean
        get() = finalVerdict != DeviceTimeSecurityVerdict.Safe

    val blocking: Boolean
        get() = !bypassActive && finalVerdict != DeviceTimeSecurityVerdict.Safe
}

/**
 * Clock jumps accepted since this process captured its baseline. The baseline is taken once at
 * launch, so without this a student who opened the app with a wrong clock and then fixed it as
 * instructed stayed blocked as "clock changed" until the app was killed.
 */
internal object DeviceTimeClockCorrection {
    @Volatile
    var acceptedOffsetMillis: Long = 0L
        private set

    fun accept(correctionMillis: Long) {
        acceptedOffsetMillis += correctionMillis
    }

    internal fun resetForTests() {
        acceptedOffsetMillis = 0L
    }
}

internal fun captureDeviceTimeBaseline(): DeviceTimeBaseline {
    return DeviceTimeBaseline(
        wallClockMillis = System.currentTimeMillis(),
        elapsedRealtimeMillis = SystemClock.elapsedRealtime()
    )
}

internal fun inspectDeviceTimeSecurity(
    context: Context,
    baseline: DeviceTimeBaseline,
    bypassState: DeviceTimeBypassState,
    nowWallClockMillis: Long = System.currentTimeMillis(),
    nowElapsedRealtimeMillis: Long = SystemClock.elapsedRealtime()
): DeviceTimeSecurityStatus {
    val status = evaluateDeviceTimeSecurityStatus(
        autoTimeEnabled = readGlobalBoolean(context, Settings.Global.AUTO_TIME),
        autoTimeZoneEnabled = readGlobalBoolean(context, Settings.Global.AUTO_TIME_ZONE),
        baseline = baseline,
        bypassState = bypassState,
        timezoneSummary = getTimezoneSummary(),
        nowWallClockMillis = nowWallClockMillis,
        nowElapsedRealtimeMillis = nowElapsedRealtimeMillis,
        acceptedCorrectionMillis = DeviceTimeClockCorrection.acceptedOffsetMillis,
        // A network time snapshot moves on with elapsedRealtime, which the user cannot change,
        // so it stays accurate long after the 10-minute refresh window; reusing it for a whole
        // exam keeps a manual-but-correct clock from flapping to blocked every 10 minutes.
        trustedNetworkNowMillis = TrustedNetworkTimeCoordinator.cachedNowMillis(
            nowElapsedRealtimeMillis = nowElapsedRealtimeMillis,
            maxAgeMillis = DeviceTimeNetworkConfirmMaxAgeMillis
        )
    )
    if (status.acceptedClockCorrectionMillis != 0L) {
        DeviceTimeClockCorrection.accept(status.acceptedClockCorrectionMillis)
    }
    return status
}

/**
 * [inspectDeviceTimeSecurity], but a clock change that may be a fix is checked against
 * network time first, so a corrected clock passes on the first try.
 */
internal suspend fun inspectDeviceTimeSecurityConfirmingClockChange(
    context: Context,
    baseline: DeviceTimeBaseline,
    bypassState: DeviceTimeBypassState
): DeviceTimeSecurityStatus {
    val status = inspectDeviceTimeSecurity(context, baseline, bypassState)
    if (!status.clockChangeMayBeAFix) {
        return status
    }
    TrustedNetworkTimeCoordinator.currentNetworkNowMillis(context, forceRefresh = true) ?: return status
    return inspectDeviceTimeSecurity(context, baseline, bypassState)
}

internal fun evaluateDeviceTimeSecurityStatus(
    autoTimeEnabled: Boolean,
    autoTimeZoneEnabled: Boolean,
    baseline: DeviceTimeBaseline,
    bypassState: DeviceTimeBypassState,
    timezoneSummary: String,
    nowWallClockMillis: Long,
    nowElapsedRealtimeMillis: Long,
    acceptedCorrectionMillis: Long = 0L,
    trustedNetworkNowMillis: Long? = null
): DeviceTimeSecurityStatus {
    val expectedWallClockMillis = baseline.wallClockMillis +
        (nowElapsedRealtimeMillis - baseline.elapsedRealtimeMillis) +
        acceptedCorrectionMillis
    val clockDriftMillis = abs(nowWallClockMillis - expectedWallClockMillis)
    // A clock that network time confirms is right, so there is nothing wrong left to exploit:
    // a jump to it is the student fixing the clock, and automatic date/time/zone being off
    // does not matter (owner decision). A later manual change breaks the confirmation again.
    val clockConfirmedByNetwork = trustedNetworkNowMillis != null &&
        abs(nowWallClockMillis - trustedNetworkNowMillis) <= DeviceTimeDriftThresholdMillis
    val clockChangeAccepted = clockDriftMillis > DeviceTimeDriftThresholdMillis && clockConfirmedByNetwork
    val clockDriftDetected = clockDriftMillis > DeviceTimeDriftThresholdMillis && !clockChangeAccepted
    val finalVerdict = when {
        !autoTimeEnabled && !clockConfirmedByNetwork -> DeviceTimeSecurityVerdict.AutoTimeDisabled
        !autoTimeZoneEnabled && !clockConfirmedByNetwork -> DeviceTimeSecurityVerdict.AutoTimeZoneDisabled
        clockDriftDetected -> DeviceTimeSecurityVerdict.ClockDriftDetected
        else -> DeviceTimeSecurityVerdict.Safe
    }
    return DeviceTimeSecurityStatus(
        autoTimeEnabled = autoTimeEnabled,
        autoTimeZoneEnabled = autoTimeZoneEnabled,
        clockDriftDetected = clockDriftDetected,
        clockDriftMillis = clockDriftMillis,
        timezoneSummary = timezoneSummary,
        wallClockNowMillis = nowWallClockMillis,
        elapsedNowMillis = nowElapsedRealtimeMillis,
        baselineWallClockMillis = baseline.wallClockMillis,
        baselineElapsedRealtimeMillis = baseline.elapsedRealtimeMillis,
        bypassState = bypassState,
        finalVerdict = finalVerdict,
        acceptedClockCorrectionMillis = if (clockChangeAccepted) {
            nowWallClockMillis - expectedWallClockMillis
        } else {
            0L
        }
    )
}

private fun readGlobalBoolean(context: Context, key: String): Boolean {
    return runCatching {
        Settings.Global.getInt(context.contentResolver, key, 0) == 1
    }.getOrDefault(false)
}
