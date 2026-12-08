package com.coblax.examlock.ui.exam

import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Reject broken TLS even when the server is reachable. Explicit HTTP still carries a warning. */
class ExamWebViewInsecureSiteTest {
    @get:Rule val testName = org.junit.rules.TestName()

    @get:Rule
    val composeRule = createComposeRule()

    private var webView: SecureExamWebView? = null
    private val loadErrors = ConcurrentLinkedQueue<String>()
    private val successfulLoads = AtomicInteger()
    private val events = ConcurrentLinkedQueue<String>()
    private var localServer: ServerSocket? = null

    @Before
    fun needsInternet() {
        if (testName.methodName == "localUntrustedCertificateIsRejected") return
        val reachable = runCatching {
            Socket().use { it.connect(InetSocketAddress("badssl.com", 443), 5_000) }
        }.isSuccess
        assumeTrue("badssl.com is not reachable from this device", reachable)
    }

    @After
    fun cleanup() {
        composeRule.runOnIdle {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
        localServer?.close()
    }

    /** A page on this device answering every request with [response]. */
    private fun serveLocally(response: String, socket: ServerSocket = ServerSocket(0)): String {
        localServer = socket
        Thread({
            while (!socket.isClosed) {
                try {
                    socket.accept().use { connection ->
                        val input = connection.getInputStream().bufferedReader()
                        while (!input.readLine().isNullOrEmpty()) { }
                        connection.getOutputStream().apply {
                            write(response.toByteArray())
                            flush()
                        }
                    }
                } catch (_: IOException) {
                    if (socket.isClosed) break
                }
            }
        }, "exam-insecure-site-http").apply { isDaemon = true; start() }
        val scheme = if (socket is javax.net.ssl.SSLServerSocket) "https" else "http"
        return "$scheme://localhost:${socket.localPort}/ujian"
    }

    private fun redirectingTo(target: String) = serveLocally(
        "HTTP/1.1 302 Found\r\nLocation: $target\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
    )

    private fun open(url: String) {
        composeRule.setContent {
            AndroidView(factory = { context ->
                SecureExamWebView(context).apply {
                    webView = this
                    requestedExamUrl = url
                    // WebView remembers "proceed" per host for the whole process; the app
                    // clears it with every exam WebView it throws away, and so does this.
                    clearSslPreferences()
                    val exam = createExamWebViewClient(
                        onWebViewLoadStart = { _, path -> events.add("start: $path") },
                        onWebViewLoadFinish = { _, path ->
                            events.add("success: $path")
                            successfulLoads.incrementAndGet()
                        },
                        onWebViewLoadError = { _, message ->
                            events.add("error: $message")
                            loadErrors.add(message)
                        },
                        onWebViewHttpError = { _, code -> events.add("http error: $code") },
                        onWebViewRenderProcessGone = { _, _, _ -> true },
                        onLoadingProgressChange = { _, _ -> }
                    )
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) =
                            exam.shouldOverrideUrlLoading(view, request)

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            events.add("raw start: $url")
                            exam.onPageStarted(view, url, favicon)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            events.add("raw finish: $url")
                            exam.onPageFinished(view, url)
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            events.add("raw ssl: ${error?.primaryError} ${error?.url}")
                            exam.onReceivedSslError(view, handler, error)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            events.add(
                                "raw error: main=${request?.isForMainFrame} ${error?.errorCode} " +
                                    "${error?.description} ${request?.url}"
                            )
                            exam.onReceivedError(view, request, error)
                        }
                    }
                    loadUrl(url)
                }
            })
        }
    }

    private fun awaitSettled(url: String) {
        try {
            composeRule.waitUntil(25_000) { successfulLoads.get() >= 1 || loadErrors.isNotEmpty() }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError("$url never settled. Events: ${events.joinToString(" | ")}", timeout)
        }
    }

    /** The page opens; the footer and the admin learn the connection is unprotected. */
    private fun assertOpensWithAWarning(url: String, landsOn: String = url, insecurity: Array<String>) {
        open(url)
        awaitSettled(url)
        composeRule.runOnIdle {
            assertTrue("Events: ${events.joinToString(" | ")}", loadErrors.isEmpty())
            assertEquals(1, successfulLoads.get())
            val state = webView!!.navigationState
            val actual = state.insecurityOf(landsOn)
            assertTrue("$actual not in ${insecurity.toList()}", actual in insecurity)
        }
    }

    private fun assertCertificateRejected(url: String) {
        open(url)
        awaitSettled(url)
        composeRule.runOnIdle {
            assertTrue(events.toString(), events.any { it.startsWith("raw ssl:") })
            assertTrue(events.toString(), loadErrors.isNotEmpty())
            assertEquals(0, successfulLoads.get())
        }
    }

    @Test fun localUntrustedCertificateIsRejected() {
        val alias = "cbx-test-" + java.util.UUID.randomUUID()
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val generator = java.security.KeyPairGenerator.getInstance("EC", "AndroidKeyStore")
            generator.initialize(android.security.keystore.KeyGenParameterSpec.Builder(alias,
                android.security.keystore.KeyProperties.PURPOSE_SIGN)
                // Conscrypt signs the already hashed handshake with NONEwithECDSA.
                .setDigests("NONE", "SHA-256")
                .setCertificateSubject(javax.security.auth.x500.X500Principal("CN=localhost"))
                .build())
            val pair = generator.generateKeyPair()
            val cert = store.getCertificate(alias) as java.security.cert.X509Certificate
            val manager = object : javax.net.ssl.X509ExtendedKeyManager() {
                override fun getPrivateKey(name: String?) = pair.private
                override fun getCertificateChain(name: String?) = arrayOf(cert)
                override fun getClientAliases(type: String?, issuers: Array<out java.security.Principal>?) = null
                override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out java.security.Principal>?, socket: Socket?) = null
                override fun getServerAliases(type: String?, issuers: Array<out java.security.Principal>?) =
                    if (type == "EC") arrayOf(alias) else null
                override fun chooseServerAlias(type: String?, issuers: Array<out java.security.Principal>?, socket: Socket?) =
                    if (type == "EC") alias else null
                override fun chooseEngineServerAlias(type: String?, issuers: Array<out java.security.Principal>?, engine: javax.net.ssl.SSLEngine?) =
                    if (type == "EC") alias else null
            }
            val tls = javax.net.ssl.SSLContext.getInstance("TLS").apply { init(arrayOf(manager), null, null) }
            val socket = tls.serverSocketFactory.createServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress())
            assertCertificateRejected(serveLocally("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n", socket))
        } finally {
            store.deleteEntry(alias)
        }
    }

    @Test fun expiredCertificateIsRejected() = assertCertificateRejected("https://expired.badssl.com/")
    @Test fun wrongHostIsRejected() = assertCertificateRejected("https://wrong.host.badssl.com/")
    @Test fun selfSignedIsRejected() = assertCertificateRejected("https://self-signed.badssl.com/")
    @Test fun untrustedRootIsRejected() = assertCertificateRejected("https://untrusted-root.badssl.com/")
    @Test fun bareAddressIsRejected() = assertCertificateRejected("https://expired.badssl.com")
    @Test fun redirectedCertificateIsRejected() =
        assertCertificateRejected(redirectingTo("https://expired.badssl.com/"))

    @Test
    fun plainHttpOpensWithAWarning() =
        assertOpensWithAWarning("http://http.badssl.com/", insecurity = arrayOf("cleartext_http"))

    /** Only the exam's own pages are let through; another site's broken certificate is not. */
    @Test
    fun aThirdPartyResourceWithABrokenCertificateIsStillRefused() {
        val url = serveLocally(
            "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nConnection: close\r\n\r\n" +
                "<html><body><h1>Soal 1</h1><img src=\"https://expired.badssl.com/icons/icon-red.png\"></body></html>"
        )
        open(url)
        awaitSettled(url)
        composeRule.waitUntil(15_000) { events.any { it.startsWith("raw ssl:") } }
        composeRule.runOnIdle {
            val state = webView!!.navigationState
            assertTrue(loadErrors.isEmpty())
            assertFalse(state.isInsecureCertificateAccepted("expired.badssl.com"))
            assertEquals(1, state.pageBreakage.failedResources)
        }
    }

    /** The footer must say unprotected, not plainly Online, and never Offline. */
    @Test
    fun serverProbeCallsUnprotectedSitesInsecure() {
        listOf(
            "https://expired.badssl.com/",
            "https://wrong.host.badssl.com/",
            "https://self-signed.badssl.com/",
            "https://untrusted-root.badssl.com/",
            "http://http.badssl.com/"
        ).forEach { url ->
            // One retry: the public test hosts are a long way from a school network.
            val result = runBlocking {
                probeExamServerFooterStatus(url).takeIf { it.status == ExamServerFooterStatus.Insecure }
                    ?: probeExamServerFooterStatus(url)
            }
            assertEquals("$url -> ${result.reason}", ExamServerFooterStatus.Insecure, result.status)
        }
    }

    @Test
    fun serverProbeStillCallsAGoodCertificateOnline() {
        val result = runBlocking { probeExamServerFooterStatus("https://badssl.com/") }
        assertEquals(result.reason, ExamServerFooterStatus.Online, result.status)
    }

    /**
     * A P-384 certificate: Android 7.0's own TLS cannot use it but the WebView can, so the
     * exam opens as a normal secure page and the probe's handshake fallback calls it Online.
     */
    @Test
    fun p384CertificateOpensAsASecurePage() {
        open("https://ecc384.badssl.com/")
        awaitSettled("https://ecc384.badssl.com/")
        composeRule.runOnIdle {
            assertTrue("Events: ${events.joinToString(" | ")}", loadErrors.isEmpty())
            assertEquals(null, webView!!.navigationState.insecurityOf("https://ecc384.badssl.com/"))
        }
        val probe = runBlocking { probeExamServerFooterStatus("https://ecc384.badssl.com/") }
        assertEquals(probe.reason, ExamServerFooterStatus.Online, probe.status)
    }
}
