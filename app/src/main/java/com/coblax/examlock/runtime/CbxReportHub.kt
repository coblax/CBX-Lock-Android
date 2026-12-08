package com.coblax.examlock.runtime

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebView
import com.coblax.examlock.BuildConfig
import com.coblax.examlock.LowRamProfile
import com.coblax.examlock.LowRamTier
import com.coblax.examlock.config.AdminKeyCbxReportEnabled
import com.coblax.examlock.config.AdminPreferencesName
import com.coblax.examlock.config.DefaultCbxReportEnabled
import com.coblax.examlock.model.DiagnosticEventLevel
import com.coblax.examlock.ui.exam.ExamHostHeaders
import com.coblax.examlock.ui.exam.buildExamHostHeaders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.InputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

/**
 * Sends exam events and heartbeats to the school's own CBX Exam System
 * (`/api/lock/laporan`, contract v1, see CbxReportCore.kt).
 *
 * Lives only during an exam session: [attach] when the exam WebView is created, [onDiagnostic] for
 * every diagnostic event, [detach] when the session is cleared. It never touches the exam itself:
 * every failure is swallowed, nothing is shown to the student, and the server decides whether
 * anything is stored (its switch on the Laporan CBX Lock page).
 *
 * The request carries the same User-Agent, X-Requested-With, app key header and login cookie as the
 * exam WebView, so the server checks it exactly like the exam page.
 */
internal object CbxReportHub {
    private const val PrefsName = "cbx_report"
    private const val KeyQueue = "queue"
    private const val KeyOrigin = "origin"
    private const val KeyDeviceId = "device_id"
    private const val KeyLastStatus = "last_status"
    private const val KeyAbsentOrigin = "absent_origin"
    private const val KeyAbsentUntil = "absent_until"
    private const val MaxMovesPerSession = 2
    private const val ConnectTimeoutMs = 10_000
    private const val ReadTimeoutMs = 15_000
    private const val MaxResponseBytes = 16 * 1024
    private const val FinalFlushTimeoutMs = 5_000L

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var wake = Channel<Unit>(Channel.CONFLATED)
    /** Network is back (NETWORK_OFFLINE_RECOVERED): ends an offline backoff wait at once. */
    @Volatile private var onlineWake = Channel<Unit>(Channel.CONFLATED)

    private var appContext: Context? = null
    private var loopJob: Job? = null
    private var webViewRef: WeakReference<WebView>? = null
    private var queue: MutableList<CbxReportEvent> = ArrayList()
    /** Opening code -> its event, until the closing code arrives (offline -> back online, ...). */
    private val openPairs = HashMap<String, CbxReportOpenEvent>()

    @Volatile private var session: String? = null
    @Volatile private var origin: String? = null
    @Volatile private var userAgent: String = ""
    @Volatile private var hostHeaders: ExamHostHeaders? = null
    @Volatile private var lowRam: Boolean = false
    @Volatile private var tier: LowRamTier = LowRamTier.Normal
    /** Server switched reports off or has no API: events are not even queued. */
    @Volatile private var paused: Boolean = false
    /** Queue changed since it was last written to disk. */
    @Volatile private var dirty: Boolean = false
    @Volatile private var lastPersistAt: Long = 0L
    @Volatile private var profileName: String = "normal"
    @Volatile private var lastPesertaId: Int? = null
    @Volatile private var sendAll: Boolean = false
    /** Batch limits for this session: the server's GET values, halved after each 413. */
    @Volatile private var maxEventsPerPost: Int = CbxReportMaxEventsPerPost
    @Volatile private var maxBytesPerPost: Int = CbxReportMaxBytes
    private var sequence = 0L
    /** Latest bypass state from the exam screen, and the one this session already reported. */
    @Volatile private var bypassState: CbxReportBypassState? = null
    private var bypassReported: CbxReportBypassState? = null
    /** Bypassed checks whose condition is really on (adb -> "usb"), and the state this session reported. */
    @Volatile private var bypassedActive: Map<String, String>? = null
    private var bypassedReported: Map<String, String>? = null

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(AdminPreferencesName, Context.MODE_PRIVATE)
            .getBoolean(AdminKeyCbxReportEnabled, DefaultCbxReportEnabled)

    /** Called on the main thread right after the exam WebView got its user agent. */
    fun attach(webView: WebView, examUrl: String, appKey: String, lowRamProfile: LowRamProfile) {
        runCatching {
            val context = webView.context.applicationContext
            if (!isEnabled(context)) {
                stopLoop()
                return
            }
            val newOrigin = originOf(examUrl)?.takeIf { it.startsWith("https://") } ?: run { stopLoop(); return }
            synchronized(lock) {
                appContext = context
                webViewRef = WeakReference(webView)
                userAgent = webView.settings.userAgentString.orEmpty()
                hostHeaders = buildExamHostHeaders(examUrl, appKey)
                lowRam = lowRamProfile.tier != LowRamTier.Normal
                tier = lowRamProfile.tier
                profileName = lowRamProfile.tier.name.lowercase(Locale.ROOT)
                // A new WebView of the same running session (renderer restart): keep the session.
                if (session != null && origin == newOrigin && loopJob?.isActive == true) return
                val prefs = prefs(context)
                // This server had no report API a short while ago: stay completely silent (no queue, no requests).
                if (prefs.getString(KeyAbsentOrigin, null) == newOrigin &&
                    prefs.getLong(KeyAbsentUntil, 0L) > System.currentTimeMillis()
                ) {
                    loopJob?.cancel()
                    loopJob = null
                    session = null
                    queue = ArrayList()
                    return
                }
                val stored = if (prefs.getString(KeyOrigin, null) == newOrigin) {
                    deserializeCbxReportQueue(prefs.getString(KeyQueue, null), System.currentTimeMillis())
                } else {
                    emptyList()
                }
                // Events without a pesertaId (before login) survive an app restart for a short while only.
                queue = trimCbxReportQueue(restoreCbxReportQueue(stored, System.currentTimeMillis()), cbxReportQueueLimit(tier))
                    .toMutableList()
                paused = false
                origin = newOrigin
                session = UUID.randomUUID().toString().replace("-", "").take(16)
                sequence = 0
                openPairs.clear()
                bypassReported = null
                bypassedReported = null
                lastPesertaId = cbxReportPesertaIdFromUrl(examUrl)
                sendAll = false
                persistLocked(context)
            }
            onDiagnostic(
                code = "CBX_SESSION_STARTED",
                details = "profil=$profileName | sdk=${Build.VERSION.SDK_INT}",
                level = DiagnosticEventLevel.INFO
            )
            reportBypassIfChanged()
            reportBypassedIfChanged()
            startLoop()
        }
    }

    /**
     * Every diagnostic event of the exam runtime. Cheap: builds one small object, no I/O.
     * A closing code (back online, mirror cleared, ...) closes its opening event with a duration;
     * the same code again within 10 s raises the queued event's `ulang` count instead of a new event.
     */
    fun onDiagnostic(code: String, details: String, level: DiagnosticEventLevel) {
        val currentSession = session ?: return
        if (cbxReportIsBackOnline(code)) onlineWake.trySend(Unit)
        if (paused) return
        runCatching {
            val limit = cbxReportQueueLimit(tier)
            val wakeUp = synchronized(lock) {
                sequence += 1
                // Queued even when unmapped: the server may ask for every event (test mode). Unmapped
                // events are dropped before sending when it does not.
                val event = buildCbxReportEvent(
                    code = code,
                    details = details,
                    level = level,
                    session = currentSession,
                    sequence = sequence,
                    nowMillis = System.currentTimeMillis(),
                    pesertaId = lastPesertaId,
                    sendAll = true
                ) ?: return@synchronized false
                dirty = true
                val open = cbxReportPairStartOf(code)?.let { openPairs.remove(it) }
                if (open != null) {
                    val (closed, extra) = closeCbxReportPair(queue, open, event)
                    queue = closed.toMutableList()
                    extra?.let { queue = appendCbxReportQueue(queue, it, limit).toMutableList() }
                    return@synchronized false
                }
                if (cbxReportIsPairStart(code)) {
                    openPairs[code] = CbxReportOpenEvent(event.id, event.t, event.kind, event.level, event.pesertaId)
                }
                val merged = mergeCbxReportRepeat(queue, event)
                if (merged != null) {
                    queue = merged.toMutableList()
                    return@synchronized false
                }
                queue = appendCbxReportQueue(queue, event, limit).toMutableList()
                event.level == "berat"
            }
            if (wakeUp) {
                // Severe: on disk at once (the phone may kill the app while offline), then try to send.
                persistIfDue(severe = true)
                wake.trySend(Unit)
            }
        }
    }

    /**
     * Bypasses of the running exam (Secret Admin switches + exam QR + broken seals). Reported once
     * per session when any is on, and again whenever the set changes (also when all go off).
     */
    fun onBypassState(state: CbxReportBypassState) {
        bypassState = state
        runCatching { reportBypassIfChanged() }
    }

    /**
     * Real state of the bypassed checks (USB debugging on while ADB is bypassed, ...). Reported as
     * one info event per change; the heartbeat carries the current keys as `bypass_aktif`.
     */
    fun onBypassedConditions(active: Map<String, String>) {
        bypassedActive = active
        runCatching { reportBypassedIfChanged() }
    }

    private fun reportBypassedIfChanged() {
        val active = bypassedActive ?: return
        if (session == null) return
        val send = synchronized(lock) {
            val last = bypassedReported
            if (last == active || (last == null && active.isEmpty())) return@synchronized false
            bypassedReported = active
            true
        }
        if (send) onDiagnostic(CbxReportBypassedConditionCode, cbxReportBypassedDetails(active), DiagnosticEventLevel.INFO)
    }

    private fun reportBypassIfChanged() {
        val state = bypassState ?: return
        if (session == null) return
        val send = synchronized(lock) {
            val last = bypassReported
            if (last == state || (last == null && state.isEmpty)) return@synchronized false
            bypassReported = state
            true
        }
        if (send) onDiagnostic(CbxReportBypassCode, state.details(), cbxReportBypassLevel(state))
    }

    /**
     * Session cleared (back to menu, exit). Called before the cookies are cleared: the cookie is
     * captured now and the last events are sent in the background, at most [FinalFlushTimeoutMs].
     */
    fun detach(reason: String) {
        if (session == null) return
        if (paused) {
            stopLoop()
            bypassState = null
            bypassedActive = null
            return
        }
        runCatching {
            onDiagnostic("CBX_SESSION_ENDED", "alasan=$reason", DiagnosticEventLevel.INFO)
            val target = origin ?: return
            val cookie = runCatching { CookieManager.getInstance().getCookie(target + CbxReportPath) }.getOrNull()
            val pesertaId = lastPesertaId
            val finalSession = session ?: return
            stopLoop()
            // The next exam reports its own bypasses; never carry this one's over.
            bypassState = null
            bypassedActive = null
            scope.launch {
                withTimeoutOrNull(FinalFlushTimeoutMs) {
                    sendOnce(target, cookie, CbxReportHeartbeat(finalSession, pesertaId, emptyMap()))
                }
                synchronized(lock) { appContext?.let { persistLocked(it) } }
            }
        }
    }

    /** One line for the admin screen: last server answer, queue size, time. */
    fun lastStatus(context: Context): String? =
        prefs(context).getString(KeyLastStatus, null)

    // ---- loop ----

    private fun startLoop() {
        synchronized(lock) {
            loopJob?.cancel()
            wake = Channel(Channel.CONFLATED)
            onlineWake = Channel(Channel.CONFLATED)
            maxEventsPerPost = CbxReportMaxEventsPerPost
            maxBytesPerPost = CbxReportMaxBytes
            val mySession = session ?: return
            loopJob = scope.launch { runLoop(mySession) }
        }
    }

    private fun stopLoop() {
        synchronized(lock) {
            loopJob?.cancel()
            loopJob = null
            session = null
            webViewRef = null
        }
    }

    private suspend fun runLoop(mySession: String) {
        var discovery: CbxReportDiscovery? = null
        var failures = 0
        var moves = 0
        while (scope.isActive && session == mySession) {
            val target = origin ?: return
            if (discovery == null || !discovery.enabled) {
                val answer = request(target, "GET", null, null)
                if (answer == null) {
                    failures += 1
                    saveStatus("offline", queueSize())
                    persistIfDue(severe = false)
                    waitForNetwork(cbxReportRetryMillis(failures, networkError = true))
                    continue
                }
                when (val probe = classifyCbxReportProbe(answer.status, answer.body, answer.location, target)) {
                    is CbxReportProbe.Absent -> {
                        // Older server or another exam system: silent until the next session (and 6 h for this server).
                        goSilent(target, "TIDAK ADA API (HTTP ${answer.status})")
                        return
                    }
                    is CbxReportProbe.Moved -> {
                        moves += 1
                        if (moves > MaxMovesPerSession) {
                            goSilent(target, "REDIRECT")
                            return
                        }
                        origin = probe.origin
                        continue
                    }
                    is CbxReportProbe.Temporary -> {
                        failures += 1
                        saveStatus("HTTP ${answer.status}", queueSize())
                        persistIfDue(severe = false)
                        waitFor(cbxReportRetryMillis(failures, networkError = false), wakeable = false)
                        continue
                    }
                    is CbxReportProbe.Found -> {
                        failures = 0
                        discovery = probe.discovery
                        sendAll = probe.discovery.sendAll
                        maxEventsPerPost = minOf(maxEventsPerPost, probe.discovery.maxEvents)
                        maxBytesPerPost = minOf(maxBytesPerPost, probe.discovery.maxBytes)
                        if (!probe.discovery.enabled) {
                            pauseAndClear("NONAKTIF")
                            waitFor(CbxReportDisabledRecheckMillis, wakeable = false)
                            continue
                        }
                        if (paused) {
                            // Switched on again: report the current bypasses once more.
                            paused = false
                            synchronized(lock) {
                                bypassReported = null
                                bypassedReported = null
                            }
                            reportBypassIfChanged()
                            reportBypassedIfChanged()
                        }
                    }
                }
            }
            val (url, cookie) = readPage()
            cbxReportPesertaIdFromUrl(url)?.let { lastPesertaId = it }
            val heartbeat = CbxReportHeartbeat(mySession, lastPesertaId, heartbeatStatus(url))
            when (val outcome = sendOnce(target, cookie, heartbeat)) {
                is CbxReportOutcome.Accepted -> {
                    failures = 0
                    sendAll = outcome.sendAll
                    discovery = discovery.copy(heartbeatSeconds = outcome.heartbeatSeconds, sendAll = outcome.sendAll)
                    if (queueSize() > 0) waitFor(1_000L)
                    else waitFor(cbxReportHeartbeatMillis(discovery.heartbeatSeconds, lowRam))
                }
                is CbxReportOutcome.Disabled -> {
                    discovery = discovery.copy(enabled = false)
                    pauseAndClear("NONAKTIF")
                    waitFor(outcome.retryAfterMillis, wakeable = false)
                }
                is CbxReportOutcome.Retry -> if (outcome.busy) {
                    failures += 1
                    waitFor(cbxReportBusyRetryMillis(failures, outcome.retryAfterMillis), wakeable = false)
                } else {
                    waitFor(outcome.retryAfterMillis, wakeable = false)
                }
                is CbxReportOutcome.DropBatch, is CbxReportOutcome.TooLarge -> waitFor(1_000L)
                is CbxReportOutcome.StopSession -> {
                    synchronized(lock) { queue.clear() }
                    return
                }
                null -> {
                    // Unreachable: keep the queue on disk now and then, back off up to 2 min.
                    failures += 1
                    persistIfDue(severe = false)
                    waitForNetwork(cbxReportRetryMillis(failures, networkError = true))
                }
            }
        }
    }

    /** Admin switched reports off: drop what is queued and stop queuing until it is on again. */
    private fun pauseAndClear(label: String) {
        paused = true
        saveStatus(label, 0)
        synchronized(lock) {
            queue.clear()
            appContext?.let { persistLocked(it) }
        }
    }

    /** No report API on this server: nothing more is queued or sent; remembered for 6 hours. */
    private fun goSilent(target: String, label: String) {
        pauseAndClear(label)
        appContext?.let {
            prefs(it).edit()
                .putString(KeyAbsentOrigin, target)
                .putLong(KeyAbsentUntil, System.currentTimeMillis() + CbxReportAbsentRememberMillis)
                .apply()
        }
    }

    /**
     * Writes the queue to disk when it changed and is due: severe events at most every 10 s,
     * otherwise every 2 min (3 min on Ultra) while nothing can be sent. Off the caller's thread.
     */
    private fun persistIfDue(severe: Boolean) {
        val context = appContext ?: return
        if (!dirty) return
        val now = System.currentTimeMillis()
        val gap = if (severe) CbxReportSeverePersistMinMillis else cbxReportOfflinePersistMillis(tier)
        if (now - lastPersistAt < gap) return
        lastPersistAt = now
        scope.launch { synchronized(lock) { persistLocked(context) } }
    }

    /** One POST with the next batch; applies the answer to the queue. Null = network error. */
    private fun sendOnce(target: String, cookie: String?, heartbeat: CbxReportHeartbeat): CbxReportOutcome? {
        val context = appContext ?: return null
        val now = System.currentTimeMillis()
        val device = device(context)
        val batch = synchronized(lock) {
            if (!sendAll) queue.removeAll { it.detail.containsKey("jenisAsli") }
            cbxReportBatch(queue, now, device, heartbeat, maxEventsPerPost, maxBytesPerPost)
        }
        val body = buildCbxReportBody(now, device, heartbeat, batch)
        val ids = batch.mapTo(HashSet()) { it.id }
        val (status, response) = request(target, "POST", body, cookie) ?: run {
            saveStatus("offline", queueSize())
            return null
        }
        val outcome = parseCbxReportResponse(status, response, ids)
        synchronized(lock) {
            when (outcome) {
                is CbxReportOutcome.Accepted -> queue.removeAll { it.id in outcome.remove }
                is CbxReportOutcome.DropBatch -> queue.removeAll { it.id in ids }
                // Split instead of dropping; only a single event that is still too big is lost.
                is CbxReportOutcome.TooLarge -> when (val smaller = cbxReportSmallerBatchAfterTooLarge(ids.size)) {
                    null -> queue.removeAll { it.id in ids }
                    else -> maxEventsPerPost = smaller
                }
                is CbxReportOutcome.Disabled, is CbxReportOutcome.StopSession -> queue.clear()
                is CbxReportOutcome.Retry -> Unit
            }
            persistLocked(context)
        }
        val label = when (outcome) {
            is CbxReportOutcome.Accepted -> "OK ${ids.size}"
            is CbxReportOutcome.Disabled -> "NONAKTIF"
            is CbxReportOutcome.Retry -> outcome.code.ifBlank { "HTTP $status" }
            is CbxReportOutcome.DropBatch -> outcome.code.ifBlank { "HTTP $status" }
            is CbxReportOutcome.TooLarge -> "${outcome.code} (max $maxEventsPerPost)"
            is CbxReportOutcome.StopSession -> outcome.code
        }
        saveStatus(label, queueSize())
        return outcome
    }

    private suspend fun waitFor(millis: Long, wakeable: Boolean = true) {
        if (!wakeable) {
            delay(millis)
            return
        }
        withTimeoutOrNull(millis) { wake.receive() }
    }

    /**
     * Offline backoff that ends as soon as the exam screen sees the network back (contract: send
     * when the connection returns). New events alone do not end it: they would only fail again.
     */
    private suspend fun waitForNetwork(millis: Long) {
        withTimeoutOrNull(millis) { onlineWake.receive() }
    }

    // ---- HTTP ----

    private data class HttpAnswer(val status: Int, val body: String?, val location: String?)

    /** Status, body and redirect target, or null on a network error. Same headers as the exam WebView. */
    private fun request(target: String, method: String, body: String?, cookie: String?): HttpAnswer? =
        runCatching {
            val url = target + CbxReportPath
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = ConnectTimeoutMs
                readTimeout = ReadTimeoutMs
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                if (userAgent.isNotBlank()) setRequestProperty("User-Agent", userAgent)
                appContext?.packageName?.let { setRequestProperty("X-Requested-With", it) }
                hostHeaders?.takeIf { it.appliesTo(url) }?.headers?.forEach { (k, v) -> setRequestProperty(k, v) }
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
            }
            try {
                if (body != null) {
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.setFixedLengthStreamingMode(bytes.size)
                    connection.outputStream.use { it.write(bytes) }
                }
                val status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                HttpAnswer(status, stream?.use { readLimited(it) }, connection.getHeaderField("Location"))
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

    private fun readLimited(input: InputStream): String {
        val buffer = ByteArray(MaxResponseBytes)
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read < 0) break
            total += read
        }
        return String(buffer, 0, total, StandardCharsets.UTF_8)
    }

    // ---- page, device, status ----

    /** URL and login cookie of the exam page, read on the main thread. */
    private suspend fun readPage(): Pair<String?, String?> = withContext(Dispatchers.Main) {
        val url = runCatching { webViewRef?.get()?.url }.getOrNull()
        val cookie = origin?.let { o ->
            runCatching { CookieManager.getInstance().getCookie(o + CbxReportPath) }.getOrNull()
        }
        url to cookie
    }

    private fun heartbeatStatus(url: String?): Map<String, Any> {
        val context = appContext ?: return emptyMap()
        val out = LinkedHashMap<String, Any>()
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            out["sematan"] = am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        }
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            out["jaringan"] = when {
                caps == null -> "tidak_ada"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "seluler"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                else -> "lain"
            }
        }
        runCatching {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (level in 0..100) out["baterai"] = level
            out["mengisi"] = bm.isCharging
        }
        out["layar"] = if (cbxReportPesertaIdFromUrl(url) != null) "ujian" else "beranda"
        out["antrean"] = queueSize()
        bypassState?.heartbeat()?.takeIf { it.isNotEmpty() }?.let { out["bypass"] = it }
        bypassedActive?.keys?.takeIf { it.isNotEmpty() }?.let { out["bypass_aktif"] = it.joinToString(",") }
        return out
    }

    private fun device(context: Context): CbxReportDevice {
        val prefs = prefs(context)
        val id = prefs.getString(KeyDeviceId, null) ?: UUID.randomUUID().toString().replace("-", "").also {
            prefs.edit().putString(KeyDeviceId, it).apply()
        }
        val ramMb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem / (1024 * 1024)
        }.getOrDefault(0L)
        val webView = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage()?.versionName }.getOrNull().orEmpty()
        } else {
            ""
        }
        return CbxReportDevice(
            id = id,
            app = BuildConfig.VERSION_NAME,
            appCode = BuildConfig.VERSION_CODE,
            android = Build.VERSION.RELEASE.orEmpty(),
            sdk = Build.VERSION.SDK_INT,
            model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            webView = webView,
            ramMb = ramMb.toInt(),
            profile = profileName
        )
    }

    // ---- storage ----

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)

    private fun queueSize(): Int = synchronized(lock) { queue.size }

    private fun persistLocked(context: Context) {
        dirty = false
        lastPersistAt = System.currentTimeMillis()
        prefs(context).edit()
            .putString(KeyOrigin, origin)
            .putString(KeyQueue, serializeCbxReportQueue(queue))
            .apply()
    }

    private fun saveStatus(answer: String, queued: Int) {
        val context = appContext ?: return
        val status = JSONObject()
            .put("jawaban", answer)
            .put("antrean", queued)
            .put("t", System.currentTimeMillis())
            .toString()
        prefs(context).edit().putString(KeyLastStatus, status).apply()
    }

    private fun originOf(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT)?.takeIf { it == "http" || it == "https" } ?: return null
        val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "$scheme://$host$port"
    }
}
