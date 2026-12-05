package com.coblax.examlock.persistence

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.coblax.examlock.CriticalGateResolution
import com.coblax.examlock.GateKey
import com.coblax.examlock.GateKeys
import com.coblax.examlock.ScreenPinningBypassResolver
import com.coblax.examlock.ScreenPinningBypassState
import com.coblax.examlock.SecureStrings
import com.coblax.examlock.config.AdminKeyCustomQrSaveToDirectLinkEnabled
import com.coblax.examlock.config.AdminKeyCustomQrSecurityBypassEnabled
import com.coblax.examlock.config.AdminKeyDirectLinkGeofenceCenterLat
import com.coblax.examlock.config.AdminKeyDirectLinkGeofenceCenterLng
import com.coblax.examlock.config.AdminKeyDirectLinkGeofenceEnabled
import com.coblax.examlock.config.AdminKeyDirectLinkGeofenceRadiusMeters
import com.coblax.examlock.config.AdminKeyDirectLinkLocationPolicySaved
import com.coblax.examlock.config.AdminKeyDirectLinkLocationPolicySerialized
import com.coblax.examlock.config.AdminKeyExamAppKey
import com.coblax.examlock.config.AdminKeyExamUserAgent
import com.coblax.examlock.config.AdminKeyFastExamLabel
import com.coblax.examlock.config.AdminKeyFastExamUrl
import com.coblax.examlock.config.AdminKeyLowRamProfileOverride
import com.coblax.examlock.config.AdminKeyOfficialApkUrl
import com.coblax.examlock.config.AdminKeyShowChecklistDetails
import com.coblax.examlock.config.AdminKeyCbxReportEnabled
import com.coblax.examlock.config.AdminKeyTelegramDiagnosticsEnabled
import com.coblax.examlock.config.DefaultCbxReportEnabled
import com.coblax.examlock.config.DefaultTelegramDiagnosticsEnabled
import com.coblax.examlock.config.AdminPreferencesName
import com.coblax.examlock.config.DefaultExamUserAgent
import com.coblax.examlock.config.FastExamName
import com.coblax.examlock.config.UiLanguagePreferenceKey
import com.coblax.examlock.config.UiThemeModePreferenceKey
import com.coblax.examlock.config.UiPreferencesName
import com.coblax.examlock.model.AdminSettings
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.model.UiLanguage
import com.coblax.examlock.model.effectiveExamAppKey
import com.coblax.examlock.model.effectiveExamUserAgent
import com.coblax.examlock.model.normalizeExamAppKey
import com.coblax.examlock.model.normalizeExamUserAgent
import com.coblax.examlock.lowRamProfileOverrideToRaw
import com.coblax.examlock.parseLowRamProfileOverride

internal object AdminSettingsPersistenceLock {
}

internal fun Context.readSavedUiLanguage(): UiLanguage {
    val savedCode = getSharedPreferences(UiPreferencesName, Context.MODE_PRIVATE)
        .getString(UiLanguagePreferenceKey, UiLanguage.English.code)
    return UiLanguage.entries.firstOrNull { it.code == savedCode } ?: UiLanguage.English
}

internal fun Context.saveUiLanguage(language: UiLanguage) {
    getSharedPreferences(UiPreferencesName, Context.MODE_PRIVATE).edit {
        putString(UiLanguagePreferenceKey, language.code)
    }
}

internal fun Context.readSavedThemeMode(): ThemeMode {
    val savedCode = getSharedPreferences(UiPreferencesName, Context.MODE_PRIVATE)
        .getString(UiThemeModePreferenceKey, ThemeMode.System.code)
    return ThemeMode.entries.firstOrNull { it.code == savedCode } ?: ThemeMode.System
}

internal fun Context.saveThemeMode(mode: ThemeMode) {
    getSharedPreferences(UiPreferencesName, Context.MODE_PRIVATE).edit {
        putString(UiThemeModePreferenceKey, mode.code)
    }
}

internal data class HomeAdminSettings(
    val fastExamUrl: String = SecureStrings.fastExamUrl,
    val fastExamLabel: String = FastExamName,
    val telegramDiagnosticsEnabled: Boolean = DefaultTelegramDiagnosticsEnabled
)

internal fun Context.readHomeAdminSettings(): HomeAdminSettings {
    val preferences = getSharedPreferences(AdminPreferencesName, Context.MODE_PRIVATE)
    return HomeAdminSettings(
        fastExamUrl = SecureStrings.resolveSavedFastExamUrl(
            preferences.getString(AdminKeyFastExamUrl, null)
        ),
        fastExamLabel = preferences.getString(AdminKeyFastExamLabel, FastExamName)
            ?: FastExamName,
        telegramDiagnosticsEnabled = preferences.getBoolean(
            AdminKeyTelegramDiagnosticsEnabled, DefaultTelegramDiagnosticsEnabled
        )
    )
}

internal fun Context.readAdminSettings(): AdminSettings {
    val preferences = getSharedPreferences(AdminPreferencesName, Context.MODE_PRIVATE)
    val bypassSnapshot = BypassStorageRepository.read(this)
    val screenPinningBypassResolution = bypassSnapshot.resolveCritical(GateKeys.ScreenPinning)
    val screenPinningBypassState = ScreenPinningBypassResolver.stateOf(
        enabled = screenPinningBypassResolution.enabled,
        tampered = screenPinningBypassResolution.tampered
    )
    val accessibilityBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Accessibility)
    val adbBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Adb)
    val rootBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Root)
    val clipboardBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Clipboard)
    val overlayBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Overlay)
    val geofenceBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Geofence)
    val fakeLocationBypassResolution = bypassSnapshot.resolveCritical(GateKeys.FakeLocation)
    val deviceTimeBypassResolution = bypassSnapshot.resolveCritical(GateKeys.DeviceTime)
    val appSwitchBypassResolution = bypassSnapshot.resolveCritical(GateKeys.AppSwitch)
    val vpnBypassResolution = bypassSnapshot.resolveCritical(GateKeys.Vpn)
    val screenRecorderBypassResolution = bypassSnapshot.resolveCritical(GateKeys.ScreenRecorder)
    val displayMirrorBypassResolution = bypassSnapshot.resolveCritical(GateKeys.DisplayMirror)
    val multiWindowBypassResolution = bypassSnapshot.resolveCritical(GateKeys.MultiWindow)
    val reverseEngineeringBypassResolution =
        bypassSnapshot.resolveCritical(GateKeys.ReverseEngineering)
    val apkIntegrityBypassResolution = bypassSnapshot.resolveCritical(GateKeys.ApkIntegrity)
    return AdminSettings(
        fastExamUrl = SecureStrings.resolveSavedFastExamUrl(
            preferences.getString(AdminKeyFastExamUrl, null)
        ),
        fastExamLabel = preferences.getString(AdminKeyFastExamLabel, FastExamName) ?: FastExamName,
        officialApkUrl = preferences.getString(AdminKeyOfficialApkUrl, "") ?: "",
        examUserAgent = normalizeExamUserAgent(
            preferences.getString(AdminKeyExamUserAgent, DefaultExamUserAgent)
        ),
        examAppKey = normalizeExamAppKey(
            preferences.getString(AdminKeyExamAppKey, SecureStrings.defaultExamAppKey)
        ),
        lowRamProfileOverride = parseLowRamProfileOverride(
            preferences.getString(AdminKeyLowRamProfileOverride, null)
        ),
        directLinkLocationPolicySaved = preferences.getBoolean(
            AdminKeyDirectLinkLocationPolicySaved,
            false
        ),
        directLinkLocationPolicySerialized = preferences.getString(
            AdminKeyDirectLinkLocationPolicySerialized,
            ""
        ) ?: "",
        directLinkGeofenceEnabled = preferences.getBoolean(AdminKeyDirectLinkGeofenceEnabled, false),
        directLinkGeofenceCenterLat = preferences.getString(
            AdminKeyDirectLinkGeofenceCenterLat,
            ""
        ) ?: "",
        directLinkGeofenceCenterLng = preferences.getString(
            AdminKeyDirectLinkGeofenceCenterLng,
            ""
        ) ?: "",
        directLinkGeofenceRadiusMeters = preferences.getString(
            AdminKeyDirectLinkGeofenceRadiusMeters,
            ""
        ) ?: "",
        customQrSaveToDirectLinkEnabled = preferences.getBoolean(
            AdminKeyCustomQrSaveToDirectLinkEnabled,
            true
        ),
        customQrSecurityBypassEnabled = preferences.getBoolean(
            AdminKeyCustomQrSecurityBypassEnabled,
            false
        ),
        bypassScreenPinning = screenPinningBypassState == ScreenPinningBypassState.Active,
        screenPinningBypassTampered = screenPinningBypassState == ScreenPinningBypassState.Tampered,
        bypassBluetooth = bypassSnapshot.isEnabled(GateKeys.Bluetooth.id),
        bypassAccessibility = accessibilityBypassResolution.enabled,
        accessibilityBypassTampered = accessibilityBypassResolution.tampered,
        bypassAdb = adbBypassResolution.enabled,
        adbBypassTampered = adbBypassResolution.tampered,
        bypassRoot = rootBypassResolution.enabled,
        rootBypassTampered = rootBypassResolution.tampered,
        bypassVirtualEnvironment = bypassSnapshot.isEnabled(GateKeys.VirtualEnv.id),
        bypassVpn = vpnBypassResolution.enabled,
        vpnBypassTampered = vpnBypassResolution.tampered,
        bypassKeyboardPolicy = bypassSnapshot.isEnabled(GateKeys.KeyboardPolicy.id),
        bypassClipboard = clipboardBypassResolution.enabled,
        clipboardBypassTampered = clipboardBypassResolution.tampered,
        bypassOverlay = overlayBypassResolution.enabled,
        overlayBypassTampered = overlayBypassResolution.tampered,
        bypassGeofence = geofenceBypassResolution.enabled,
        geofenceBypassTampered = geofenceBypassResolution.tampered,
        bypassFakeLocation = fakeLocationBypassResolution.enabled,
        fakeLocationBypassTampered = fakeLocationBypassResolution.tampered,
        bypassDeviceTime = deviceTimeBypassResolution.enabled,
        deviceTimeBypassTampered = deviceTimeBypassResolution.tampered,
        bypassLocation = geofenceBypassResolution.enabled || fakeLocationBypassResolution.enabled,
        locationBypassTampered = geofenceBypassResolution.tampered || fakeLocationBypassResolution.tampered,
        bypassAppSwitch = appSwitchBypassResolution.enabled,
        appSwitchBypassTampered = appSwitchBypassResolution.tampered,
        bypassScreenRecorder = screenRecorderBypassResolution.enabled,
        screenRecorderBypassTampered = screenRecorderBypassResolution.tampered,
        bypassDisplayMirror = displayMirrorBypassResolution.enabled,
        displayMirrorBypassTampered = displayMirrorBypassResolution.tampered,
        bypassMultiWindow = multiWindowBypassResolution.enabled,
        multiWindowBypassTampered = multiWindowBypassResolution.tampered,
        bypassReverseEngineering = reverseEngineeringBypassResolution.enabled,
        reverseEngineeringBypassTampered = reverseEngineeringBypassResolution.tampered,
        bypassApkIntegrity = apkIntegrityBypassResolution.enabled,
        apkIntegrityBypassTampered = apkIntegrityBypassResolution.tampered,
        showChecklistDetails = preferences.getBoolean(AdminKeyShowChecklistDetails, false),
        telegramDiagnosticsEnabled = preferences.getBoolean(AdminKeyTelegramDiagnosticsEnabled, DefaultTelegramDiagnosticsEnabled),
        cbxReportEnabled = preferences.getBoolean(AdminKeyCbxReportEnabled, DefaultCbxReportEnabled),
        bypassMigrationResetNotice = bypassSnapshot.migrationResetNotice
    )
}

private fun BypassStorageReadResult.resolveCritical(key: GateKey): CriticalGateResolution {
    return CriticalGateResolution(
        enabled = if (tampered) false else isEnabled(key.id),
        tampered = tampered
    )
}

internal fun Context.saveAdminSettings(settings: AdminSettings) {
    val normalized = settings.normalizedForAdminPersistence()
    synchronized(AdminSettingsPersistenceLock) {
        getSharedPreferences(AdminPreferencesName, Context.MODE_PRIVATE)
            .edit()
            .putOrdinaryAdminSettings(normalized)
            .apply()
        AdminBypassController.persistBypassSettings(this, normalized)
    }
}

/**
 * Synchronous ordinary-settings write used by explicit Admin apply and confirmed QR saves.
 *
 * This deliberately excludes the authenticated bypass envelope. Callers that intend to change
 * bypasses must go through [applyAdminSettingsExplicitly].
 */
@SuppressLint("ApplySharedPref")
internal fun Context.commitOrdinaryAdminSettings(settings: AdminSettings): Boolean {
    val normalized = settings.normalizedForAdminPersistence()
    return synchronized(AdminSettingsPersistenceLock) {
        getSharedPreferences(AdminPreferencesName, Context.MODE_PRIVATE)
            .edit()
            .putOrdinaryAdminSettings(normalized)
            .commit()
    }
}

internal fun Context.commitOrdinaryAdminSettingsAndReadBack(
    settings: AdminSettings
): AdminSettings? {
    val normalized = settings.normalizedForAdminPersistence()
    return synchronized(AdminSettingsPersistenceLock) {
        if (!commitOrdinaryAdminSettings(normalized)) {
            return@synchronized null
        }
        readAdminSettings().takeIf { reloaded ->
            reloaded.persistedSnapshot().ordinary ==
                normalized.persistedSnapshot().ordinary
        }
    }
}

private fun SharedPreferences.Editor.putOrdinaryAdminSettings(
    settings: AdminSettings
): SharedPreferences.Editor {
    return putString(AdminKeyFastExamUrl, settings.fastExamUrl)
        .putString(AdminKeyFastExamLabel, settings.fastExamLabel)
        .putString(AdminKeyOfficialApkUrl, settings.officialApkUrl)
        .putString(AdminKeyExamUserAgent, settings.effectiveExamUserAgent())
        .putString(AdminKeyExamAppKey, settings.effectiveExamAppKey())
        .putString(
            AdminKeyLowRamProfileOverride,
            lowRamProfileOverrideToRaw(settings.lowRamProfileOverride)
        )
        .putBoolean(AdminKeyDirectLinkLocationPolicySaved, settings.directLinkLocationPolicySaved)
        .putString(
            AdminKeyDirectLinkLocationPolicySerialized,
            settings.directLinkLocationPolicySerialized
        )
        .putBoolean(AdminKeyDirectLinkGeofenceEnabled, settings.directLinkGeofenceEnabled)
        .putString(AdminKeyDirectLinkGeofenceCenterLat, settings.directLinkGeofenceCenterLat)
        .putString(AdminKeyDirectLinkGeofenceCenterLng, settings.directLinkGeofenceCenterLng)
        .putString(
            AdminKeyDirectLinkGeofenceRadiusMeters,
            settings.directLinkGeofenceRadiusMeters
        )
        .putBoolean(
            AdminKeyCustomQrSaveToDirectLinkEnabled,
            settings.customQrSaveToDirectLinkEnabled
        )
        .putBoolean(
            AdminKeyCustomQrSecurityBypassEnabled,
            settings.customQrSecurityBypassEnabled
        )
        .putBoolean(AdminKeyShowChecklistDetails, settings.showChecklistDetails)
        .putBoolean(AdminKeyTelegramDiagnosticsEnabled, settings.telegramDiagnosticsEnabled)
        .putBoolean(AdminKeyCbxReportEnabled, settings.cbxReportEnabled)
}
