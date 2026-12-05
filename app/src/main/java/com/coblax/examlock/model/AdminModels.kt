package com.coblax.examlock.model

import com.coblax.examlock.ExamQrLocationPolicy
import com.coblax.examlock.GeofenceShapeType
import com.coblax.examlock.GeofenceVertex
import com.coblax.examlock.LowRamProfileOverride
import com.coblax.examlock.SecureStrings
import com.coblax.examlock.config.DefaultExamUserAgent
import com.coblax.examlock.config.DefaultCbxReportEnabled
import com.coblax.examlock.config.DefaultTelegramDiagnosticsEnabled
import com.coblax.examlock.config.FastExamName
import com.coblax.examlock.persistence.deserializeExamLocationPolicy
import com.coblax.examlock.persistence.serializeExamLocationPolicy

internal enum class AppScreen {
    Home,
    CustomQrAdmin,
    ExamWebView,
    SecretAdmin
}

internal enum class UiLanguage(val code: String) {
    English("en"),
    Indonesian("id")
}

internal enum class ThemeMode(val code: String) {
    System("system"),
    Light("light"),
    Dark("dark")
}

internal enum class DateTimeField {
    Start,
    End
}

internal enum class SecretAdminTab {
    Setup,
    Security,
    Location,
    Diagnostics,
    Overrides
}

internal enum class CustomQrAdminTab {
    Exam,
    Location,
    Generate
}
internal data class AdminSettings(
    val fastExamUrl: String = SecureStrings.fastExamUrl,
    val fastExamLabel: String = FastExamName,
    val officialApkUrl: String = "",
    val examUserAgent: String = DefaultExamUserAgent,
    /** Sent as the X-CBX-App-Key header to the exam server; blank sends no header. */
    val examAppKey: String = SecureStrings.defaultExamAppKey,
    val lowRamProfileOverride: LowRamProfileOverride = LowRamProfileOverride.Auto,
    val directLinkLocationPolicySaved: Boolean = false,
    val directLinkLocationPolicySerialized: String = "",
    val directLinkGeofenceEnabled: Boolean = false,
    val directLinkGeofenceCenterLat: String = "",
    val directLinkGeofenceCenterLng: String = "",
    val directLinkGeofenceRadiusMeters: String = "",
    val customQrSaveToDirectLinkEnabled: Boolean = true,
    /**
     * Shows "Relax security checks" on Custom QR. Off by default: Custom QR opens from the
     * home screen without a password, so otherwise any student could make a QR that
     * turns off screen pinning for themselves.
     */
    val customQrSecurityBypassEnabled: Boolean = false,
    val bypassScreenPinning: Boolean = false,
    val screenPinningBypassTampered: Boolean = false,
    val bypassBluetooth: Boolean = false,
    val bypassAccessibility: Boolean = false,
    val accessibilityBypassTampered: Boolean = false,
    val bypassAdb: Boolean = false,
    val adbBypassTampered: Boolean = false,
    val bypassRoot: Boolean = false,
    val rootBypassTampered: Boolean = false,
    val bypassVirtualEnvironment: Boolean = false,
    val bypassVpn: Boolean = false,
    val vpnBypassTampered: Boolean = false,
    val bypassKeyboardPolicy: Boolean = false,
    val bypassClipboard: Boolean = false,
    val clipboardBypassTampered: Boolean = false,
    val bypassOverlay: Boolean = false,
    val overlayBypassTampered: Boolean = false,
    val bypassGeofence: Boolean = false,
    val geofenceBypassTampered: Boolean = false,
    val bypassFakeLocation: Boolean = false,
    val fakeLocationBypassTampered: Boolean = false,
    val bypassDeviceTime: Boolean = false,
    val deviceTimeBypassTampered: Boolean = false,
    val bypassLocation: Boolean = false,
    val locationBypassTampered: Boolean = false,
    val bypassAppSwitch: Boolean = false,
    val appSwitchBypassTampered: Boolean = false,
    val bypassScreenRecorder: Boolean = false,
    val screenRecorderBypassTampered: Boolean = false,
    val bypassDisplayMirror: Boolean = false,
    val displayMirrorBypassTampered: Boolean = false,
    val bypassMultiWindow: Boolean = false,
    val multiWindowBypassTampered: Boolean = false,
    val bypassReverseEngineering: Boolean = false,
    val reverseEngineeringBypassTampered: Boolean = false,
    val bypassApkIntegrity: Boolean = false,
    val apkIntegrityBypassTampered: Boolean = false,
    val showChecklistDetails: Boolean = false,
    val telegramDiagnosticsEnabled: Boolean = DefaultTelegramDiagnosticsEnabled,
    val cbxReportEnabled: Boolean = DefaultCbxReportEnabled,
    val bypassMigrationResetNotice: Boolean = false
) {
    fun hasAnyBypass(): Boolean {
        return bypassScreenPinning ||
            bypassBluetooth ||
            bypassAccessibility ||
            bypassAdb ||
            bypassRoot ||
            bypassVirtualEnvironment ||
            bypassVpn ||
            bypassKeyboardPolicy ||
            bypassClipboard ||
            bypassOverlay ||
            bypassGeofence ||
            bypassFakeLocation ||
            bypassDeviceTime ||
            bypassAppSwitch ||
            bypassScreenRecorder ||
            bypassDisplayMirror ||
            bypassMultiWindow ||
            bypassReverseEngineering ||
            bypassApkIntegrity
    }

    fun overrideSummary(): String {
        val overrides = mutableListOf<String>()
        if (bypassScreenPinning) overrides.add("screen pinning")
        if (bypassBluetooth) overrides.add("bluetooth")
        if (bypassAccessibility) overrides.add("accessibility")
        if (bypassAdb) overrides.add("adb")
        if (bypassRoot) overrides.add("root")
        if (bypassVirtualEnvironment) overrides.add("virtual env")
        if (bypassVpn) overrides.add("vpn")
        if (bypassKeyboardPolicy) overrides.add("keyboard policy")
        if (bypassClipboard) overrides.add("clipboard")
        if (bypassOverlay) overrides.add("overlay")
        if (bypassGeofence) overrides.add("geofence")
        if (bypassFakeLocation) overrides.add("fake location")
        if (bypassDeviceTime) overrides.add("device time")
        if (bypassAppSwitch) overrides.add("app switch")
        if (bypassScreenRecorder) overrides.add("screen recorder")
        if (bypassDisplayMirror) overrides.add("display mirror")
        if (bypassMultiWindow) overrides.add("multi-window")
        if (bypassReverseEngineering) overrides.add("reverse engineering")
        if (bypassApkIntegrity) overrides.add("apk integrity")
        return overrides.joinToString().ifBlank { "-" }
    }
}

internal fun normalizeExamUserAgent(value: String?): String {
    return value.orEmpty().toHeaderSafeText().ifBlank { DefaultExamUserAgent }
}

internal fun AdminSettings.effectiveExamUserAgent(): String = normalizeExamUserAgent(examUserAgent)

internal fun AdminSettings.usesDefaultExamUserAgent(): Boolean {
    return effectiveExamUserAgent() == DefaultExamUserAgent
}

/**
 * The User-Agent the exam WebView sends: the WebView's own browser User-Agent with the
 * configured marker appended, the way exam servers recognise CBX Lock.
 *
 * The default marker used to swap in the plain WebView User-Agent instead, so a server
 * told to allow `CBXExamLockAndroid` never saw it. A configured value that is a whole
 * browser User-Agent (it starts with `Mozilla/`) is still sent exactly as entered.
 */
internal fun composeExamWebViewUserAgent(
    webViewDefaultUserAgent: String,
    configuredUserAgent: String?
): String {
    val marker = normalizeExamUserAgent(configuredUserAgent)
    if (marker.startsWith("Mozilla/", ignoreCase = true)) {
        return marker
    }
    val base = webViewDefaultUserAgent.toHeaderSafeText()
    return when {
        base.isEmpty() -> marker
        base.contains(marker) -> base
        else -> "$base $marker"
    }
}

/** Blank turns the X-CBX-App-Key header off, as on the exam server ("Kosong"). */
internal fun normalizeExamAppKey(value: String?): String = value.orEmpty().toHeaderSafeText()

internal fun AdminSettings.effectiveExamAppKey(): String = normalizeExamAppKey(examAppKey)

/** HTTP header values cannot carry line breaks or other control characters. */
private fun String.toHeaderSafeText(): String =
    filter { it in ' '..'~' }.trim()

internal fun AdminSettings.directLinkLocationPolicy(): ExamQrLocationPolicy? {
    if (!directLinkLocationPolicySaved) {
        return null
    }
    deserializeExamLocationPolicy(directLinkLocationPolicySerialized)?.let { return it }
    val legacyCircleCenters = if (
        directLinkGeofenceEnabled &&
        directLinkGeofenceCenterLat.isNotBlank() &&
        directLinkGeofenceCenterLng.isNotBlank()
    ) {
        listOf(
            GeofenceVertex(
                latitude = directLinkGeofenceCenterLat,
                longitude = directLinkGeofenceCenterLng
            )
        )
    } else {
        emptyList()
    }
    return ExamQrLocationPolicy(
        shapeType = if (directLinkGeofenceEnabled) {
            GeofenceShapeType.Circle
        } else {
            GeofenceShapeType.Disabled
        },
        centerLat = directLinkGeofenceCenterLat,
        centerLng = directLinkGeofenceCenterLng,
        radiusMeters = directLinkGeofenceRadiusMeters,
        circleCenters = legacyCircleCenters
    )
}

internal fun AdminSettings.withDirectLinkLocationPolicy(
    policy: ExamQrLocationPolicy
): AdminSettings {
    return copy(
        directLinkLocationPolicySaved = true,
        directLinkLocationPolicySerialized = serializeExamLocationPolicy(policy),
        directLinkGeofenceEnabled = policy.geofenceEnabled,
        directLinkGeofenceCenterLat = policy.centerLat,
        directLinkGeofenceCenterLng = policy.centerLng,
        directLinkGeofenceRadiusMeters = policy.radiusMeters
    )
}

internal fun AdminSettings.withoutDirectLinkLocationPolicy(): AdminSettings {
    return copy(
        directLinkLocationPolicySaved = false,
        directLinkLocationPolicySerialized = "",
        directLinkGeofenceEnabled = false,
        directLinkGeofenceCenterLat = "",
        directLinkGeofenceCenterLng = "",
        directLinkGeofenceRadiusMeters = ""
    )
}
internal enum class ExamKeyboardPolicy {
    Allow,
    Block
}

internal data class ExamKeyboardRule(
    val packageName: String,
    val policy: ExamKeyboardPolicy,
    val note: String
)
