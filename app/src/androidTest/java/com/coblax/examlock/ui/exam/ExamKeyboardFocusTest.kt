package com.coblax.examlock.ui.exam

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.viewinterop.AndroidView
import com.coblax.examlock.config.InstallExamKeyboardScript
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The built-in keyboard is shown while the page reports a focused text field. It used to
 * stay up for good: the script answered "focused" from the last field the student had
 * tapped, so tapping an answer, a button or empty space never hid it. The last field is
 * still where key presses go, but it no longer decides whether the keyboard is shown.
 */
class ExamKeyboardFocusTest {
    @get:Rule
    val composeRule = createComposeRule()
    private var webView: WebView? = null
    private val focusReports = ConcurrentLinkedQueue<Boolean>()
    private val loaded = AtomicBoolean(false)

    private val page = """
        <html><head><meta name="viewport" content="width=device-width, initial-scale=1"></head>
        <body style="margin:0">
        <input id="a" type="text" style="height:48px;width:100%">
        <button id="b" style="height:48px">Berikutnya</button>
        <div id="blank" style="height:3000px">soal</div>
        </body></html>
    """.trimIndent()

    @After
    fun tearDown() {
        composeRule.runOnUiThread { webView?.destroy() }
    }

    private fun show() {
        composeRule.setContent {
            AndroidView(
                modifier = Modifier.fillMaxSize().testTag(WebViewTag),
                factory = { context ->
                    WebView(context).apply {
                        webView = this
                        settings.javaScriptEnabled = true
                        addJavascriptInterface(ExamKeyboardBridge { focusReports.add(it) }, "ExamKeyboardBridge")
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) {
                                // The same call the app makes after every exam page load.
                                view.evaluateJavascript(InstallExamKeyboardScript, null)
                                loaded.set(true)
                            }
                        }
                        loadDataWithBaseURL("https://exam.example/", page, "text/html", "utf-8", null)
                    }
                }
            )
        }
        composeRule.waitUntil(15_000) { loaded.get() }
        // The page only fires focus events while the WebView itself has Android focus, as it
        // does once the student has touched it.
        composeRule.runOnUiThread {
            webView!!.isFocusable = true
            webView!!.isFocusableInTouchMode = true
            webView!!.requestFocus()
        }
    }

    private fun run(script: String) {
        composeRule.runOnUiThread { webView!!.evaluateJavascript(script, null) }
    }

    private fun read(script: String): String {
        val result = AtomicReference<String>()
        val answered = CountDownLatch(1)
        composeRule.runOnUiThread {
            webView!!.evaluateJavascript(script) {
                result.set(it)
                answered.countDown()
            }
        }
        assertTrue("script answered", answered.await(10, TimeUnit.SECONDS))
        return result.get()
    }

    private fun lastReport(): Boolean? = focusReports.toList().lastOrNull()

    private fun awaitReport(expected: Boolean) {
        try {
            composeRule.waitUntil(10_000) { lastReport() == expected }
        } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("Expected focus report $expected, got ${focusReports.toList()}", error)
        }
    }

    @Test
    fun tappingEmptySpaceHidesTheKeyboard() {
        show()
        run("document.getElementById('a').focus()")
        awaitReport(true)

        // A real touch on the page, away from the field, as a student taps outside it.
        composeRule.onNodeWithTag(WebViewTag).performTouchInput {
            click(Offset(width * 0.5f, height * 0.8f))
        }
        awaitReport(false)
        assertEquals("\"BODY\"", read("document.activeElement.tagName"))
    }

    @Test
    fun focusMovingToAButtonHidesTheKeyboard() {
        show()
        run("document.getElementById('a').focus()")
        awaitReport(true)

        run("document.getElementById('b').focus()")
        awaitReport(false)
    }

    @Test
    fun keysStillReachTheLastFieldAfterFocusMovedAway() {
        show()
        run("document.getElementById('a').focus()")
        awaitReport(true)
        run("document.getElementById('b').focus()")
        awaitReport(false)

        // Tapping the built-in keyboard moves Android's focus off the page: its keys must
        // keep typing into the field the student was in.
        run("window.__coblaxExamKeyboard.insertText('x')")
        composeRule.waitUntil(10_000) { read("document.getElementById('a').value") == "\"x\"" }
    }

    @Test
    fun theCloseButtonDropsFocusAndTheNextTapBringsTheKeyboardBack() {
        show()
        run("document.getElementById('a').focus()")
        awaitReport(true)

        run("window.__coblaxExamKeyboard.dismiss()")
        awaitReport(false)
        assertEquals("\"BODY\"", read("document.activeElement.tagName"))

        run("document.getElementById('a').focus()")
        awaitReport(true)
    }

    private companion object {
        const val WebViewTag = "exam_keyboard_focus_webview"
    }
}
