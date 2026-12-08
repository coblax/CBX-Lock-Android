package com.coblax.examlock

import com.coblax.examlock.persistence.recoveryScope
import com.coblax.examlock.runtime.*
import com.coblax.examlock.ui.exam.examOrigin
import java.security.KeyPairGenerator
import org.junit.Assert.*
import org.junit.Test

class AuditRegressionTest {
    private val ordinary = ExamQrPayload("https://exam.test/", "Math", "12/03/2026 07:00", "12/03/2026 09:00")
    private val privileged = ordinary.copy(securityBypasses = setOf(ExamQrSecurityBypass.ScreenPinning))
    private fun keys() = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

    @Test fun legacyOrdinaryWorksButUnsignedPrivilegesAreDenied() {
        assertTrue(ExamQrIssuer.read(ExamQrCodec.encrypt(ordinary)).authorizedBy(null))
        for (payload in listOf(privileged, ordinary.copy(saveToDirectLink = true),
            ordinary.copy(minAppVersionCode = 2, appUpdateUrl = "https://updates.test/"))) {
            assertFalse(ExamQrIssuer.read(ExamQrCodec.encrypt(payload)).authorizedBy(null))
        }
    }

    @Test fun onlyApprovedSignerCanGrantExceptions() {
        val cipher = ExamQrCodec.encrypt(privileged)
        val signed = ExamQrIssuer.sign(cipher, keys())
        val review = ExamQrIssuer.read(signed)
        assertTrue(review.authorizedBy(review.fingerprint))
        assertFalse(review.authorizedBy(null))
        assertFalse(ExamQrIssuer.read(ExamQrIssuer.sign(cipher, keys())).authorizedBy(review.fingerprint))
        assertThrows(Exception::class.java) {
            ExamQrIssuer.read(signed.replace(cipher, ExamQrCodec.encrypt(ordinary)))
        }
    }

    @Test fun recoveryDistinguishesScheduledExamsAndKeepsDirectLinksStable() {
        val scheduled = ordinary.copy(locationPolicySource = LocationPolicySource.CustomQr)
        assertNotEquals(recoveryScope(scheduled), recoveryScope(scheduled.copy(startDateTime = "later")))
        assertEquals(recoveryScope(ordinary), recoveryScope(ordinary.copy(startDateTime = "later")))
        assertNotEquals(recoveryScope(ordinary), recoveryScope(ordinary.copy(examUrl = "https://other.test/")))
    }

    @Test fun originNormalizesOnlyDefaultPorts() {
        assertEquals("https://exam.test", examOrigin("https://EXAM.test:443/path"))
        assertEquals("https://exam.test:8080", examOrigin("https://exam.test:8080/path"))
        assertNull(examOrigin("https://user@exam.test"))
        assertNull(examOrigin("file:///x"))
    }

    @Test fun timeReplyMustMatchThisRequest() {
        val request = ByteArray(48).apply { this[47] = 5 }
        val reply = ByteArray(48).apply { this[0] = 36; this[1] = 2; this[31] = 5 }
        assertTrue(validTimeReply(request, reply))
        assertFalse(validTimeReply(request, reply.copyOf(24)))
        assertFalse(validTimeReply(request, reply.clone().apply { this[1] = 0 }))
        assertFalse(validTimeReply(request, reply.clone().apply { this[31] = 3 }))
    }

    @Test fun legacyOfflineAuditsAndOldHelpAreDiscarded() {
        val audit = QueuedTelegramMessage("1", "fixture", "destination", "sample", 10, requiresAuditConsent = true)
        val entries = listOf(audit, audit.copy(id = "2", requiresAuditConsent = false))
        val disk = serializeTelegramQueueForDisk(entries)
        val decoded = deserializeTelegramQueueFromDisk(disk, { "fixture" }, { "destination" })
        assertEquals(listOf(entries.last()), decoded)
        val legacy = disk.replace("\"privacyVersion\":5", "\"privacyVersion\":4")
        assertTrue(deserializeTelegramQueueFromDisk(legacy, { "fixture" }, { "destination" }).isEmpty())
    }
}
