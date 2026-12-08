package com.coblax.examlock.ui.exam

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs [ExamSiteInfoProbeScript] in a real WebView against markup shaped like CBX Exam
 * System's pages (exam top bar from exam-client.tsx, student home header from
 * siswa/page.tsx), so a markup change there shows up here rather than as an empty Info.
 */
class ExamSiteInfoProbeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var webView: WebView? = null

    @After
    fun tearDown() {
        instrumentation.runOnMainSync { webView?.destroy() }
    }

    @Test
    fun examPageTopBarIsRead() {
        val site = probe("https://exam.test/ujian/42", ExamPageHtml)!!
        assertEquals("ujian", site.page)
        assertEquals("Siti Aminah", site.nama)
        assertEquals("12345", site.nis)
        assertEquals("R07", site.ruang)
        assertEquals("Matematika Wajib", site.paket)
        assertEquals("Offline", site.simpan)
        assertEquals(3, site.tertunda)
        assertEquals(12, site.dijawab)
        assertEquals(40, site.total)
        assertEquals("1:05:09", site.sisaWaktu)
        assertEquals("XII TKJ 1", site.kelas)
        assertEquals("Ruang 7", site.ruangNama)
    }

    @Test
    fun studentHomeIsReadAndItsClassCarriesIntoTheExamPage() {
        val home = probe("https://exam.test/siswa", HomePageHtml)!!
        assertEquals("siswa", home.page)
        assertEquals("Siti Aminah", home.nama)
        assertEquals("12345", home.nis)
        assertEquals("XII TKJ 1", home.kelas)

        // Same origin and tab, as after the site's in-page link: no embedded class data.
        val exam = probe("https://exam.test/ujian/42", ExamPageHtml.replace(EmbeddedData, ""), reuse = true)!!
        assertEquals("XII TKJ 1", exam.kelas)
        assertNull(exam.ruangNama)
    }

    @Test
    fun otherPagesReportOnlyThatTheyAreOther() {
        val site = probe("https://exam.test/login", "<html><body><h1>Masuk</h1></body></html>")!!
        assertEquals("lain", site.page)
        assertNull(site.nama)
    }

    @Test
    fun recreatedWebViewReadsAnswersFromSameOriginStorage() {
        // Serve a synthetic sync acknowledgement on loopback. No CBT account or real
        // answer is involved. The test verifies that the page waits for this response.
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 30_000
            val received = AtomicReference<String?>()
            val worker = Thread {
                runCatching {
                    // WebView can request a favicon or open a speculative connection.
                    while (received.get() == null) {
                        try {
                            server.accept().use { socket ->
                                socket.soTimeout = 2_000
                                val input = socket.getInputStream().bufferedReader()
                                val request = input.readLine().orEmpty()
                                val sync = request.startsWith("POST /api/ujian/sync ")
                                var contentLength = 0
                                while (true) {
                                    val header = input.readLine()?.takeIf(String::isNotEmpty) ?: break
                                    if (header.startsWith("Content-Length:", ignoreCase = true)) {
                                        contentLength = header.substringAfter(':').trim().toIntOrNull() ?: 0
                                    }
                                }
                                repeat(contentLength.coerceIn(0, 100)) { input.read() }
                                val body = if (sync) """{"ok":true,"seqTersimpan":1}""" else ""
                                val status = if (sync) "200 OK" else "204 No Content"
                                socket.getOutputStream().write(
                                    ("HTTP/1.1 $status\r\nContent-Type: application/json\r\n" +
                                        "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray()
                                )
                                if (sync) received.set(request)
                            }
                        } catch (_: java.net.SocketTimeoutException) {
                            if (server.isClosed) break
                        }
                    }
                }
            }.apply { isDaemon = true }
            val url = "http://127.0.0.1:${server.localPort}/ujian/42"
            writeAndRestoreAnswer(url)
            worker.start()
            awaitPageValue("""
                (function() {
                    if (!window.cbxTestSyncStarted) {
                        window.cbxTestSyncStarted = true;
                        fetch('/api/ujian/sync', { method: 'POST', body: 'simulation' })
                            .then(function(r) { return r.ok ? r.json() : null; })
                            .then(function(r) {
                                if (!r || !r.ok || r.seqTersimpan !== 1) return;
                                document.querySelector('header span').textContent = 'Terkirim ke server';
                                window.cbxTestSyncAccepted = true;
                            });
                    }
                    return window.cbxTestSyncAccepted === true;
                })()
            """.trimIndent())
            assertTrue(received.get()?.startsWith("POST /api/ujian/sync ") == true)
            awaitPageValue("JSON.parse($ExamSiteInfoProbeScript).simpan === 'Terkirim ke server'")
        }
    }

    private fun writeAndRestoreAnswer(url: String) {
        val offlinePage = ExamPageHtml.replace(
            "</body>",
            """<script>
            var request = indexedDB.open('cbx-test-answers', 1);
            request.onupgradeneeded = function() { request.result.createObjectStore('snapshots'); };
            request.onsuccess = function() {
              var db = request.result;
              var tx = db.transaction('snapshots', 'readwrite');
              tx.objectStore('snapshots').put('simulation', 42);
              tx.oncomplete = function() {
                db.close();
                document.querySelector('header span').textContent = 'Tersimpan di perangkat \u00b7 1';
                window.cbxTestAnswerPersisted = true;
              };
            };
            </script></body>"""
        )
        probe(url, offlinePage)
        awaitPageValue("window.cbxTestAnswerPersisted === true")
        awaitPageValue("JSON.parse($ExamSiteInfoProbeScript).simpan === 'Tersimpan di perangkat'")

        val recoveryPage = ExamPageHtml.replace("Offline · 3", "Menyimpan…").replace(
            "</body>",
            """<script>
            var request = indexedDB.open('cbx-test-answers', 1);
            request.onsuccess = function() {
              var db = request.result;
              var tx = db.transaction('snapshots', 'readonly');
              var answer = tx.objectStore('snapshots').get(42);
              tx.oncomplete = function() { db.close(); window.cbxTestAnswerRestored = answer.result === 'simulation'; };
            };
            </script></body>"""
        )
        assertEquals("Menyimpan", probe(url, recoveryPage)?.simpan)
        awaitPageValue("window.cbxTestAnswerRestored === true")
    }

    private fun awaitPageValue(expression: String) {
        repeat(60) {
            val answer = AtomicReference<String?>()
            val answered = CountDownLatch(1)
            instrumentation.runOnMainSync {
                webView!!.evaluateJavascript(expression) { value ->
                    answer.set(value)
                    answered.countDown()
                }
            }
            assertTrue(answered.await(10, TimeUnit.SECONDS))
            if (answer.get() == "true") return
            Thread.sleep(200)
        }
        throw AssertionError("The simulated portal did not report the expected storage state")
    }

    private fun probe(url: String, html: String, reuse: Boolean = false): ExamSiteInfo? {
        val loaded = CountDownLatch(1)
        val result = AtomicReference<String?>()
        val answered = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val view = webView.takeIf { reuse } ?: SecureExamWebView(instrumentation.targetContext).also { created ->
                (webView as? SecureExamWebView)?.let(::destroyExamWebViewInstance)
                webView = created
                created.settings.javaScriptEnabled = true
                created.settings.domStorageEnabled = true
            }
            view.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    loaded.countDown()
                }
            }
            view.loadDataWithBaseURL(url, html, "text/html", "utf-8", null)
        }
        assertTrue("page loaded", loaded.await(15, TimeUnit.SECONDS))
        instrumentation.runOnMainSync {
            webView!!.evaluateExamJavascriptSafely(ExamSiteInfoProbeScript) {
                result.set(it)
                answered.countDown()
            }
        }
        assertTrue("probe answered", answered.await(10, TimeUnit.SECONDS))
        return parseExamSiteInfo(result.get())
    }

    private companion object {
        // React writes the RSC payload into script tags with escaped quotes.
        const val EmbeddedData =
            "<script>self.__next_f.push([1,\"{\\\"peserta\\\":{\\\"namaSiswa\\\":\\\"Siti Aminah\\\"," +
                "\\\"kelasNama\\\":\\\"XII TKJ 1\\\",\\\"ruangKode\\\":\\\"R07\\\",\\\"ruangNama\\\":\\\"Ruang 7\\\"}}\"])</script>"

        val ExamPageHtml = """
            <html><body><div data-area-siswa>
            <header>
              <div>
                <div>
                  <p title="Matematika Wajib">Matematika Wajib</p>
                  <p class="hidden sm:flex">
                    <span><svg></svg>Offline · 3</span>
                    <span>·</span>
                    <span>12/40 dijawab</span>
                    <span class="hidden md:inline">· Siti Aminah · NIS 12345 · R07</span>
                  </p>
                </div>
                <p class="sm:hidden">
                  <span><svg></svg>Offline · 3</span>
                  <span>·</span>
                  <span>12/40</span>
                </p>
                <button aria-label="Ukuran huruf &amp; info peserta"><span>Aa</span></button>
                <div role="timer" aria-label="Sisa waktu"><svg></svg>1:05:09</div>
              </div>
            </header>
            <main><p>Soal 1</p></main>
            </div>
            $EmbeddedData
            </body></html>
        """.trimIndent()

        val HomePageHtml = """
            <html><body>
            <header><p>Selamat datang</p></header>
            <div>
              <p>Siswa</p>
              <h1>Siti Aminah</h1>
              <div class="mt-1 flex">
                <span>NIS 12345</span>
                <span>XII TKJ 1</span>
                <span>Teknik Komputer dan Jaringan</span>
              </div>
            </div>
            </body></html>
        """.trimIndent()
    }
}
