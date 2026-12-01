package com.coblax.examlock.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.coblax.examlock.i18n.LocalUiLanguage
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.model.UiLanguage
import com.coblax.examlock.ui.admin.CustomQrAdminScreen
import com.coblax.examlock.ui.admin.ExamLockHomeScreen
import com.coblax.examlock.ui.dialog.UserAgeGate
import com.coblax.examlock.ui.theme.COBLAXEXAMLOCKTheme
import com.coblax.examlock.viewmodel.CustomQrDraftState
import java.io.File
import org.junit.Rule
import org.junit.Test

/** Captures real UI with synthetic inputs for the Google Play listing. */
class StoreListingScreenshotTest {
    @get:Rule val composeRule = createComposeRule()

    private fun capture(name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalUiLanguage provides UiLanguage.Indonesian) {
                COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                    Box(Modifier.size(360.dp, 640.dp)) { content() }
                }
            }
        }
        composeRule.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), name).outputStream().use {
            composeRule.onRoot().captureToImage().asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun captureHome() = capture("play-home-id.png") {
        ExamLockHomeScreen(
            uiLanguage = UiLanguage.Indonesian,
            onUiLanguageChange = {},
            themeMode = ThemeMode.Light,
            onScanExam = {},
            onOpenAdmin = {},
            onOpenFastExam = {},
            directLinkLabel = "Ujian Sekolah",
            onSecretTap = {},
            onOpenPerformanceProfile = {},
            onChangeUser = {}
        )
    }

    @Test fun captureQrSetup() = capture("play-qr-id.png") {
        CustomQrAdminScreen(
            showSaveToDirectLinkOption = false,
            onBack = {},
            draft = CustomQrDraftState(
                examUrl = "https://exam.example",
                examName = "Ujian Matematika",
                startTime = "30/11/2026 08:00",
                endTime = "30/11/2026 10:00"
            )
        )
    }

    @Test fun captureAgeChoice() = capture("play-age-id.png") { UserAgeGate { _, _ -> } }
}
