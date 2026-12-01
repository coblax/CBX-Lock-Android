package com.coblax.examlock.runtime

import com.coblax.examlock.persistence.isValidTelegramDestination
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelegramDestinationValidationTest {
    @Test fun configurationAcceptsOnlyBotCredentialsAndChatIdentifiers() {
        val syntheticToken = "123:" + "x".repeat(32)
        assertTrue(isValidTelegramDestination(syntheticToken, "-100123456"))
        assertTrue(isValidTelegramDestination(syntheticToken, "@school_test"))
        assertFalse(isValidTelegramDestination("", "-100123456"))
        assertFalse(isValidTelegramDestination("https://example.test", "-100123456"))
        assertFalse(isValidTelegramDestination(syntheticToken, "https://example.test"))
        assertFalse(isValidTelegramDestination(syntheticToken, "chat\nother"))
    }
}
