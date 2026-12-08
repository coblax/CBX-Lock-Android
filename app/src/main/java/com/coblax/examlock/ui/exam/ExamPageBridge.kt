package com.coblax.examlock.ui.exam

import android.webkit.JavascriptInterface
import com.coblax.examlock.ExamParticipantCaptureBridge
import java.net.URI
import java.util.Locale
import java.util.UUID

internal fun examOrigin(url: String?): String? = runCatching {
    val uri = URI(url ?: return null)
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if (scheme !in setOf("http", "https") || uri.rawUserInfo != null) return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val defaultPort = if (scheme == "https") 443 else 80
    val port = if (uri.port == -1 || uri.port == defaultPort) "" else ":${uri.port}"
    "$scheme://$host$port"
}.getOrNull()

// Android exposes JavascriptInterface to every frame. Only the trusted top document
// receives the per-view capability. Keep synchronous fullscreen support on old WebViews.
internal class ExamPageBridge {
    private val capability = UUID.randomUUID().toString()
    @Volatile var participant: ExamParticipantCaptureBridge? = null
    @Volatile var keyboard: ExamKeyboardBridge? = null
    @Volatile var fullscreen: ExamNativeFullscreenBridge? = null

    @JavascriptInterface
    fun capture(key: String?, data: String?, source: String?) {
        if (key == capability && (data?.length ?: 0) <= 65536 && (source?.length ?: 0) <= 256)
            participant?.onParticipantContextCaptured(data, source)
    }

    @JavascriptInterface
    fun focus(key: String?, value: Boolean) {
        if (key == capability) keyboard?.onEditableFocusChanged(value)
    }

    @JavascriptInterface
    fun active(key: String?) = key == capability && fullscreen?.isActive() == true

    @JavascriptInterface
    fun fullscreen(key: String?) = key == capability && fullscreen?.requestNativeFullscreen() == true

    fun installScript(origin: String): String {
        require(examOrigin(origin) == origin)
        return """
            (function() {
              if (window !== window.top || location.origin !== '$origin') return;
              var api = window.CbxPageTransport, key = '$capability';
              if (!api) return;
              window.ExamParticipantCaptureBridge = {
                onParticipantContextCaptured: function(data, source) { api.capture(key, data, source); }
              };
              window.ExamKeyboardBridge = {
                onEditableFocusChanged: function(value) { api.focus(key, !!value); }
              };
              window.CBTNativeFullscreenHostBridge = {
                isActive: function() { return api.active(key); },
                requestNativeFullscreen: function() { return api.fullscreen(key); }
              };
            })();
        """.trimIndent()
    }
}
