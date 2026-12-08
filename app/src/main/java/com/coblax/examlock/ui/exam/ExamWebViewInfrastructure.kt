package com.coblax.examlock.ui.exam

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebSettings
import android.webkit.WebView
import com.coblax.examlock.installExamAppKeyDocumentStartScriptIfSupported
import com.coblax.examlock.resolveExamWebViewUserAgent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal open class EmptyActivityLifecycleCallbacks : Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

internal class SecureExamWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
    private val onObscuredTouchDetected: (ExamOverlayTouchSignal) -> Boolean = { true }
) : WebView(context, attrs, defStyleAttr) {
    val pageBridge = ExamPageBridge()
    var trustedOrigin: String? = null
    var requestedExamUrl: String? = null
    val navigationState = ExamWebViewNavigationState()
    private val pendingConnectionRetryCallbacks = mutableSetOf<Runnable>()
    private var pendingNavigationTimeout: Runnable? = null
    private var navigationTimeoutDelayMillis = 0L
    private var lastNavigationProgress = 0

    init {
        filterTouchesWhenObscured = true
    }

    override fun onFilterTouchEventForSecurity(event: MotionEvent): Boolean {
        val partiallyObscured =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED != 0
            } else {
                false
            }
        val obscured =
            event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0 ||
                partiallyObscured

        if (obscured) {
            val shouldBlock = onObscuredTouchDetected(
                ExamOverlayTouchSignal(
                    fullyObscured = event.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0,
                    partiallyObscured = partiallyObscured,
                    actionMasked = event.actionMasked
                )
            )
            return !shouldBlock
        }

        return super.onFilterTouchEventForSecurity(event)
    }

    @Suppress("RedundantOverride")
    override fun performClick(): Boolean {
        return super.performClick()
    }

    fun mayAutomaticallyRetry(url: String): Boolean =
        examOrigin(url) != null && examOrigin(url) == (trustedOrigin ?: examOrigin(requestedExamUrl))

    fun postConnectionRetry(delayMillis: Long, retryUrl: String) {
        cancelPendingConnectionRetries()
        if (!mayAutomaticallyRetry(retryUrl)) return
        var callback: Runnable? = null
        callback = Runnable {
            pendingConnectionRetryCallbacks.remove(callback)
            if (!isAttachedToWindow) {
                return@Runnable
            }
            runCatching {
                navigationState.prepareAutomaticRetry()
                loadExamUrlSafely(retryUrl)
            }
        }
        pendingConnectionRetryCallbacks += callback
        postDelayed(callback, delayMillis)
    }

    fun cancelPendingConnectionRetries() {
        pendingConnectionRetryCallbacks.forEach(::removeCallbacks)
        pendingConnectionRetryCallbacks.clear()
    }

    /**
     * Set by the exam WebViewClient to arm its stall watchdog for a main-frame request.
     * The watchdog used to start only once WebView reported the page as started, which a
     * server that never answers or a rejected certificate never gets to, so those loads
     * hung with no message at all.
     */
    var onMainFrameRequested: ((String) -> Unit)? = null
    private var pendingBlankPageCheck: Runnable? = null

    fun requestMainFrame(url: String) {
        navigationState.request(url)
        if (isExamWebUrl(url)) onMainFrameRequested?.invoke(url)
    }

    // A held HTTP error belongs to a navigation that has not committed yet. Stopping it
    // or starting another one means it never will, so it must not mark a later page.
    override fun stopLoading() {
        navigationState.dropHeldHttpError()
        super.stopLoading()
    }

    /** The stall probe's raw answer, read just before the stalled page was stopped. */
    var lastStallProbe: String? = null

    /** Null when the watchdog reported the last stall; else why the safety net had to. */
    var lastStallTrigger: String? = null

    /**
     * Set by the exam WebViewClient: reports the current load as stalled now, the way the
     * watchdog does. The exam screen calls it when the watchdog missed a load that never
     * moved; the argument goes to the stall log as the reason.
     */
    var reportStuckPage: ((trigger: String) -> Unit)? = null

    /** Whether the stall watchdog is waiting on a load right now. */
    val navigationWatchdogPending: Boolean
        get() = pendingNavigationTimeout != null

    /** The exam's X-CBX-App-Key header, or null when Secret Admin leaves it blank. */
    var examHostHeaders: ExamHostHeaders? = null
        private set
    private var examAppKeyDocumentStartInstalled = false

    fun installExamHostHeaders(headers: ExamHostHeaders?) {
        examHostHeaders = headers
        examAppKeyDocumentStartInstalled =
            headers != null && installExamAppKeyDocumentStartScriptIfSupported(headers)
    }

    private fun examHeadersFor(url: String): Map<String, String> =
        examHostHeaders?.takeIf { it.appliesTo(url) }?.headers.orEmpty()

    override fun loadUrl(url: String) {
        navigationState.dropHeldHttpError()
        requestMainFrame(url)
        val examHeaders = examHeadersFor(url)
        if (examHeaders.isEmpty()) {
            super.loadUrl(url)
        } else {
            super.loadUrl(url, examHeaders)
        }
    }

    override fun loadUrl(url: String, additionalHttpHeaders: Map<String, String>) {
        navigationState.dropHeldHttpError()
        requestMainFrame(url)
        super.loadUrl(url, additionalHttpHeaders + examHeadersFor(url))
    }

    /**
     * A link or redirect inside the exam, which WebView would request without the
     * X-CBX-App-Key header, sent again with it. No stall watchdog, as for any link: a
     * download or a 204 never starts a page.
     */
    fun reissueWithExamHeadersIfNeeded(method: String?, url: String, requestHeaders: Map<String, String>?): Boolean {
        val headers = examHostHeaders ?: return false
        if (!method.equals("GET", ignoreCase = true) || !headers.appliesTo(url)) return false
        if (requestHeaders.hasHeader(headers.headerName)) return false
        navigationState.dropHeldHttpError()
        navigationState.request(url)
        super.loadUrl(url, headers.headers)
        return true
    }

    /** Without document-start scripts, the fetch/XHR hook is added as the page loads. */
    fun injectExamAppKeyScriptIfNeeded(url: String?) {
        if (examAppKeyDocumentStartInstalled) return
        val headers = examHostHeaders?.takeIf { it.appliesTo(url) } ?: return
        evaluateExamJavascriptSafely(buildExamAppKeyScript(headers))
    }

    /** Uncaught script errors are evidence when the page then renders nothing. */
    fun noteConsoleMessage(level: ConsoleMessage.MessageLevel?, message: String?) {
        if (level == ConsoleMessage.MessageLevel.ERROR && message?.startsWith("Uncaught") == true) {
            navigationState.noteScriptError(message.take(160))
        }
    }

    fun scheduleBlankPageCheck(callback: Runnable, delayMillis: Long) {
        cancelBlankPageCheck()
        pendingBlankPageCheck = callback
        postDelayed(callback, delayMillis)
    }

    fun cancelBlankPageCheck() {
        pendingBlankPageCheck?.let(::removeCallbacks)
        pendingBlankPageCheck = null
    }

    override fun onDetachedFromWindow() {
        cancelPendingConnectionRetries()
        cancelNavigationTimeout()
        cancelBlankPageCheck()
        super.onDetachedFromWindow()
    }

    override fun destroy() {
        cancelPendingConnectionRetries()
        cancelNavigationTimeout()
        cancelBlankPageCheck()
        super.destroy()
    }

    fun scheduleNavigationTimeout(callback: Runnable, delayMillis: Long) {
        cancelNavigationTimeout()
        pendingNavigationTimeout = callback
        navigationTimeoutDelayMillis = delayMillis
        lastNavigationProgress = 0
        postDelayed(callback, delayMillis)
    }

    /**
     * Restarts the navigation watchdog whenever the load actually advances.
     *
     * The watchdog exists to catch a navigation that is not moving at all. Without this
     * it also fired on a page that was downloading normally but slowly — common on
     * congested school Wi-Fi with a heavy exam bundle — aborting a working load and
     * telling the student to check an internet connection that was fine. After this the
     * timeout means "no progress for N seconds", not "not finished within N seconds".
     */
    fun onNavigationProgress(progress: Int) {
        val callback = pendingNavigationTimeout ?: return
        if (progress <= lastNavigationProgress || progress >= 100) {
            return
        }
        lastNavigationProgress = progress
        removeCallbacks(callback)
        postDelayed(callback, navigationTimeoutDelayMillis)
    }

    fun cancelNavigationTimeout() {
        pendingNavigationTimeout?.let(::removeCallbacks)
        pendingNavigationTimeout = null
        lastNavigationProgress = 0
    }
}

internal fun resolveExamWebViewRetryUrl(
    requestedExamUrl: String?,
    fallbackExamUrl: String
): String = requestedExamUrl?.takeIf { it.isNotBlank() } ?: fallbackExamUrl

internal class ExamKeyboardBridge(
    private val onEditableFocusChangedCallback: (Boolean) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastFocused: Boolean? = null

    @Suppress("unused")
    @JavascriptInterface
    fun onEditableFocusChanged(focused: Boolean) {
        mainHandler.post {
            if (lastFocused == focused) {
                return@post
            }
            lastFocused = focused
            onEditableFocusChangedCallback(focused)
        }
    }
}

internal class ExamNativeFullscreenBridge(
    private val onRequestNativeFullscreen: () -> Boolean
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var active: Boolean = false

    fun updateActive(value: Boolean) {
        active = value
    }

    @Suppress("unused")
    @JavascriptInterface
    fun isActive(): Boolean = active

    @Suppress("unused")
    @JavascriptInterface
    fun requestNativeFullscreen(): Boolean {
        // If already on the main thread (rare but possible during WebView reinit
        // or on certain low-RAM devices), run synchronously to avoid a 1.5s
        // deadlock where latch.await() blocks the same thread that mainHandler
        // needs to count down.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return runCatching { onRequestNativeFullscreen() }.getOrDefault(false)
        }
        var accepted = false
        val latch = CountDownLatch(1)
        mainHandler.post {
            accepted = runCatching { onRequestNativeFullscreen() }.getOrDefault(false)
            latch.countDown()
        }
        runCatching { latch.await(1500L, TimeUnit.MILLISECONDS) }
        return accepted
    }
}

internal object ExamWebViewRecoveryTestHooks {
    @Volatile
    private var simulateRendererGoneHandler: (() -> Unit)? = null

    fun registerRendererGoneSimulation(handler: (() -> Unit)?) {
        simulateRendererGoneHandler = handler
    }

    fun simulateRendererGoneForTesting() {
        simulateRendererGoneHandler?.invoke()
    }
}

internal fun WebView.evaluateExamJavascriptSafely(
    script: String,
    callback: ValueCallback<String>? = null
): Boolean {
    return runCatching {
        evaluateJavascript(script, callback)
        true
    }.getOrDefault(false)
}

internal fun WebView.loadExamUrlSafely(url: String): Boolean {
    return runCatching {
        loadUrl(url)
        true
    }.getOrDefault(false)
}

private const val NeutralExamErrorPageHtml =
    "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width\"></head>" +
        "<body></body></html>"

/**
 * Replaces WebView's own error page, which spells out the address it could not reach,
 * while the error card says what went wrong. The exam's address is kept from students.
 * It loads as about:blank, which the exam client ignores, so the failed page stays the
 * one that Reload and the automatic retries go back to.
 */
internal fun WebView.showNeutralExamErrorPage(): Boolean =
    runCatching {
        loadDataWithBaseURL(null, NeutralExamErrorPageHtml, "text/html", "utf-8", null)
        true
    }.getOrDefault(false)

private val BrowserLikeRefreshHeaders = mapOf(
    "Cache-Control" to "no-cache",
    "Pragma" to "no-cache"
)

internal fun WebView.reloadExamUrlLikeBrowserSafely(fallbackUrl: String): Boolean {
    val currentUrl = url?.takeIf(::isExamWebUrl)
    val failedUrl = (this as? SecureExamWebView)?.navigationState?.failedUrl
    val requestedUrl = (this as? SecureExamWebView)?.requestedExamUrl
        ?.takeIf { it.isNotBlank() && it != "about:blank" }
    val targetUrl = failedUrl ?: currentUrl ?: requestedUrl ?: fallbackUrl
    return runCatching {
        stopLoading()
        // Clear both RAM and disk cache so corrupt/stale entries are flushed.
        // Slightly slower than clearCache(false) but more reliable after errors.
        clearCache(true)
        // After a stall, scripts and styles bypass every cache too, not only the page:
        // a file cut off or swapped while the network dropped must not be served again.
        // The client goes back to LOAD_DEFAULT once a page loads.
        val afterStall = (this as? SecureExamWebView)?.navigationState?.consecutiveStalls?.let { it > 0 } == true
        settings.cacheMode = if (afterStall) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        loadUrl(targetUrl, BrowserLikeRefreshHeaders)
        if (this is SecureExamWebView) {
            cancelPendingConnectionRetries()
        }
        true
    }.getOrDefault(false)
}

/**
 * Reload on the error card. It used to open the exam link every time, which dropped a
 * student who lost the connection on question 20 back at the exam's first page. It now
 * reloads the page that failed, as the footer's Refresh does. Only a page the server
 * refused (4xx, such as an expired exam session) goes back to the exam link, the way in.
 */
internal fun SecureExamWebView.retryExamPageAfterErrorSafely(examUrl: String): Boolean {
    val refusedByServer = navigationState.failedHttpStatus?.let { it in 400..499 } == true
    if (!refusedByServer) return reloadExamUrlLikeBrowserSafely(examUrl)
    cancelPendingConnectionRetries()
    requestedExamUrl = examUrl
    return loadExamUrlSafely(examUrl)
}

internal fun WebView.updateExamUserAgentSafely(userAgent: String): Boolean {
    return runCatching {
        val resolved = resolveExamWebViewUserAgent(context, userAgent)
        if (settings.userAgentString != resolved) {
            settings.userAgentString = resolved
        }
        true
    }.getOrDefault(false)
}
