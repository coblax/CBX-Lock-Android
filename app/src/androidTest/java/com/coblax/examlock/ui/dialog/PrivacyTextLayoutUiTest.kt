package com.coblax.examlock.ui.dialog

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.coblax.examlock.i18n.LocalUiLanguage
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.model.UiLanguage
import com.coblax.examlock.testsupport.canCaptureScreenshots
import com.coblax.examlock.ui.theme.COBLAXEXAMLOCKTheme
import java.io.File
import org.junit.Rule
import org.junit.Test

class PrivacyTextLayoutUiTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun indonesianPrivacyScreensFitLargeText() = checkScreens(UiLanguage.Indonesian)
    @Test fun englishPrivacyScreensFitLargeText() = checkScreens(UiLanguage.English)

    private fun checkScreens(language: UiLanguage) {
        var notice by mutableStateOf(false)
        val indonesian = language == UiLanguage.Indonesian
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalUiLanguage provides language,
                LocalDensity provides Density(density.density, fontScale = 1.3f)
            ) {
                COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                    Box(Modifier.size(320.dp, 640.dp)) {
                        if (notice) {
                            TelegramAuditProminentDisclosureDialog(onAgree = {}, onDecline = {})
                        } else {
                            UserAgeGate { _, _ -> notice = true }
                        }
                    }
                }
            }
        }
        composeRule.onNodeWithText(if (indonesian) "Kelompok usia pengguna" else "User age group").assertIsDisplayed()
        saveScreenshot("privacy-age-${language.name}.png")
        composeRule.onNodeWithText(if (indonesian) "13 tahun atau lebih" else "13 or older").performScrollTo().performClick()
        composeRule.onNodeWithText(if (indonesian) "Lanjutkan" else "Continue").performScrollTo().performClick()
        composeRule.onNodeWithText(if (indonesian) "Lanjutkan secara lokal" else "Continue locally").assertIsDisplayed()
        saveScreenshot("privacy-notice-${language.name}.png", dialog = true)
    }

    private fun saveScreenshot(name: String, dialog: Boolean = false) {
        if (!canCaptureScreenshots) return
        composeRule.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), name).outputStream().use {
            val node = if (dialog) composeRule.onNodeWithTag(TelegramDisclosureDialogTestTags.Dialog) else composeRule.onRoot()
            node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
