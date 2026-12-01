package com.coblax.examlock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewCompatibilityTest {
    /** The Vivo field case: WebView updated last night, phone up for 43 days. */
    @Test
    fun aWebViewUpdatedAfterThePhoneStartedIsReportedSo() {
        val day = 24 * 60 * 60_000L
        val now = 1_796_000_000_000L
        val upFor43Days = 43 * day
        assertEquals(true, wasUpdatedSinceBoot(lastUpdateTimeMs = now - day / 2, nowMs = now, elapsedRealtimeMs = upFor43Days))
        // After a real restart the same update is older than the boot.
        assertEquals(false, wasUpdatedSinceBoot(lastUpdateTimeMs = now - day / 2, nowMs = now, elapsedRealtimeMs = 3 * 60_000L))
        assertNull(wasUpdatedSinceBoot(lastUpdateTimeMs = 0L, nowMs = now, elapsedRealtimeMs = upFor43Days))
    }

    @Test
    fun missingProviderIsUnavailableAndHasQuickFix() {
        val status = resolveWebViewCompatibilityStatus(
            packageName = null,
            versionName = null
        )

        assertFalse(status.available)
        assertEquals("-", status.packageName)
        assertEquals(WebViewHealthVerdict.Unavailable, status.verdict)
        assertEquals(WebViewHealthSeverity.Blocking, status.severity)
        assertTrue(status.quickFix.orEmpty().contains("WebView", ignoreCase = true))
    }

    @Test
    fun oldMajorVersionIsWarningOnly() {
        val status = resolveWebViewCompatibilityStatus(
            packageName = "com.android.webview",
            versionName = "74.0.3729.186"
        )

        assertTrue(status.available)
        assertEquals(74, status.majorVersion)
        assertTrue(status.outdatedLikely)
        assertEquals(WebViewHealthVerdict.NeedsUpdate, status.verdict)
        assertEquals(WebViewHealthSeverity.Warning, status.severity)
    }

    @Test
    fun modernProviderIsReady() {
        val status = resolveWebViewCompatibilityStatus(
            packageName = "com.google.android.webview",
            versionName = "120.0.6099.231"
        )

        assertTrue(status.available)
        assertEquals(120, status.majorVersion)
        assertFalse(status.outdatedLikely)
        assertEquals(WebViewHealthVerdict.Ready, status.verdict)
        assertEquals(WebViewHealthSeverity.Stable, status.severity)
        assertNull(status.quickFix)
    }

    @Test
    fun malformedAvailableVersionIsUnknownWarningOnly() {
        val status = resolveWebViewCompatibilityStatus(
            packageName = "com.android.chrome",
            versionName = "vendor-build"
        )

        assertTrue(status.available)
        assertNull(status.majorVersion)
        assertFalse(status.outdatedLikely)
        assertEquals(WebViewHealthVerdict.Unknown, status.verdict)
        assertEquals(WebViewHealthSeverity.Warning, status.severity)
        assertTrue(status.quickFix.orEmpty().contains("refresh", ignoreCase = true))
    }
}
