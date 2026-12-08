package com.coblax.examlock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coblax.examlock.persistence.TelegramDestinationSource
import com.coblax.examlock.persistence.TelegramDestinationStore
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.persistence.UserAgeSession
import com.coblax.examlock.runtime.QueuedTelegramMessage
import com.coblax.examlock.runtime.TelegramPersistentQueue
import java.io.File
import java.security.KeyStore
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RememberedAgeAndTelegramSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val suffix = UUID.randomUUID().toString()
    private val fileName = "telegram_test_$suffix.bin"
    private val keyAlias = "cbx_test_$suffix"
    private val syntheticToken = "123:" + UUID.randomUUID().toString().replace("-", "")
    private fun store() = TelegramDestinationStore(context, fileName, keyAlias)

    @Before fun setup() { UserAgeSession.reset(context) }

    @After fun cleanup() {
        UserAgeSession.reset(context)
        store().restoreDefault()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(keyAlias) }
    }

    @Test fun rememberedAgeSurvivesANewSessionWithoutRememberingConsent() {
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver, rememberOnDevice = true)
        TelegramDiagnosticsConsentStore.grantManualConsent(context)
        UserAgeSession.finishSession(context)
        assertEquals(UserAgeGroup.Age13AndOver, UserAgeSession.group)
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
        UserAgeSession.beginSession(context)
        assertEquals(UserAgeGroup.Age13AndOver, UserAgeSession.group)
        UserAgeSession.reset(context)
        UserAgeSession.beginSession(context)
        assertEquals(UserAgeGroup.Unknown, UserAgeSession.group)
    }

    @Test fun unrememberedOrInvalidAgeIsAskedAgainAndRememberedChildrenStayLocal() {
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver)
        UserAgeSession.beginSession(context)
        assertEquals(UserAgeGroup.Unknown, UserAgeSession.group)
        UserAgeSession.select(context, UserAgeGroup.Under13, rememberOnDevice = true)
        UserAgeSession.beginSession(context)
        assertEquals(UserAgeGroup.Under13, UserAgeSession.group)
        assertFalse(UserAgeSession.allowsExternalServices)
        context.getSharedPreferences("user_age_choice", Context.MODE_PRIVATE).edit()
            .putString("remembered_age_group", "invalid").commit()
        UserAgeSession.beginSession(context)
        assertEquals(UserAgeGroup.Unknown, UserAgeSession.group)
    }

    @Test fun overrideIsEncryptedOutsideBackupAndCorruptionDoesNotFallBack() {
        store().save(syntheticToken, "-100123456")
        val restored = store().read()
        assertEquals(TelegramDestinationSource.Custom, restored.source)
        assertEquals(syntheticToken, restored.credentials?.token)
        val file = File(context.noBackupFilesDir, fileName)
        val disk = file.readBytes()
        assertFalse(String(disk, Charsets.ISO_8859_1).contains(syntheticToken))
        assertFalse(String(disk, Charsets.ISO_8859_1).contains("-100123456"))
        disk[disk.lastIndex] = (disk.last().toInt() xor 1).toByte()
        file.writeBytes(disk)
        val corrupted = store().read()
        assertEquals(TelegramDestinationSource.Unavailable, corrupted.source)
        assertNull(corrupted.credentials)
    }

    @Test fun changingOrRestoringDestinationRevokesConsentAndDropsOldQueue() {
        val settings = store()
        settings.save(syntheticToken, "-100123456")
        UserAgeSession.select(context, UserAgeGroup.Age13AndOver)
        TelegramDiagnosticsConsentStore.grantManualConsent(context)
        val queue = TelegramPersistentQueue(context)
        queue.enqueue(QueuedTelegramMessage("test", syntheticToken, "-100123456", "prior report", System.currentTimeMillis()))
        assertTrue(context.getSharedPreferences("telegram_offline_queue", Context.MODE_PRIVATE).contains("queued_messages"))
        val revision = TelegramDiagnosticsConsentStore.currentRevision
        settings.save(syntheticToken, "-100654321")
        assertTrue(TelegramDiagnosticsConsentStore.currentRevision > revision)
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
        assertEquals(0, queue.size())
        assertFalse(context.getSharedPreferences("telegram_offline_queue", Context.MODE_PRIVATE).contains("queued_messages"))
        TelegramDiagnosticsConsentStore.grantManualConsent(context)
        queue.enqueue(QueuedTelegramMessage("test-restore", syntheticToken, "-100654321", "prior report", System.currentTimeMillis()))
        settings.restoreDefault()
        assertFalse(TelegramDiagnosticsConsentStore.isConsentGranted(context))
        assertFalse(context.getSharedPreferences("telegram_offline_queue", Context.MODE_PRIVATE).contains("queued_messages"))
        assertEquals(TelegramDestinationSource.Default, store().read().source)
        assertFalse(File(context.noBackupFilesDir, fileName).exists())
    }
}
