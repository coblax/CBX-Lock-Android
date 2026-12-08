package com.coblax.examlock.ui.preparation

import com.coblax.examlock.AccessibilityInspectionResult
import com.coblax.examlock.BuildConfig
import com.coblax.examlock.DpcProtectionTier
import com.coblax.examlock.config.AllowedExamKeyboardPackages
import com.coblax.examlock.config.AllowedSystemKeyboardPackagePrefixes
import com.coblax.examlock.config.BlockedExamKeyboardPackages
import com.coblax.examlock.config.EmulatorPackagePrefixes
import com.coblax.examlock.config.MagiskIndicatorPaths
import com.coblax.examlock.config.RiskyAccessibilityKeywords
import com.coblax.examlock.config.RootBinaryIndicatorPaths
import com.coblax.examlock.config.RootPackageNames
import com.coblax.examlock.config.SuspiciousKeyboardPackageTokens
import com.coblax.examlock.config.TrustedOemKeyboardManufacturers
import com.coblax.examlock.config.VirtualFingerprintTokens
import com.coblax.examlock.config.VirtualHardwareTokens
import com.coblax.examlock.config.VirtualManufacturerTokens
import com.coblax.examlock.config.VirtualModelTokens
import com.coblax.examlock.config.VirtualProductTokens
import com.coblax.examlock.config.VirtualQemuFiles
import com.coblax.examlock.accessibilityBlockingCauseText
import com.coblax.examlock.accessibilityBlockingFixText
import com.coblax.examlock.accessibilityServiceFriendlySummary
import com.coblax.examlock.diagnosticLabel
import com.coblax.examlock.model.UiLanguage

internal data class PreparationChecklistDetailText(
    val keyboardDetail: String?,
    val bluetoothDetail: String?,
    val accessibilityDetail: String?,
    val overlayDetail: String?,
    val developerDetail: String?,
    val rootDetail: String?,
    val signatureDetail: String?,
    val virtualEnvironmentDetail: String?,
    val clipboardDetail: String?,
    val screenPinningDetail: String?,
    val accessibilityGuardDetail: String?,
    val appSwitchDetail: String?
)

internal fun preparationDetailOrNull(
    showChecklistDetails: Boolean,
    uiLanguage: UiLanguage,
    english: () -> String,
    indonesian: () -> String
): String? {
    if (!showChecklistDetails) {
        return null
    }
    return if (uiLanguage == UiLanguage.English) english() else indonesian()
}

internal fun buildPreparationChecklistDetailText(
    state: PreparationScreenState,
    uiLanguage: UiLanguage,
    accessibilityInspection: AccessibilityInspectionResult,
    accessibilityGuardEnabled: Boolean,
    activeCategory: PreparationCategory? = null
): PreparationChecklistDetailText = with(state) {
    fun shouldBuildFor(category: PreparationCategory): Boolean =
        activeCategory == null || activeCategory == category
    val enabledAccessibilityPackages =
        if (showChecklistDetails) accessibilityInspection.activePackages else emptyList()
    val allowedAccessibilityServices =
        if (showChecklistDetails) accessibilityInspection.allowedServiceComponents else emptyList()
    val allowedAccessibilityPackages =
        if (showChecklistDetails) accessibilityInspection.allowedPackages else emptyList()
    val effectiveAccessibilityPackages =
        if (showChecklistDetails) accessibilityInspection.effectivePackages else emptyList()
    val riskyAccessibilityPackages =
        if (showChecklistDetails) accessibilityInspection.riskyPackages else emptyList()
    fun preparationDetailOrNull(english: () -> String, indonesian: () -> String): String? =
        preparationDetailOrNull(showChecklistDetails, uiLanguage, english, indonesian)
    val keyboardDetail = if (shouldBuildFor(PreparationCategory.DeviceSetup)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- Default input method package from Settings.Secure.DEFAULT_INPUT_METHOD\n" +
            "- Allowlist packages: ${preparationListSummary(AllowedExamKeyboardPackages)}\n" +
            "- Blocklist packages: ${preparationListSummary(BlockedExamKeyboardPackages)}\n" +
            "- Suspicious tokens: ${preparationListSummary(SuspiciousKeyboardPackageTokens)}\n" +
            "- Must be system app OR trusted OEM keyboard\n" +
            "- Allowed system prefixes: ${preparationListSummary(AllowedSystemKeyboardPackagePrefixes)}\n" +
            "- Trusted OEMs: ${preparationListSummary(TrustedOemKeyboardManufacturers)}\n" +
            "Impact:\n" +
            "- Not allowed -> fallback to internal keyboard\n" +
            "- If keyboard changes during exam -> violation + alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- Paket input method default dari Settings.Secure.DEFAULT_INPUT_METHOD\n" +
            "- Allowlist paket: ${preparationListSummary(AllowedExamKeyboardPackages)}\n" +
            "- Blocklist paket: ${preparationListSummary(BlockedExamKeyboardPackages)}\n" +
            "- Token mencurigakan: ${preparationListSummary(SuspiciousKeyboardPackageTokens)}\n" +
            "- Harus aplikasi sistem ATAU keyboard OEM tepercaya\n" +
            "- Prefix sistem yang diizinkan: ${preparationListSummary(AllowedSystemKeyboardPackagePrefixes)}\n" +
            "- OEM tepercaya: ${preparationListSummary(TrustedOemKeyboardManufacturers)}\n" +
            "Dampak:\n" +
            "- Tidak diizinkan -> fallback ke keyboard internal\n" +
            "- Jika berubah saat ujian -> pelanggaran + alarm"
        }
    ) else null
    val bluetoothDetail = if (shouldBuildFor(PreparationCategory.DeviceSetup)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- Bluetooth on/off status from Android system settings\n" +
            "- System setting observer and a one-second runtime recheck\n" +
            "Impact:\n" +
            "- Start blocked if Bluetooth is enabled or its state cannot be verified\n" +
            "- If enabled during exam -> violation + alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- Status hidup/mati Bluetooth dari pengaturan sistem Android\n" +
            "- Pemantauan perubahan pengaturan dan pemeriksaan ulang setiap detik\n" +
            "Dampak:\n" +
            "- Mulai ujian diblokir jika Bluetooth aktif atau statusnya belum dapat dipastikan\n" +
            "- Jika aktif saat ujian -> pelanggaran + alarm"
        }
    ) else null
    val accessibilityActionDetail = if (
        shouldBuildFor(PreparationCategory.RuntimeInteraction) &&
        !bypassAccessibility &&
        accessibilityInspection.blockingServiceActive
    ) {
        accessibilityBlockingCauseText(accessibilityInspection, uiLanguage) +
            "\n" +
            accessibilityBlockingFixText(accessibilityInspection, uiLanguage)
    } else {
        null
    }
    val accessibilityAuditDetail = if (shouldBuildFor(PreparationCategory.RuntimeInteraction)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- AccessibilityManager.isEnabled\n" +
            "- Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES not empty\n" +
            "- Likely active service: ${
                accessibilityServiceFriendlySummary(
                    accessibilityInspection.effectiveServiceComponents,
                    includePackage = true
                )
            }\n" +
            "- Active packages: ${preparationListSummary(enabledAccessibilityPackages)}\n" +
            "- Allowed services: ${preparationListSummary(allowedAccessibilityServices)}\n" +
            "- Allowed packages: ${preparationListSummary(allowedAccessibilityPackages)}\n" +
            "- Effective packages after allowlist: ${preparationListSummary(effectiveAccessibilityPackages)}\n" +
            "- Risky keywords: ${preparationListSummary(RiskyAccessibilityKeywords)}\n" +
            "- Risky packages matched: ${preparationListSummary(riskyAccessibilityPackages)}\n" +
            "Common causes:\n" +
            "- Select to Speak, TalkBack, Switch Access, Voice Access\n" +
            "- Auto clicker, app lock, antivirus/cleaner, floating menu, or OEM assistant service\n" +
            "Impact:\n" +
            "- Start blocked if accessibility service active\n" +
            "- If enabled during exam -> warning + alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- AccessibilityManager.isEnabled\n" +
            "- Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES tidak kosong\n" +
            "- Kemungkinan service aktif: ${
                accessibilityServiceFriendlySummary(
                    accessibilityInspection.effectiveServiceComponents,
                    includePackage = true
                )
            }\n" +
            "- Paket aktif: ${preparationListSummary(enabledAccessibilityPackages)}\n" +
            "- Service yang diizinkan: ${preparationListSummary(allowedAccessibilityServices)}\n" +
            "- Paket yang diizinkan: ${preparationListSummary(allowedAccessibilityPackages)}\n" +
            "- Paket efektif setelah allowlist: ${preparationListSummary(effectiveAccessibilityPackages)}\n" +
            "- Keyword berisiko: ${preparationListSummary(RiskyAccessibilityKeywords)}\n" +
            "- Paket berisiko terdeteksi: ${preparationListSummary(riskyAccessibilityPackages)}\n" +
            "Kemungkinan penyebab:\n" +
            "- Select to Speak/Pilih untuk Diucapkan, TalkBack, Akses Tombol/Switch Access, Voice Access\n" +
            "- Auto clicker, app lock, antivirus/cleaner, floating menu, atau service bantuan bawaan vendor\n" +
            "Dampak:\n" +
            "- Mulai ujian diblokir jika aksesibilitas aktif\n" +
            "- Jika aktif saat ujian -> peringatan + alarm"
        }
    ) else null
    val accessibilityDetail = appendPreparationAuditDetail(
        actionDetail = accessibilityActionDetail,
        auditDetail = accessibilityAuditDetail
    )
    val overlayDetail = if (shouldBuildFor(PreparationCategory.RuntimeInteraction)) preparationDetailOrNull(
        english = {
        val dpcStatus = runtimeSecurity.dpcRuntimeStatus
        val dpcImpact = when (dpcStatus.protectionTier) {
            DpcProtectionTier.None -> "Legacy/normal APK mode: floating apps cannot be fully blocked before Android 12."
            DpcProtectionTier.NormalApk -> "Android 12+ normal APK mode: setHideOverlayWindows shield is available."
            DpcProtectionTier.LegacyDpcAndroid7 -> "Android 7 Device Owner mode: Lock Task is available, but DISALLOW_CREATE_WINDOWS is unsupported."
            DpcProtectionTier.DpcOverlayRestricted -> "Device Owner mode: DISALLOW_CREATE_WINDOWS can be applied during exam."
            DpcProtectionTier.DpcOverlayRestrictedWithShield -> "Best mode: Device Owner restriction and Android overlay shield can run together."
        }
        "Checked:\n" +
            "- Confirmed signal: obscured/partially obscured touch on SecureExamWebView\n" +
            "- Warning-only signal: exam window focus loss while app stays visible\n" +
            "- Heuristic signal: active accessibility service\n" +
            "- Overlay shield supported: ${if (overlayRiskResult.shieldStatus.supported) "Yes" else "No"}\n" +
            "- Overlay shield requested: ${if (overlayRiskResult.shieldStatus.requested) "Yes" else "No"}\n" +
            "- Overlay shield active: ${if (overlayRiskResult.shieldStatus.active) "Yes" else "No"}\n" +
            "- Overlay shield last apply result: ${
                overlayRiskResult.shieldStatus.lastApplySucceeded?.let { if (it) "success" else "failed" } ?: "unsupported"
            }\n" +
            "- Overlay shield last apply time: ${overlayRiskResult.shieldStatus.lastApplyAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Risky accessibility keywords: ${preparationListSummary(RiskyAccessibilityKeywords)}\n" +
            "- Risky accessibility packages: ${preparationListSummary(overlayRiskResult.riskyAccessibilityPackages)}\n" +
            "- Overlay signals: ${preparationListSummary(overlayRiskResult.signals.map { it.diagnosticLabel() })}\n" +
            "- Overlay violations: ${overlayRiskResult.violationCount}\n" +
            "- Last trigger: ${overlayRiskResult.lastTrigger?.ifBlank { "-" } ?: "-"}\n" +
            "- Last timestamp: ${overlayRiskResult.lastDetectedAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Last context: ${overlayRiskResult.lastContext?.ifBlank { "-" } ?: "-"}\n" +
            "- DPC enrollment: ${dpcStatus.enrollmentLabel()}\n" +
            "- DPC device owner: ${if (dpcStatus.deviceOwner) "Yes" else "No"}\n" +
            "- DPC admin active: ${if (dpcStatus.adminActive) "Yes" else "No"}\n" +
            "- DPC lock task allowlisted: ${if (dpcStatus.lockTaskPermitted) "Yes" else "No"}\n" +
            "- DPC create-windows restriction supported: ${if (dpcStatus.createWindowsRestrictionSupported) "Yes" else "No"}\n" +
            "- DPC create-windows restriction active: ${if (dpcStatus.createWindowsRestrictionActive) "Yes" else "No"}\n" +
            "- DPC protection tier: ${dpcStatus.protectionTier.diagnosticLabel()}\n" +
            "- DPC enrollment command: adb shell dpm set-device-owner ${BuildConfig.APPLICATION_ID}/.CbxDeviceAdminReceiver\n" +
            "Impact:\n" +
            "- Heuristic risk only updates warning status and quick fixes\n" +
            "- Window focus loss is warning-only because keyboards and OEM system UI often trigger it\n" +
            "- Confirmed fully obscured touch or app-switch confirmation triggers alarm + acknowledge dialog\n" +
            "- $dpcImpact"
        },
        indonesian = {
        val dpcStatus = runtimeSecurity.dpcRuntimeStatus
        val dpcImpact = when (dpcStatus.protectionTier) {
            DpcProtectionTier.None -> "Mode APK biasa/legacy: floating app tidak bisa diblokir sepenuhnya sebelum Android 12."
            DpcProtectionTier.NormalApk -> "Mode APK biasa Android 12+: shield setHideOverlayWindows tersedia."
            DpcProtectionTier.LegacyDpcAndroid7 -> "Mode Device Owner Android 7: Lock Task tersedia, tetapi DISALLOW_CREATE_WINDOWS belum didukung."
            DpcProtectionTier.DpcOverlayRestricted -> "Mode Device Owner: DISALLOW_CREATE_WINDOWS bisa diterapkan saat ujian."
            DpcProtectionTier.DpcOverlayRestrictedWithShield -> "Mode terbaik: restriction Device Owner dan overlay shield Android bisa aktif bersama."
        }
        "Dicek:\n" +
            "- Sinyal terkonfirmasi: touch obscured/partially obscured pada SecureExamWebView\n" +
            "- Sinyal warning-only: fokus jendela ujian hilang saat app masih terlihat\n" +
            "- Sinyal heuristik: accessibility service aktif\n" +
            "- Overlay shield didukung: ${if (overlayRiskResult.shieldStatus.supported) "Ya" else "Tidak"}\n" +
            "- Overlay shield diminta aktif: ${if (overlayRiskResult.shieldStatus.requested) "Ya" else "Tidak"}\n" +
            "- Overlay shield aktif: ${if (overlayRiskResult.shieldStatus.active) "Ya" else "Tidak"}\n" +
            "- Hasil apply overlay shield terakhir: ${
                overlayRiskResult.shieldStatus.lastApplySucceeded?.let { if (it) "berhasil" else "gagal" } ?: "tidak didukung"
            }\n" +
            "- Waktu apply overlay shield terakhir: ${overlayRiskResult.shieldStatus.lastApplyAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Keyword accessibility berisiko: ${preparationListSummary(RiskyAccessibilityKeywords)}\n" +
            "- Paket accessibility berisiko: ${preparationListSummary(overlayRiskResult.riskyAccessibilityPackages)}\n" +
            "- Sinyal overlay: ${preparationListSummary(overlayRiskResult.signals.map { it.diagnosticLabel() })}\n" +
            "- Jumlah pelanggaran overlay: ${overlayRiskResult.violationCount}\n" +
            "- Trigger terakhir: ${overlayRiskResult.lastTrigger?.ifBlank { "-" } ?: "-"}\n" +
            "- Waktu terakhir: ${overlayRiskResult.lastDetectedAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Konteks terakhir: ${overlayRiskResult.lastContext?.ifBlank { "-" } ?: "-"}\n" +
            "- Enrollment DPC: ${dpcStatus.enrollmentLabel()}\n" +
            "- DPC device owner: ${if (dpcStatus.deviceOwner) "Ya" else "Tidak"}\n" +
            "- DPC admin aktif: ${if (dpcStatus.adminActive) "Ya" else "Tidak"}\n" +
            "- DPC lock task allowlisted: ${if (dpcStatus.lockTaskPermitted) "Ya" else "Tidak"}\n" +
            "- DPC create-windows restriction didukung: ${if (dpcStatus.createWindowsRestrictionSupported) "Ya" else "Tidak"}\n" +
            "- DPC create-windows restriction aktif: ${if (dpcStatus.createWindowsRestrictionActive) "Ya" else "Tidak"}\n" +
            "- Tier proteksi DPC: ${dpcStatus.protectionTier.diagnosticLabel()}\n" +
            "- Perintah enrollment DPC: adb shell dpm set-device-owner ${BuildConfig.APPLICATION_ID}/.CbxDeviceAdminReceiver\n" +
            "Dampak:\n" +
            "- Risiko heuristik hanya mengubah status warning dan quick fix\n" +
            "- Focus-loss warning-only karena keyboard dan system UI vendor sering memicunya\n" +
            "- Fully obscured touch atau konfirmasi app-switch memicu alarm + dialog acknowledge\n" +
            "- $dpcImpact"
        }
    ) else null
    val developerDetail = if (shouldBuildFor(PreparationCategory.DeviceIntegrity)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- Settings.Global.DEVELOPMENT_SETTINGS_ENABLED = ${adbInspection.developerOptionsRawValue}\n" +
            "- Settings.Global.ADB_ENABLED = ${adbInspection.adbRawValue}\n" +
            "- Settings.Global.adb_wifi_enabled = ${adbInspection.wirelessAdbRawValue}\n" +
            "- ro.adb.secure = ${adbInspection.adbSecureProperty}\n" +
            "- Integrity hint = ${adbInspection.integrityHintSummary}\n" +
            "Impact:\n" +
            "- Start blocked if USB ADB or Wireless ADB enabled (Developer Mode alone is allowed)\n" +
            "- If enabled during exam -> warning + alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- Settings.Global.DEVELOPMENT_SETTINGS_ENABLED = ${adbInspection.developerOptionsRawValue}\n" +
            "- Settings.Global.ADB_ENABLED = ${adbInspection.adbRawValue}\n" +
            "- Settings.Global.adb_wifi_enabled = ${adbInspection.wirelessAdbRawValue}\n" +
            "- ro.adb.secure = ${adbInspection.adbSecureProperty}\n" +
            "- Hint integritas = ${adbInspection.integrityHintSummary}\n" +
            "Dampak:\n" +
            "- Mulai ujian diblokir jika USB ADB atau Wireless ADB aktif (Developer Mode saja diizinkan)\n" +
            "- Jika aktif saat ujian -> peringatan + alarm"
        }
    ) else null
    val rootDetail = if (shouldBuildFor(PreparationCategory.DeviceIntegrity)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- Build tags contain test-keys\n" +
            "- su/busybox paths: ${preparationListSummary(RootBinaryIndicatorPaths)}\n" +
            "- Root app packages: ${preparationListSummary(RootPackageNames)}\n" +
            "- Magisk paths: ${preparationListSummary(MagiskIndicatorPaths)}\n" +
            "- Zygisk detection: /data/adb/zygisk or /proc/self/maps scan\n" +
            "- Bootloader state from ro.boot.verifiedbootstate, ro.boot.vbmeta.device_state, ro.boot.flash.locked\n" +
            "- Dangerous props: ro.debuggable, ro.secure, ro.adb.secure, ro.build.type\n" +
            "- SELinux enabled/enforced\n" +
            "- Current primary indicator: ${rootSecurityStatus.primaryIndicatorLabel}\n" +
            "- Current evidence summary: ${rootSecurityStatus.evidenceSummary}\n" +
            "Impact:\n" +
            "- Start blocked if root indicators found\n" +
            "- If detected during exam -> warning + alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- Build tags mengandung test-keys\n" +
            "- Path su/busybox: ${preparationListSummary(RootBinaryIndicatorPaths)}\n" +
            "- Paket aplikasi root: ${preparationListSummary(RootPackageNames)}\n" +
            "- Path Magisk: ${preparationListSummary(MagiskIndicatorPaths)}\n" +
            "- Deteksi Zygisk: /data/adb/zygisk atau scan /proc/self/maps\n" +
            "- Status bootloader dari ro.boot.verifiedbootstate, ro.boot.vbmeta.device_state, ro.boot.flash.locked\n" +
            "- Properti berbahaya: ro.debuggable, ro.secure, ro.adb.secure, ro.build.type\n" +
            "- Status SELinux enabled/enforced\n" +
            "- Indikator utama saat ini: ${rootSecurityStatus.primaryIndicatorLabel}\n" +
            "- Ringkasan bukti saat ini: ${rootSecurityStatus.evidenceSummary}\n" +
            "Dampak:\n" +
            "- Mulai ujian diblokir jika indikator root ditemukan\n" +
            "- Jika terdeteksi saat ujian -> peringatan + alarm"
        }
    ) else null
    val signatureDetail = if (shouldBuildFor(PreparationCategory.DeviceIntegrity)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- SHA-256 fingerprint of signing certificate\n" +
            "- Expected fingerprints: release (and debug when BuildConfig.DEBUG)\n" +
            "Impact:\n" +
            "- Mismatch blocks start and prompts reinstall official APK"
        },
        indonesian = {
        "Dicek:\n" +
            "- Fingerprint SHA-256 sertifikat penandatangan APK\n" +
            "- Fingerprint expected: rilis (dan debug saat BuildConfig.DEBUG)\n" +
            "Dampak:\n" +
            "- Tidak cocok -> blok mulai ujian dan sarankan reinstall APK resmi"
        }
    ) else null
    val virtualEnvironmentDetail = if (shouldBuildFor(PreparationCategory.DeviceIntegrity)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- Build.FINGERPRINT tokens: ${preparationListSummary(VirtualFingerprintTokens)}\n" +
            "- Build.MODEL tokens: ${preparationListSummary(VirtualModelTokens)}\n" +
            "- Build.MANUFACTURER tokens: ${preparationListSummary(VirtualManufacturerTokens)}\n" +
            "- Build.BRAND/DEVICE generic prefix\n" +
            "- Build.PRODUCT tokens: ${preparationListSummary(VirtualProductTokens)}\n" +
            "- Build.HARDWARE tokens: ${preparationListSummary(VirtualHardwareTokens)}\n" +
            "- x86 ABIs in Build.SUPPORTED_ABIS\n" +
            "- ro.kernel.qemu=1\n" +
            "- QEMU files: ${preparationListSummary(VirtualQemuFiles)}\n" +
            "- Emulator package prefixes: ${preparationListSummary(EmulatorPackagePrefixes)}\n" +
            "Impact:\n" +
            "- Start blocked if emulator/VM detected\n" +
            "- If detected during exam -> warning + alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- Token Build.FINGERPRINT: ${preparationListSummary(VirtualFingerprintTokens)}\n" +
            "- Token Build.MODEL: ${preparationListSummary(VirtualModelTokens)}\n" +
            "- Token Build.MANUFACTURER: ${preparationListSummary(VirtualManufacturerTokens)}\n" +
            "- Prefix generic pada Build.BRAND/DEVICE\n" +
            "- Token Build.PRODUCT: ${preparationListSummary(VirtualProductTokens)}\n" +
            "- Token Build.HARDWARE: ${preparationListSummary(VirtualHardwareTokens)}\n" +
            "- ABI x86 pada Build.SUPPORTED_ABIS\n" +
            "- ro.kernel.qemu=1\n" +
            "- File QEMU: ${preparationListSummary(VirtualQemuFiles)}\n" +
            "- Prefix paket emulator: ${preparationListSummary(EmulatorPackagePrefixes)}\n" +
            "Dampak:\n" +
            "- Mulai ujian diblokir jika emulator/VM terdeteksi\n" +
            "- Jika terdeteksi saat ujian -> peringatan + alarm"
        }
    ) else null
    val clipboardDetail = if (shouldBuildFor(PreparationCategory.Clipboard)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- Clipboard monitoring arms as soon as START EXAM MODE is pressed\n" +
            "- ClipboardManager.OnPrimaryClipChangedListener during exam\n" +
            "- Snapshot includes all clipboard items: text | htmlText | uri | intent.action | intent.data | intent.component\n" +
            "- Diagnostics expose baseline vs detected semantic clipboard signatures for false-positive analysis\n" +
            "- Short settling window confirms the final clipboard state before raising a violation\n" +
            "- Clipboard is re-checked when the app returns after leaving the exam screen\n" +
            "- Ignore synthetic warmup callbacks right after listener registration\n" +
            "- Last confirmed change: ${clipboardRuntimeStatus.lastConfirmedAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Last listener decision: ${clipboardRuntimeStatus.lastDecision}\n" +
            "- Baseline semantic signature: ${clipboardRuntimeStatus.baselineSemanticSignature?.ifBlank { "-" } ?: "-"}\n" +
            "- Detected semantic signature: ${clipboardRuntimeStatus.detectedSemanticSignature?.ifBlank { "-" } ?: "-"}\n" +
            "- Current semantic signature: ${clipboardRuntimeStatus.currentSemanticSignature?.ifBlank { "-" } ?: "-"}\n" +
            "- Violations: $clipboardViolationCount\n" +
            "Impact:\n" +
            "- Clipboard changes trigger alarm (does not block start)"
        },
        indonesian = {
        "Dicek:\n" +
            "- Monitoring clipboard aktif sejak START EXAM MODE ditekan\n" +
            "- ClipboardManager.OnPrimaryClipChangedListener saat ujian\n" +
            "- Snapshot mencakup semua item clipboard: text | htmlText | uri | intent.action | intent.data | intent.component\n" +
            "- Diagnostics menampilkan semantic signature baseline vs detected untuk analisis false positive\n" +
            "- Ada jendela stabilisasi singkat untuk memastikan state akhir sebelum dianggap pelanggaran\n" +
            "- Clipboard dicek ulang saat aplikasi kembali setelah keluar dari layar ujian\n" +
            "- Abaikan callback warmup sintetis sesaat setelah listener dipasang\n" +
            "- Perubahan terkonfirmasi terakhir: ${clipboardRuntimeStatus.lastConfirmedAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Keputusan listener terakhir: ${clipboardRuntimeStatus.lastDecision}\n" +
            "- Baseline semantic signature: ${clipboardRuntimeStatus.baselineSemanticSignature?.ifBlank { "-" } ?: "-"}\n" +
            "- Detected semantic signature: ${clipboardRuntimeStatus.detectedSemanticSignature?.ifBlank { "-" } ?: "-"}\n" +
            "- Current semantic signature: ${clipboardRuntimeStatus.currentSemanticSignature?.ifBlank { "-" } ?: "-"}\n" +
            "- Jumlah pelanggaran: $clipboardViolationCount\n" +
            "Dampak:\n" +
        "- Perubahan clipboard memicu alarm (tidak memblokir start)"
        }
    ) else null
    val screenPinningDetail = if (shouldBuildFor(PreparationCategory.DeviceLock)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- lock_to_app_enabled from Settings.System then Settings.Secure\n" +
            "- ActivityManager.lockTaskModeState (LOCKED/PINNED)\n" +
            "- Screen Pinning support available: ${if (screenPinningAvailable) "Yes" else "No"}\n" +
            "Impact:\n" +
            "- Available but inactive -> Start Exam stays blocked until Start Screen Pinning succeeds\n" +
            "- If Android does not show the pinning dialog, use Screen Pinning settings as a fallback\n" +
            "- Unavailable -> Start Exam is blocked; use a supported device or Secret Admin bypass\n" +
            "- If bypass enabled -> skip pin/lock-task flow"
        },
        indonesian = {
        "Dicek:\n" +
            "- lock_to_app_enabled dari Settings.System lalu Settings.Secure\n" +
            "- ActivityManager.lockTaskModeState (LOCKED/PINNED)\n" +
            "- Dukungan Screen Pinning tersedia: ${if (screenPinningAvailable) "Ya" else "Tidak"}\n" +
            "Dampak:\n" +
            "- Tersedia tapi belum aktif -> Mulai Ujian tetap diblokir sampai Start Screen Pinning berhasil\n" +
            "- Jika Android tidak menampilkan dialog pinning, gunakan pengaturan Screen Pinning sebagai fallback\n" +
            "- Tidak tersedia -> Start Exam diblokir; gunakan perangkat yang mendukung atau bypass Secret Admin\n" +
            "- Jika bypass aktif -> lewati alur pin/lock-task"
        }
    ) else null
    val accessibilityGuardDetail = if (shouldBuildFor(PreparationCategory.DeviceLock)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- CBX Lock Exam Guard accessibility service enabled: ${if (accessibilityGuardEnabled) "Yes" else "No"}\n" +
            "- Required only when Screen Pinning is unavailable and Screen Pinning bypass is off\n" +
                "- Events monitored: TYPE_WINDOW_STATE_CHANGED, TYPE_WINDOWS_CHANGED, TYPE_NOTIFICATION_STATE_CHANGED\n" +
            "- Screen text is not read\n" +
            "Impact:\n" +
            "- If required and disabled -> Start Exam is blocked\n" +
            "- During fallback mode, app switches are logged and the app returns to the exam with escalating alarm"
        },
        indonesian = {
        "Dicek:\n" +
            "- Service aksesibilitas CBX Lock Exam Guard aktif: ${if (accessibilityGuardEnabled) "Ya" else "Tidak"}\n" +
            "- Wajib hanya saat Screen Pinning tidak tersedia dan bypass Screen Pinning nonaktif\n" +
                "- Event yang dipantau: TYPE_WINDOW_STATE_CHANGED, TYPE_WINDOWS_CHANGED, TYPE_NOTIFICATION_STATE_CHANGED\n" +
            "- Teks layar tidak dibaca\n" +
            "Dampak:\n" +
            "- Jika wajib tetapi nonaktif -> Start Exam diblokir\n" +
            "- Saat mode fallback, app switch dicatat dan app kembali ke ujian dengan alarm eskalatif"
        }
    ) else null
    val appSwitchDetail = if (shouldBuildFor(PreparationCategory.RuntimeSecurity)) preparationDetailOrNull(
        english = {
        "Checked:\n" +
            "- App Switch monitoring arms as soon as START EXAM MODE is pressed\n" +
            "- onUserLeaveHint() callback from host activity\n" +
            "- Lifecycle stop/resume fallback when onUserLeaveHint() is skipped by the system\n" +
            "- Resume confirmation after leaving the app\n" +
            "- Suppressed internal-flow logging during allowed transitions\n" +
            "- Protection mode: ${appSwitchStatus.protectionMode.diagnosticLabel()}\n" +
            "- Lock task active now: ${if (appSwitchStatus.lockTaskActive) "Yes" else "No"}\n" +
            "- Fallback guard active: ${if (appSwitchStatus.fallbackGuardActive) "Yes" else "No"}\n" +
            "- Accessibility Guard enabled: ${if (appSwitchStatus.accessibilityGuardEnabled) "Yes" else "No"}\n" +
            "- Accessibility fallback active: ${if (appSwitchStatus.accessibilityFallbackActive) "Yes" else "No"}\n" +
            "- Accessibility violation count: ${appSwitchStatus.accessibilityViolationCount}\n" +
            "- Last accessibility reason: ${appSwitchStatus.accessibilityLastReason?.ifBlank { "-" } ?: "-"}\n" +
            "- Last foreign package: ${appSwitchStatus.accessibilityLastForeignPackage?.ifBlank { "-" } ?: "-"}\n" +
            "- Last accessibility event: ${appSwitchStatus.accessibilityLastEventType?.ifBlank { "-" } ?: "-"}\n" +
            "- Current alarm severity: ${appSwitchStatus.accessibilityAlarmSeverity?.ifBlank { "-" } ?: "-"}\n" +
            "- Last trigger: ${appSwitchStatus.lastTrigger?.ifBlank { "-" } ?: "-"}\n" +
            "- Last timestamp: ${appSwitchStatus.lastDetectedAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Last context: ${appSwitchStatus.lastContext?.ifBlank { "-" } ?: "-"}\n" +
            "- Violations: ${appSwitchStatus.violationCount}\n" +
            "- Pending violation: ${if (appSwitchStatus.pendingViolation) "Yes" else "No"}\n" +
            "Impact:\n" +
            "- Leaving the app during exam triggers alarm + acknowledge dialog\n" +
            "- If screen pinning is bypassed/unavailable, App Switch stays active as the fallback guard\n" +
            "- If bypass enabled -> App Switch monitoring is skipped"
        },
        indonesian = {
        "Dicek:\n" +
            "- Monitoring App Switch aktif sejak START EXAM MODE ditekan\n" +
            "- Callback onUserLeaveHint() dari host activity\n" +
            "- Fallback lifecycle stop/resume jika onUserLeaveHint() dilewati oleh sistem\n" +
            "- Konfirmasi resume setelah keluar dari aplikasi\n" +
            "- Logging suppressed internal-flow saat transisi yang diizinkan\n" +
            "- Mode proteksi: ${appSwitchStatus.protectionMode.diagnosticLabel()}\n" +
            "- Lock task aktif saat ini: ${if (appSwitchStatus.lockTaskActive) "Ya" else "Tidak"}\n" +
            "- Fallback guard aktif: ${if (appSwitchStatus.fallbackGuardActive) "Ya" else "Tidak"}\n" +
            "- Accessibility Guard aktif: ${if (appSwitchStatus.accessibilityGuardEnabled) "Ya" else "Tidak"}\n" +
            "- Fallback accessibility aktif: ${if (appSwitchStatus.accessibilityFallbackActive) "Ya" else "Tidak"}\n" +
            "- Jumlah pelanggaran accessibility: ${appSwitchStatus.accessibilityViolationCount}\n" +
            "- Alasan accessibility terakhir: ${appSwitchStatus.accessibilityLastReason?.ifBlank { "-" } ?: "-"}\n" +
            "- Paket asing terakhir: ${appSwitchStatus.accessibilityLastForeignPackage?.ifBlank { "-" } ?: "-"}\n" +
            "- Event accessibility terakhir: ${appSwitchStatus.accessibilityLastEventType?.ifBlank { "-" } ?: "-"}\n" +
            "- Severity alarm saat ini: ${appSwitchStatus.accessibilityAlarmSeverity?.ifBlank { "-" } ?: "-"}\n" +
            "- Trigger terakhir: ${appSwitchStatus.lastTrigger?.ifBlank { "-" } ?: "-"}\n" +
            "- Waktu terakhir: ${appSwitchStatus.lastDetectedAt?.ifBlank { "-" } ?: "-"}\n" +
            "- Konteks terakhir: ${appSwitchStatus.lastContext?.ifBlank { "-" } ?: "-"}\n" +
            "- Jumlah pelanggaran: ${appSwitchStatus.violationCount}\n" +
            "- Pending violation: ${if (appSwitchStatus.pendingViolation) "Ya" else "Tidak"}\n" +
            "Dampak:\n" +
            "- Keluar dari aplikasi saat ujian memicu alarm + dialog acknowledge\n" +
            "- Jika screen pinning dibypass/tidak aktif, App Switch tetap aktif sebagai fallback guard\n" +
            "- Jika bypass aktif -> monitoring App Switch dilewati"
        }
    ) else null


    PreparationChecklistDetailText(
        keyboardDetail = keyboardDetail,
        bluetoothDetail = bluetoothDetail,
        accessibilityDetail = accessibilityDetail,
        overlayDetail = overlayDetail,
        developerDetail = developerDetail,
        rootDetail = rootDetail,
        signatureDetail = signatureDetail,
        virtualEnvironmentDetail = virtualEnvironmentDetail,
        clipboardDetail = clipboardDetail,
        screenPinningDetail = screenPinningDetail,
        accessibilityGuardDetail = accessibilityGuardDetail,
        appSwitchDetail = appSwitchDetail
    )
}
