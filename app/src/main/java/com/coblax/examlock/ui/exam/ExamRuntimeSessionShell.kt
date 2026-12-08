package com.coblax.examlock.ui.exam

import com.coblax.examlock.runtime.CbxReportHub
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.coblax.examlock.applyExamWebViewSettings
import com.coblax.examlock.attachExamKeyboardBridge
import com.coblax.examlock.attachExamNativeFullscreenBridge
import com.coblax.examlock.attachExamParticipantCaptureBridge
import com.coblax.examlock.ExamParticipantCaptureBridge
import com.coblax.examlock.ExamQrPayload
import com.coblax.examlock.GeofenceRuntimeStatus
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.installExamNativeFullscreenDocumentStartScriptIfSupported
import com.coblax.examlock.LocalLowRamProfile
import com.coblax.examlock.model.AdminSettings
import com.coblax.examlock.model.DiagnosticSection
import com.coblax.examlock.model.effectiveExamUserAgent
import com.coblax.examlock.model.UiLanguage
import com.coblax.examlock.ui.dialog.ExamRuntimeDialogsActions
import com.coblax.examlock.ui.dialog.ExamRuntimeDialogsState
import com.coblax.examlock.ui.preparation.ExamPreparationScene
import com.coblax.examlock.ui.preparation.PreparationScreenActions
import com.coblax.examlock.ui.preparation.PreparationScreenState
import com.coblax.examlock.ui.theme.AppColors

@Composable
private fun ExamRuntimeSessionMainContent(
    examSessionStarted: Boolean,
    showGeofenceMapViewer: Boolean,
    geofenceRuntimeStatus: GeofenceRuntimeStatus,
    geofenceManualRefreshInFlight: Boolean,
    onDismissGeofenceMapViewer: () -> Unit,
    onRefreshGeofenceMapViewer: () -> Unit,
    preparationState: PreparationScreenState,
    preparationActions: PreparationScreenActions,
    runtimeChromeState: ExamRuntimeChromeState,
    runtimeChromeActions: ExamRuntimeChromeActions,
    payload: ExamQrPayload,
    bypassOverlay: Boolean,
    examAlarmController: ExamAlarmController,
    participantCaptureBridge: ExamParticipantCaptureBridge,
    nativeFullscreenBridge: ExamNativeFullscreenBridge,
    keyboardBridge: ExamKeyboardBridge,
    useBuiltInExamKeyboard: Boolean,
    effectiveExamUserAgent: String,
    examAppKey: String,
    fullScreenContainer: FrameLayout,
    fullScreenCustomView: View?,
    onRefreshMapViewerActionLogged: () -> Unit,
    onOverlayObscuredTouch: (ExamOverlayTouchSignal) -> Boolean,
    onShowBuiltInExamKeyboardChange: (Boolean) -> Unit,
    onWebViewInstanceChange: (SecureExamWebView?) -> Unit,
    onHideSystemKeyboard: () -> Unit,
    onWebViewLoadStart: (WebView?, String?) -> Unit,
    onWebViewLoadFinish: (WebView?, String?) -> Unit,
    onWebViewLoadError: (WebView?, String) -> Unit,
    onWebViewHttpError: (WebView?, Int?) -> Unit,
    onWebViewRenderProcessGone: (SecureExamWebView?, Boolean, Int?) -> Boolean,
    onLoadingProgressChange: (WebView?, Float) -> Unit,
    onWebViewErrorMessageChange: (String?) -> Unit,
    onShowCustomView: (View?, WebChromeClient.CustomViewCallback?) -> Unit,
    onHideCustomView: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lowRamProfile = LocalLowRamProfile.current
    val latestBypassOverlay by rememberUpdatedState(bypassOverlay)
    val latestOnOverlayObscuredTouch by rememberUpdatedState(onOverlayObscuredTouch)

    if (!examSessionStarted) {
        ExamPreparationScene(
            showGeofenceMapViewer = showGeofenceMapViewer,
            geofenceRuntimeStatus = geofenceRuntimeStatus,
            isRefreshingGeofence = geofenceManualRefreshInFlight,
            onDismissGeofenceMapViewer = onDismissGeofenceMapViewer,
            onRefreshGeofenceLocation = {
                onRefreshGeofenceMapViewer()
                onRefreshMapViewerActionLogged()
            },
            preparationState = preparationState,
            preparationActions = preparationActions,
            modifier = modifier
        )
        return
    }

    val portalDialogTitle = tr("Exam portal message", "Pesan portal ujian")
    val leavePageMessage = tr(
        "Leave this page? Changes you made may not be saved.",
        "Tinggalkan halaman ini? Perubahan yang belum disimpan bisa hilang."
    )
    ExamRuntimeChrome(
        state = runtimeChromeState,
        actions = runtimeChromeActions,
        modifier = modifier,
        webViewLayer = {
            val webViewBgColor = AppColors.current.background.toArgb()
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    SecureExamWebView(
                        context = context,
                        onObscuredTouchDetected = { touchSignal ->
                            if (!latestBypassOverlay) {
                                latestOnOverlayObscuredTouch(touchSignal)
                            } else {
                                false
                            }
                        }
                    ).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        isFocusable = true
                        isFocusableInTouchMode = true
                        onWebViewInstanceChange(this)
                        setBackgroundColor(webViewBgColor)
                        isLongClickable = false
                        isHapticFeedbackEnabled = false
                        setOnLongClickListener { true }
                        // HTTP cache is shared across WebViews, including on Ultra devices.
                        // This does not clear cookies or IndexedDB needed for stall recovery.
                        clearCache(true)
                        trustedOrigin = examOrigin(payload.examUrl)
                        attachExamParticipantCaptureBridge(participantCaptureBridge)
                        attachExamNativeFullscreenBridge(nativeFullscreenBridge)
                        installExamNativeFullscreenDocumentStartScriptIfSupported()
                        installExamHostHeaders(buildExamHostHeaders(payload.examUrl, examAppKey))
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            runCatching {
                                val policy = resolveExamWebViewRendererPriorityPolicy()
                                setRendererPriorityPolicy(
                                    policy.rendererPriority,
                                    policy.waivedWhenNotVisible
                                )
                            }
                        }
                        attachExamKeyboardBridge(
                            bridge = keyboardBridge,
                            onHideSystemKeyboard = if (useBuiltInExamKeyboard) onHideSystemKeyboard else null
                        )
                        if (!useBuiltInExamKeyboard) {
                            onShowBuiltInExamKeyboardChange(false)
                            post {
                                requestFocus(View.FOCUS_DOWN)
                                requestFocus()
                            }
                        }
                        applyExamWebViewSettings(effectiveExamUserAgent, lowRamProfile)
                        CbxReportHub.attach(this, payload.examUrl, examAppKey, lowRamProfile)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                // Keep the navigation watchdog alive while the page is
                                // still making progress, so a slow-but-working load is
                                // not aborted as a connection failure.
                                (view as? SecureExamWebView)?.onNavigationProgress(newProgress)
                                onLoadingProgressChange(view, newProgress / 100f)
                            }
                            override fun onShowCustomView(
                                view: View?,
                                callback: CustomViewCallback?
                            ) {
                                if (view == null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                onShowCustomView(view, callback)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onShowCustomView(
                                view: View?,
                                requestedOrientation: Int,
                                callback: CustomViewCallback?
                            ) {
                                onShowCustomView(view, callback)
                            }

                            override fun onHideCustomView() {
                                onHideCustomView()
                            }

                            // WebView titles its own dialogs with the page's address.
                            override fun onJsAlert(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: JsResult?
                            ): Boolean = view.showExamJsDialog(message, result, withCancel = false, caller = url, title = portalDialogTitle)

                            override fun onJsConfirm(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: JsResult?
                            ): Boolean = view.showExamJsDialog(message, result, withCancel = true, caller = url, title = portalDialogTitle)

                            override fun onJsPrompt(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                defaultValue: String?,
                                result: JsPromptResult?
                            ): Boolean = view.showExamJsDialog(
                                message,
                                result,
                                withCancel = true,
                                isPrompt = true,
                                caller = url, title = portalDialogTitle,
                                promptDefault = defaultValue
                            )

                            // Current WebViews pass no text of the page's own here.
                            override fun onJsBeforeUnload(
                                view: WebView?,
                                url: String?,
                                message: String?,
                                result: JsResult?
                            ): Boolean = view.showExamJsDialog(
                                message?.takeIf { it.isNotBlank() } ?: leavePageMessage,
                                caller = url, title = portalDialogTitle, result = result,
                                withCancel = true
                            )

                            // Capture JavaScript errors from the exam page for diagnostics.
                            // Important: Do NOT call onWebViewLoadError or modify webViewErrorMessage
                            // here — many websites produce non-fatal console.error() calls (React dev
                            // warnings, analytics failures, CORS errors for tracking pixels, etc.)
                            // that would incorrectly trigger/clear the error overlay and confuse
                            // students during active exams. Uncaught errors are only kept as
                            // evidence, used if the page then renders nothing at all.
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                this@apply.noteConsoleMessage(
                                    consoleMessage?.messageLevel(),
                                    consoleMessage?.message()
                                )
                                if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                    android.util.Log.w(
                                        "ExamWebView",
                                        "JS console error: ${consoleMessage.message()?.take(200)} (line ${consoleMessage.lineNumber()})"
                                    )
                                }
                                return super.onConsoleMessage(consoleMessage)
                            }
                        }
                        webViewClient = createExamWebViewClient(
                            onWebViewLoadStart = onWebViewLoadStart,
                            onWebViewLoadFinish = onWebViewLoadFinish,
                            onWebViewLoadError = onWebViewLoadError,
                            onWebViewHttpError = onWebViewHttpError,
                            onWebViewRenderProcessGone = onWebViewRenderProcessGone,
                            onLoadingProgressChange = onLoadingProgressChange
                        )
                        loadExamUrlSafely(payload.examUrl)
                        requestedExamUrl = payload.examUrl
                    }
                },
                update = { webView ->
                    webView.attachExamParticipantCaptureBridge(participantCaptureBridge)
                    webView.attachExamNativeFullscreenBridge(nativeFullscreenBridge)
                    webView.attachExamKeyboardBridge(
                        bridge = keyboardBridge,
                        onHideSystemKeyboard = if (useBuiltInExamKeyboard) onHideSystemKeyboard else null
                    )
                    if (!useBuiltInExamKeyboard) {
                        onShowBuiltInExamKeyboardChange(false)
                        webView.post {
                            webView.requestFocus(View.FOCUS_DOWN)
                            webView.requestFocus()
                        }
                    }
                    if (webView.requestedExamUrl != payload.examUrl) {
                        webView.loadExamUrlSafely(payload.examUrl)
                        webView.requestedExamUrl = payload.examUrl
                    }
                    webView.updateExamUserAgentSafely(effectiveExamUserAgent)
                    // The page-finish callback installs the fullscreen hook. The keyed
                    // effect synchronizes its state without re-injecting on recomposition.
                    // Note: do NOT clear webViewErrorMessage here — the WebViewClient
                    // callbacks (onReceivedError, onReceivedHttpError) manage the error
                    // state. Clearing it on every recomposition was racing with those
                    // callbacks and hiding errors from the user.
                }
            )
        },
        fullscreenLayer = {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { fullScreenContainer },
                update = { container ->
                    val view = fullScreenCustomView
                    if (view != null && view.parent != container) {
                        (view.parent as? ViewGroup)?.removeView(view)
                        container.removeAllViews()
                        container.addView(
                            view,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                }
            )
        }
    )
}

@Composable
internal fun ExamRuntimeSessionRenderedUi(
    examSessionStarted: Boolean,
    showGeofenceMapViewer: Boolean,
    geofenceRuntimeStatus: GeofenceRuntimeStatus,
    geofenceManualRefreshInFlight: Boolean,
    preparationState: PreparationScreenState,
    preparationActions: PreparationScreenActions,
    runtimeChromeState: ExamRuntimeChromeState,
    runtimeChromeActions: ExamRuntimeChromeActions,
    payload: ExamQrPayload,
    bypassOverlay: Boolean,
    examAlarmController: ExamAlarmController,
    participantCaptureBridge: ExamParticipantCaptureBridge,
    nativeFullscreenBridge: ExamNativeFullscreenBridge,
    keyboardBridge: ExamKeyboardBridge,
    useBuiltInExamKeyboard: Boolean,
    effectiveExamUserAgent: String,
    examAppKey: String,
    fullScreenContainer: FrameLayout,
    fullScreenCustomView: View?,
    runtimeDialogsState: ExamRuntimeDialogsState,
    runtimeDialogsActions: ExamRuntimeDialogsActions,
    pendingSection: DiagnosticSection?,
    uiLanguage: UiLanguage,
    screenPinningMessage: String?,
    securityIssueDialogTitle: String?,
    securityIssueDialogMessage: String?,
    securityIssueDialogCode: String?,
    startExamPreflightState: StartExamPreflightUiState,
    lockTaskRequestPending: Boolean,
    bugReportFeedbackTitle: String?,
    bugReportFeedbackMessage: String?,
    securityUiState: ExamRuntimeSecurityUiState,
    onDismissGeofenceMapViewer: () -> Unit,
    onRefreshGeofenceMapViewer: () -> Unit,
    onRefreshMapViewerActionLogged: () -> Unit,
    onOverlayObscuredTouch: (ExamOverlayTouchSignal) -> Boolean,
    onShowBuiltInExamKeyboardChange: (Boolean) -> Unit,
    onWebViewInstanceChange: (SecureExamWebView?) -> Unit,
    onHideSystemKeyboard: () -> Unit,
    onWebViewLoadStart: (WebView?, String?) -> Unit,
    onWebViewLoadFinish: (WebView?, String?) -> Unit,
    onWebViewLoadError: (WebView?, String) -> Unit,
    onWebViewHttpError: (WebView?, Int?) -> Unit,
    onWebViewRenderProcessGone: (SecureExamWebView?, Boolean, Int?) -> Boolean,
    onLoadingProgressChange: (WebView?, Float) -> Unit,
    onWebViewErrorMessageChange: (String?) -> Unit,
    onShowCustomView: (View?, WebChromeClient.CustomViewCallback?) -> Unit,
    onHideCustomView: () -> Unit,
    onDismissPendingSection: () -> Unit,
    onConfirmPendingSection: (DiagnosticSection) -> Unit,
    onOpenStaticSecurityAppSettings: () -> Unit,
    onOpenStaticSecurityCastSettings: () -> Unit,
    onRefreshStaticSecurityStatus: () -> Unit,
    onSendStaticSecurityReport: (DiagnosticSection) -> Unit,
    onDismissScreenPinningMessage: () -> Unit,
    onDismissSecurityIssueDialog: () -> Unit,
    onRefreshNetworkStatus: () -> Unit,
    onOpenAppPermissionSettings: () -> Unit,
    onDismissBugReportFeedback: () -> Unit,
    onCancelPinningActivation: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppColors.current.background)
        ) {
            ExamRuntimeSessionMainContent(
                examSessionStarted = examSessionStarted,
                showGeofenceMapViewer = showGeofenceMapViewer,
                geofenceRuntimeStatus = geofenceRuntimeStatus,
                geofenceManualRefreshInFlight = geofenceManualRefreshInFlight,
                onDismissGeofenceMapViewer = onDismissGeofenceMapViewer,
                onRefreshGeofenceMapViewer = onRefreshGeofenceMapViewer,
                preparationState = preparationState,
                preparationActions = preparationActions,
                runtimeChromeState = runtimeChromeState,
                runtimeChromeActions = runtimeChromeActions,
                payload = payload,
                bypassOverlay = bypassOverlay,
                examAlarmController = examAlarmController,
                participantCaptureBridge = participantCaptureBridge,
                nativeFullscreenBridge = nativeFullscreenBridge,
                keyboardBridge = keyboardBridge,
                useBuiltInExamKeyboard = useBuiltInExamKeyboard,
                effectiveExamUserAgent = effectiveExamUserAgent,
                examAppKey = examAppKey,
                fullScreenContainer = fullScreenContainer,
                fullScreenCustomView = fullScreenCustomView,
                onRefreshMapViewerActionLogged = onRefreshMapViewerActionLogged,
                onOverlayObscuredTouch = onOverlayObscuredTouch,
                onShowBuiltInExamKeyboardChange = onShowBuiltInExamKeyboardChange,
                onWebViewInstanceChange = onWebViewInstanceChange,
                onHideSystemKeyboard = onHideSystemKeyboard,
                onWebViewLoadStart = onWebViewLoadStart,
                onWebViewLoadFinish = onWebViewLoadFinish,
                onWebViewLoadError = onWebViewLoadError,
                onWebViewHttpError = onWebViewHttpError,
                onWebViewRenderProcessGone = onWebViewRenderProcessGone,
                onLoadingProgressChange = onLoadingProgressChange,
                onWebViewErrorMessageChange = onWebViewErrorMessageChange,
                onShowCustomView = onShowCustomView,
                onHideCustomView = onHideCustomView,
                modifier = Modifier.weight(1f)
            )
            ExamRuntimeDialogsCoordinator(
                pendingSection = pendingSection,
                uiLanguage = uiLanguage,
                runtimeDialogsState = runtimeDialogsState,
                runtimeDialogsActions = runtimeDialogsActions,
                screenPinningMessage = screenPinningMessage,
                securityIssueDialogTitle = securityIssueDialogTitle,
                securityIssueDialogMessage = securityIssueDialogMessage,
                securityIssueDialogCode = securityIssueDialogCode,
                startExamPreflightState = startExamPreflightState,
                isRefreshingNetwork = preparationState.isRefreshingNetwork,
                bugReportFeedbackTitle = bugReportFeedbackTitle,
                bugReportFeedbackMessage = bugReportFeedbackMessage,
                onDismissPendingSection = onDismissPendingSection,
                onConfirmPendingSection = onConfirmPendingSection,
                onDismissScreenPinningMessage = onDismissScreenPinningMessage,
                onDismissSecurityIssueDialog = onDismissSecurityIssueDialog,
                onRefreshNetworkStatus = onRefreshNetworkStatus,
                onOpenAppPermissionSettings = onOpenAppPermissionSettings,
                onDismissBugReportFeedback = onDismissBugReportFeedback,
                onCancelPreflight = {
                    cancelStartExamPreflight(startExamPreflightState)
                },
                lockTaskRequestPending = lockTaskRequestPending,
                examSessionStarted = examSessionStarted,
                onRequestHelp = onSendStaticSecurityReport
            )
            RuntimeStaticSecurityDialogsHost(
                securityUiState = securityUiState,
                onOpenAppSettings = onOpenStaticSecurityAppSettings,
                onOpenCastSettings = onOpenStaticSecurityCastSettings,
                onRefreshStatus = onRefreshStaticSecurityStatus
            )
        }
        // Full-screen pinning overlay — shown when screen pinning is being activated.
        // zIndex ensures it covers everything including dialogs.
        if (preparationState.pinningActivationState.isPending()) {
            PinningActivationOverlay(
                onCancel = onCancelPinningActivation,
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(10f)
            )
        }
    }
}

internal data class ExamRuntimeSessionInputs(
    val payload: ExamQrPayload,
    val adminSettings: AdminSettings,
    val pendingDirectLinkSaveLog: String?,
    val pendingRecoveryEventDetails: String?,
    val examSessionRecoveryNonce: Long,
    val deviceTimeBaselineWallClockMillis: Long,
    val deviceTimeBaselineElapsedRealtimeMillis: Long
)

internal data class ExamRuntimeSessionCallbacks(
    val onDirectLinkSaveLogConsumed: () -> Unit,
    val onRecoveryEventConsumed: () -> Unit,
    val onExamSessionStartedStateChange: (Boolean) -> Unit,
    val onExit: () -> Unit
)
