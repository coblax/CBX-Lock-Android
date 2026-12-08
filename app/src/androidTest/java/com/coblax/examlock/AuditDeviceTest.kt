package com.coblax.examlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.coblax.examlock.persistence.ExamStallLogStore
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import com.coblax.examlock.persistence.UserAgeSession
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.ui.exam.ExamPageBridge
import org.junit.Assert.*
import org.junit.Test

class AuditDeviceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun manualConsentNeverReleasesQueuedAudits() {
        val consent = TelegramDiagnosticsConsentStore
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver)
        try {
            context.getSharedPreferences("telegram_diagnostics_consent", Context.MODE_PRIVATE)
                .edit().putInt("consent_version", 2).apply()
            assertFalse(consent.permitsMessage(context, true))
            assertFalse(consent.permitsMessage(context, false))
            consent.grantManualConsent(context)
            assertTrue(consent.permitsMessage(context, false))
            assertFalse(consent.permitsMessage(context, true))
        } finally { UserAgeSession.reset(context) }
    }

    @Test fun recoveryRequiresProofAndIsConsumedOnce() {
        val store = ExamStallLogStore
        val now = System.currentTimeMillis()
        try {
            store.markKeepWebViewSession(context, now, "exam", "sample")
            assertFalse(store.takeKeepWebViewSession(context, now, "exam"))
            assertFalse(store.unlock(context, "different", "sample"))
            assertTrue(store.unlock(context, "exam", "sample"))
            assertFalse(store.takeKeepWebViewSession(context, now, "other"))
            assertTrue(store.takeKeepWebViewSession(context, now, "exam"))
            assertFalse(store.takeKeepWebViewSession(context, now, "exam"))
            store.markKeepWebViewSession(context, now, "exam", "sample")
            assertNull(store.pendingScope(context, now + 31 * 60_000L))
            assertFalse(store.unlock(context, "exam", "incorrect"))
            assertFalse(store.unlock(context, "exam", "sample"))
        } finally { store.forgetRecovery(context) }
    }

    @Test fun androidKeystoreSignsAndVerifies() {
        val payload = ExamQrPayload("https://exam.test/", "Math", "12/03/2026 07:00", "12/03/2026 09:00",
            securityBypasses = setOf(ExamQrSecurityBypass.ScreenPinning))
        val (raw, fingerprint) = ExamQrIssuer.issue(payload)
        val review = ExamQrIssuer.read(raw)
        assertTrue(review.authorizedBy(fingerprint))
        assertFalse(review.authorizedBy(null))
    }

    @Test fun bridgeRejectsMissingCapability() {
        val bridge = ExamPageBridge()
        var calls = 0
        bridge.fullscreen = com.coblax.examlock.ui.exam.ExamNativeFullscreenBridge { calls++; true }
        assertFalse(bridge.fullscreen(null))
        assertFalse(bridge.fullscreen("wrong"))
        assertEquals(0, calls)
    }
}
