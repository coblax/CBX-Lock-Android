package com.coblax.examlock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityAllowlistTest {
    @Test
    fun googleTalkBackScreenReaderIsAllowedInBothForms() {
        assertTrue(
            isAllowedAccessibilityService(
                "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
            )
        )
        assertTrue(isAllowedAccessibilityService("com.google.android.marvin.talkback/.TalkBackService"))
    }

    /** Same package as TalkBack, but these can open Assistant, launch apps or act for the student. */
    @Test
    fun otherServicesInTheAccessibilitySuiteStayBlocked() {
        listOf(
            "com.google.android.marvin.talkback/com.google.android.accessibility.accessibilitymenu.AccessibilityMenuService",
            "com.google.android.marvin.talkback/com.android.switchaccess.SwitchAccessService",
            "com.google.android.marvin.talkback/com.google.android.accessibility.selecttospeak.SelectToSpeakService"
        ).forEach { component ->
            assertFalse(component, isAllowedAccessibilityService(component))
        }
        assertFalse(isAllowedAccessibilityPackage("com.google.android.marvin.talkback"))
    }

    @Test
    fun unknownServicesStayBlocked() {
        assertFalse(isAllowedAccessibilityService("com.example.autoclicker/.ClickService"))
        assertFalse(isAllowedAccessibilityService("com.google.android.apps.accessibility.voiceaccess/.JustSpeakService"))
    }
}
