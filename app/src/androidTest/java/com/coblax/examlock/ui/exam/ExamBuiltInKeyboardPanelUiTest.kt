package com.coblax.examlock.ui.exam

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.test.platform.app.InstrumentationRegistry
import com.coblax.examlock.testsupport.canCaptureScreenshots
import java.io.File
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.down
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import com.coblax.examlock.model.ThemeMode
import com.coblax.examlock.ui.theme.COBLAXEXAMLOCKTheme
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExamBuiltInKeyboardPanelUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val typed = CopyOnWriteArrayList<String>()
    private var shiftToggles = 0
    private var backspaces = 0
    private var dismissed = 0
    private var shift by mutableStateOf(false)

    private fun show() {
        composeRule.setContent {
            COBLAXEXAMLOCKTheme(themeMode = ThemeMode.Light) {
                ExamBuiltInKeyboardPanel(
                    isShiftEnabled = shift,
                    onTextKey = { typed += it },
                    onBackspace = { backspaces += 1 },
                    onEnter = { typed += "<enter>" },
                    onSpace = { typed += " " },
                    onShiftToggle = {
                        shiftToggles += 1
                        shift = !shift
                    },
                    onDismiss = { dismissed += 1 },
                    modifier = Modifier
                )
            }
        }
    }

    private fun key(tag: String) = composeRule.onNodeWithTag(ExamRuntimeUiTestTags.KeyboardKeyPrefix + tag)

    @Test
    fun lettersCommaAndPeriodAreTyped() {
        show()
        key("q").performClick()
        key("comma").performClick()
        key("period").performClick()
        key("space").performClick()
        key("enter").performClick()
        composeRule.runOnIdle { assertEquals(listOf("q", ",", ".", " ", "<enter>"), typed.toList()) }
    }

    @Test
    fun aLongPressOnTheFirstRowTypesTheDigit() {
        show()
        key("q").performTouchInput { longClick() }
        key("p").performTouchInput { longClick() }
        composeRule.runOnIdle { assertEquals(listOf("1", "0"), typed.toList()) }
    }

    @Test
    fun theSymbolsPagesTypeTheQuestionMarkAndTheSignsOfACalculation() {
        show()
        key("layer_symbols").performClick()
        key("?").performClick()
        key("(").performClick()
        key("7").performClick()
        key("layer_more").performClick()
        key("×").performClick()
        key("√").performClick()
        key("layer_symbols").performClick()
        key("layer_letters").performClick()
        key("q").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(listOf("?", "(", "7", "×", "√"), typed.toList()) }
    }

    @Test
    fun oneTapOnShiftCapitalisesTheNextLetterOnly() {
        show()
        key("shift").performClick()
        key("q").assertTextEquals("Q", "1")
        key("q").performClick()
        composeRule.runOnIdle {
            // The session turns the capital into "Q" and drops shift again.
            assertEquals(listOf("q"), typed.toList())
            assertEquals(1, shiftToggles)
        }
    }

    @Test
    fun aQuickSecondTapLocksCapitalsUntilShiftIsTappedAgain() {
        show()
        key("shift").performTouchInput { doubleClick() }
        composeRule.runOnIdle {
            // Both taps toggled the one-shot shift, so it ends off while capitals are locked.
            assertEquals(2, shiftToggles)
            assertEquals(false, shift)
        }
        key("q").assertTextEquals("Q", "1")
        key("q").performClick()
        key("w").performClick()
        composeRule.runOnIdle { assertEquals(listOf("Q", "W"), typed.toList()) }

        key("shift").performClick()
        key("q").assertTextEquals("q", "1")
        composeRule.runOnIdle { assertEquals(2, shiftToggles) }
    }

    @Test
    fun holdingDeleteKeepsDeleting() {
        show()
        key("backspace").performClick()
        composeRule.runOnIdle { assertEquals(1, backspaces) }

        key("backspace").performTouchInput { down(center) }
        composeRule.waitUntil(5_000) { backspaces >= 4 }
        key("backspace").performTouchInput { up() }
        val afterRelease = backspaces
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.runOnIdle { assertTrue("stopped on release", backspaces - afterRelease <= 1) }
    }

    /** Pictures of the three pages in both themes, for looking at the real rendering. */
    @Test
    fun pagesRenderInLightAndDark() {
        if (!canCaptureScreenshots) return
        var mode by mutableStateOf(ThemeMode.Light)
        shift = false
        composeRule.setContent {
            COBLAXEXAMLOCKTheme(themeMode = mode) {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .background(com.coblax.examlock.ui.theme.AppColors.current.background)
                        .testTag("panel_shot")
                ) {
                    ExamBuiltInKeyboardPanel(
                        isShiftEnabled = shift,
                        onTextKey = {},
                        onBackspace = {},
                        onEnter = {},
                        onSpace = {},
                        onShiftToggle = { shift = !shift }
                    )
                }
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun shot(name: String) {
            composeRule.waitForIdle()
            File(context.getExternalFilesDir(null), name).outputStream().use {
                composeRule.onNodeWithTag("panel_shot").captureToImage().asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        shot("keyboard-letters-light.png")
        key("shift").performClick()
        shot("keyboard-letters-shift-light.png")
        key("shift").performClick()
        key("layer_symbols").performClick()
        shot("keyboard-symbols-light.png")
        key("layer_more").performClick()
        shot("keyboard-more-light.png")
        key("layer_symbols").performClick()
        key("layer_letters").performClick()
        mode = ThemeMode.Dark
        shot("keyboard-letters-dark.png")
    }

    @Test
    fun theCloseButtonDismisses() {
        show()
        composeRule.onNodeWithTag(ExamRuntimeUiTestTags.KeyboardClose).performClick()
        composeRule.runOnIdle { assertEquals(1, dismissed) }
    }
}
