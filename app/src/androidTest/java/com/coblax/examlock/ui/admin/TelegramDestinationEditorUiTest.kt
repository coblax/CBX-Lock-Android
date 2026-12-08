package com.coblax.examlock.ui.admin

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.persistence.TelegramDestinationSource
import com.coblax.examlock.persistence.TelegramDestinationStore
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.persistence.UserAgeSession
import com.coblax.examlock.ui.theme.COBLAXEXAMLOCKTheme
import java.security.KeyStore
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TelegramDestinationEditorUiTest {
    @get:Rule val composeRule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val suffix = UUID.randomUUID().toString()
    private val alias = "cbx_ui_test_$suffix"
    private val store = TelegramDestinationStore(context, "telegram_ui_test_$suffix.bin", alias)

    @After fun cleanup() {
        com.coblax.examlock.AdminAuthSession.clear()
        UserAgeSession.reset(context)
        store.restoreDefault()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null); deleteEntry(alias) }
    }

    @Test fun tokenIsHiddenAndOnlyTheExplicitSavePersistsIt() {
        com.coblax.examlock.AdminAuthSession.issueForTests()
        UserAgeSession.select(context, UserAgeGroup.Under13)
        composeRule.setContent {
            COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                Column(Modifier.size(360.dp, 640.dp).verticalScroll(rememberScrollState())) {
                    TelegramDestinationEditor(store)
                }
            }
        }
        composeRule.waitUntil(10_000) {
            !composeRule.onNodeWithText("Bot token").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)
        }
        composeRule.onNodeWithText("Bot token")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        composeRule.onNodeWithText("Save Telegram configuration").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("Send test message").performScrollTo().assertIsNotEnabled()
        val synthetic = "123:" + UUID.randomUUID().toString().replace("-", "")
        composeRule.onNodeWithText("Bot token").performScrollTo().performTextInput(synthetic)
        composeRule.onNodeWithText("Chat ID").performScrollTo().performTextInput("-100123456")
        assertEquals(TelegramDestinationSource.Default, store.read().source)
        composeRule.onNodeWithText("Save Telegram configuration").performScrollTo().performClick()
        composeRule.waitUntil(10_000) { store.read().source == TelegramDestinationSource.Custom }
        composeRule.onNodeWithText("Configuration saved securely on this phone.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Bot token").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        composeRule.onNodeWithText("Send test message").performScrollTo().assertIsNotEnabled()
    }
}
