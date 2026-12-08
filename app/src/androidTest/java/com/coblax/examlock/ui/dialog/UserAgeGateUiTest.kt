package com.coblax.examlock.ui.dialog

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.ui.theme.COBLAXEXAMLOCKTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UserAgeGateUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun ageSelectionHasNoDefaultAndRequiresAnExplicitChoice() {
        var chosen = UserAgeGroup.Unknown
        composeRule.setContent {
            COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                UserAgeGate { group, _ -> chosen = group }
            }
        }
        composeRule.onNodeWithText("Continue").assertIsNotEnabled()
        composeRule.onNodeWithText("Under 13").performScrollTo().performClick()
        composeRule.onNodeWithText("Continue").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(UserAgeGroup.Under13, chosen) }
        composeRule.onNodeWithText("Privacy policy").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun rememberedAgeRequiresAnExplicitCheckboxChoice() {
        var remembered = false
        composeRule.setContent {
            COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                UserAgeGate { _, remember -> remembered = remember }
            }
        }
        composeRule.onNodeWithText("13 or older").performScrollTo().performClick()
        composeRule.onNodeWithText("Remember my choice on this device").performScrollTo().performClick()
        composeRule.onNodeWithText("Continue").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(true, remembered) }
    }

    @Test
    fun cancellingManualHelpDoesNotSendAReport() {
        var cancelled = false
        var sent = false
        composeRule.setContent {
            COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                TelegramHelpConfirmationDialog(
                    sectionLabel = "WebView",
                    onSend = { sent = true },
                    onCancel = { cancelled = true }
                )
            }
        }
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle {
            assertEquals(true, cancelled)
            assertEquals(false, sent)
        }
    }
}
