package com.coblax.examlock.runtime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChildPrivacyPolicyTest {
    @Test
    fun unverifiedBluetoothStateBlocksExam() {
        assertFalse(bluetoothSettingBlocksExam(0))
        assertTrue(bluetoothSettingBlocksExam(1))
        assertTrue(bluetoothSettingBlocksExam(null))
        assertTrue(bluetoothSettingBlocksExam(-1))
        assertTrue(bluetoothSettingBlocksExam(2))
        assertFalse(requiresBluetoothExamPermission())
    }

    @Test
    fun oldQueuedPayloadsAreDiscardedBeforeCredentialsAreResolved() {
        val oldJson = """[{"id":"old","token":"old-secret","chatId":"old-chat","message":"private clipboard","enqueuedAt":1}]"""
        val restored = deserializeTelegramQueueFromDisk(
            oldJson,
            fallbackToken = { error("Old payload must be discarded first") },
            fallbackChatId = { error("Old payload must be discarded first") }
        )
        assertTrue(restored.isEmpty())
    }

    @Test
    fun currentQueuePayloadsRoundTripWithoutCredentialsOnDisk() {
        val entry = QueuedTelegramMessage("current", "secret", "private-chat", "safe report", 100)
        val json = serializeTelegramQueueForDisk(listOf(entry))
        assertFalse(json.contains("secret"))
        assertFalse(json.contains("private-chat"))
        val restored = deserializeTelegramQueueFromDisk(json, { entry.token }, { entry.chatId })
        assertEquals("safe report", restored.single().message)
        assertEquals(entry.token, restored.single().token)
    }

    @Test
    fun queuedReportsCannotMoveToADifferentBotOrChat() {
        val entry = QueuedTelegramMessage("bound", "unused", "original-chat", "private report", 100)
        val json = serializeTelegramQueueForDisk(listOf(entry))
        assertTrue(deserializeTelegramQueueFromDisk(json, { entry.token }, { "other-chat" }).isEmpty())
        assertTrue(deserializeTelegramQueueFromDisk(json, { "other-bot" }, { entry.chatId }).isEmpty())
        assertTrue(deserializeTelegramQueueFromDisk(json, { "" }, { "" }).isEmpty())
    }

    @Test
    fun revokedReportingAuthorizationStopsBeforeAnyHttpRequest() = runBlocking {
        val result = TelegramRetryExecutor().execute("unused", "unused", "unused", canSend = { false })
        assertTrue(result.isFailure)
        assertEquals("Reporting authorization expired.", result.exceptionOrNull()?.message)
    }
}
