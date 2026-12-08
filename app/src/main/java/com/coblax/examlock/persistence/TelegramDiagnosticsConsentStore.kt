package com.coblax.examlock.persistence

import android.content.Context
import com.coblax.examlock.BuildConfig
import java.util.concurrent.atomic.AtomicLong

internal object TelegramDiagnosticsConsentStore {
    private const val PreferencesName = "telegram_diagnostics_consent"
    private const val KeyConsentVersion = "consent_version"
    private const val KeyManualConsentVersion = "manual_consent_version"
    private const val KeyLocalAuditVersion = "local_audit_version"
    internal const val CurrentConsentVersion = 3
    private val revision = AtomicLong()
    val currentRevision: Long get() = revision.get()

    fun isRemoteReportingConfigured(context: Context): Boolean =
        UserAgeSession.allowsExternalServices && BuildConfig.REMOTE_DIAGNOSTICS_ENABLED &&
            TelegramDestinationStore.get(context).read().credentials != null

    fun isConsentGranted(context: Context): Boolean = hasConsent(context, KeyManualConsentVersion)

    fun permitsMessage(context: Context, requiresAuditConsent: Boolean): Boolean =
        !requiresAuditConsent && isConsentGranted(context)

    private fun hasConsent(context: Context, key: String): Boolean {
        if (!UserAgeSession.allowsExternalServices) return false
        val prefs = context.applicationContext.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
        return isConsentGrantedFromVersion(prefs.getInt(key, 0))
    }

    internal fun isConsentGrantedFromVersion(storedVersion: Int): Boolean =
        storedVersion == CurrentConsentVersion

    fun grantManualConsent(context: Context) {
        check(UserAgeSession.allowsExternalServices) { "Remote reporting is unavailable for this age group." }
        context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .edit()
            .remove(KeyConsentVersion)
            .remove(KeyLocalAuditVersion)
            .putInt(KeyManualConsentVersion, CurrentConsentVersion)
            .apply()
    }

    fun revokeConsent(context: Context) {
        revision.incrementAndGet()
        context.applicationContext
            .getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .edit()
            .remove(KeyConsentVersion)
            .remove(KeyManualConsentVersion)
            .remove(KeyLocalAuditVersion)
            .apply()
    }
}
