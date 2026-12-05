package com.coblax.examlock.config
internal const val UiPreferencesName = "coblax_ui_preferences"
internal const val UiLanguagePreferenceKey = "ui_language"
internal const val UiThemeModePreferenceKey = "ui_theme_mode"
internal const val QrImageReadErrorOpen = "qr_image_open_failed"
internal const val QrImageReadErrorDecode = "qr_image_decode_failed"
internal const val DeveloperGithubUrl = "https://github.com/coblax"
internal const val AdminPreferencesName = "coblax_admin_preferences"
internal const val AdminKeyFastExamUrl = "admin_fast_exam_url"
internal const val AdminKeyFastExamLabel = "admin_fast_exam_label"
internal const val AdminKeyOfficialApkUrl = "admin_official_apk_url"
internal const val AdminKeyCustomQrSaveToDirectLinkEnabled =
    "admin_custom_qr_save_to_direct_link_enabled"
/** "Relax security checks" on Custom QR stays hidden until an admin turns it on in Secret Admin. */
internal const val AdminKeyCustomQrSecurityBypassEnabled =
    "admin_custom_qr_security_bypass_enabled"
internal const val AdminKeyShowChecklistDetails = "admin_show_checklist_details"
internal const val AdminKeyTelegramDiagnosticsEnabled = "admin_telegram_diagnostics_enabled"
/** "Send to Telegram" stays hidden until an admin turns it on in Secret Admin. */
internal const val DefaultTelegramDiagnosticsEnabled = false
/** Send exam events to the school's CBX Exam System; the server's own switch decides what is stored. */
internal const val AdminKeyCbxReportEnabled = "admin_cbx_report_enabled"
internal const val DefaultCbxReportEnabled = true
internal const val AdminKeyExamUserAgent = "admin_exam_user_agent"
internal const val AdminKeyExamAppKey = "admin_exam_app_key"
/** Lets the exam server tell CBX Lock from an ordinary browser that copies its User-Agent. */
internal const val ExamAppKeyHeaderName = "X-CBX-App-Key"
internal const val AdminKeyLowRamProfileOverride = "admin_low_ram_profile_override"
internal const val AdminKeyDirectLinkLocationPolicySaved = "admin_fast_exam_location_policy_saved"
internal const val AdminKeyDirectLinkLocationPolicySerialized = "admin_fast_exam_location_policy_serialized"
internal const val AdminKeyDirectLinkGeofenceEnabled = "admin_fast_exam_geofence_enabled"
internal const val AdminKeyDirectLinkGeofenceCenterLat = "admin_fast_exam_geofence_center_lat"
internal const val AdminKeyDirectLinkGeofenceCenterLng = "admin_fast_exam_geofence_center_lng"
internal const val AdminKeyDirectLinkGeofenceRadiusMeters = "admin_fast_exam_geofence_radius_meters"
internal const val AdminKeyLocationBypassSplitMigrated = "admin_location_bypass_split_migrated"
internal const val AdminKeyBypassEnvelopeMigrated = "admin_bypass_envelope_migrated"
internal const val AdminKeyBypassMigrationResetNotice = "admin_bypass_migration_reset_notice"
internal const val AdminKeyBypassLastSeenCounter = "admin_bypass_last_seen_counter"
internal const val AdminKeyBypassBindingSchemeVersion = "admin_bypass_binding_scheme_version"
internal const val AdminBypassSecurePreferencesName = "coblax_admin_bypass_secure"
internal const val DefaultExamUserAgent = "CBXExamLockAndroid"
internal const val FastExamName = "EXAM_SKANSATP"
