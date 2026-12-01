package com.coblax.examlock

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.persistence.UserAgeSession
import com.coblax.examlock.runtime.QueuedTelegramMessage
import com.coblax.examlock.runtime.TelegramMessageQueueHolder
import com.coblax.examlock.runtime.TelegramPersistentQueue
import com.coblax.examlock.ui.geofence.ensurePlacesSdkReady
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChildPrivacySessionTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun reset() { UserAgeSession.reset(context) }

    @After
    fun cleanup() {
        UserAgeSession.reset(context)
        TelegramPersistentQueue(context).clear()
    }

    @Test
    fun unknownAndChildUsersCannotEnableRemoteReportingOrPlaces() {
        assertFalse(UserAgeSession.allowsExternalServices)
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
        assertNull(ensurePlacesSdkReady(context, "unused-test-key"))
        UserAgeSession.select(context, UserAgeGroup.Under13)
        assertTrue(runCatching { TelegramDiagnosticsConsentStore.grantConsent(context) }.isFailure)
        assertTrue(runCatching { TelegramDiagnosticsConsentStore.grantManualConsent(context) }.isFailure)
        assertTrue(runCatching { TelegramMessageQueueHolder.initialize(context) }.isFailure)
        assertNull(ensurePlacesSdkReady(context, "unused-test-key"))
    }

    @Test
    fun manualApprovalDoesNotAuthorizeAutomaticExamAudits() {
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver)
        TelegramDiagnosticsConsentStore.grantManualConsent(context)
        assertTrue(TelegramDiagnosticsConsentStore.isConsentGranted(context))
        assertFalse(TelegramDiagnosticsConsentStore.isAuditConsentGranted(context))
        TelegramDiagnosticsConsentStore.grantConsent(context)
        assertTrue(TelegramDiagnosticsConsentStore.isAuditConsentGranted(context))
        UserAgeSession.reset(context)
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
        assertFalse(UserAgeSession.allowsExternalServices)
    }

    @Test
    fun localAuditChoiceDoesNotGrantTransportConsent() {
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver)
        TelegramDiagnosticsConsentStore.continueWithLocalAudit(context)
        assertTrue(TelegramDiagnosticsConsentStore.hasAuditDecision(context))
        assertFalse(TelegramDiagnosticsConsentStore.isAuditConsentGranted(context))
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
    }

    @Test
    fun switchingToChildDropsQueuedReportsAndPreviousConsent() {
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver)
        TelegramDiagnosticsConsentStore.grantConsent(context)
        val queue = TelegramPersistentQueue(context)
        queue.enqueue(
            QueuedTelegramMessage("test", "unused", "unused", "prior user's report", System.currentTimeMillis())
        )
        UserAgeSession.select(context, UserAgeGroup.Under13)
        assertTrue(queue.size() == 0)
        assertTrue(TelegramPersistentQueue(context).size() == 0)
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
    }

    @Test
    fun installedManifestRequestsNoBluetoothDevicePermissions() {
        val permissions = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS
        ).requestedPermissions.orEmpty()
        assertFalse(permissions.any { it.startsWith("android.permission.BLUETOOTH") })
    }
}
