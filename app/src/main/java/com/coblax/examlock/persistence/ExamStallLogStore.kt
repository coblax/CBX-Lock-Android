package com.coblax.examlock.persistence

import android.content.Context
import androidx.core.content.edit
import com.coblax.examlock.ui.exam.ExamStallNetworkEvidence
import com.coblax.examlock.ui.exam.ExamStallPageEvidence
import com.coblax.examlock.ui.exam.ExamStallReport
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stalls, app restarts after them, and the first page that loaded after a restart, kept
 * across restarts so an admin can read them on the phone afterwards (Secret Admin →
 * Diagnostics) without Telegram. The in-memory diagnostic log died with the session.
 */
internal enum class ExamStallLogKind(val code: String) {
    Stall("stall"),
    Restart("restart"),
    Recovered("recovered");

    companion object {
        fun fromCode(code: String?): ExamStallLogKind? = entries.firstOrNull { it.code == code }
    }
}

internal data class ExamStallLogEntry(
    val kind: ExamStallLogKind,
    val wallClockMs: Long,
    val report: ExamStallReport? = null,
    /** Restart reason, or how long after the restart the page loaded. */
    val note: String = ""
)

internal const val ExamStallLogMaxEntries = 10

internal object ExamStallLogStore {
    private const val PreferencesName = "cbx_exam_stall_log"
    private const val KeyEntries = "entries"
    private const val KeyRestartPendingAt = "restart_pending_at"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)

    /** Newest first. */
    fun read(context: Context): List<ExamStallLogEntry> =
        runCatching { decodeExamStallLog(prefs(context).getString(KeyEntries, null)) }
            .getOrDefault(emptyList())
            .asReversed()

    @Synchronized
    fun append(context: Context, entry: ExamStallLogEntry) {
        runCatching {
            val prefs = prefs(context)
            val existing = decodeExamStallLog(prefs.getString(KeyEntries, null))
            val updated = (existing + entry).takeLast(ExamStallLogMaxEntries)
            // commit: a restart follows right after this write and must not lose it.
            prefs.edit(commit = true) { putString(KeyEntries, encodeExamStallLog(updated)) }
        }
    }

    fun clear(context: Context) {
        prefs(context).edit(commit = true) { remove(KeyEntries) }
    }

    fun markRestartPending(context: Context, wallClockMs: Long) {
        prefs(context).edit(commit = true) { putLong(KeyRestartPendingAt, wallClockMs) }
    }

    /** When the app restarted itself and no page has loaded since; cleared by reading. */
    fun takeRestartPending(context: Context): Long? {
        val prefs = prefs(context)
        val at = prefs.getLong(KeyRestartPendingAt, 0L).takeIf { it > 0L } ?: return null
        prefs.edit { remove(KeyRestartPendingAt) }
        return at
    }

    /**
     * The next exam start after a stall restart keeps the WebView session (login cookie,
     * localStorage, IndexedDB) instead of wiping it, once, within [keepForMillis]. The
     * same student continues on the same phone: CBX Exam System ties a running exam to
     * the device id it keeps in localStorage ("cbx_exam_device_id") and refuses a new one
     * ("Akun ini sedang dipakai di perangkat lain"), and answers not yet sent wait in
     * IndexedDB. Wiping them turned "restart the app" into "call the proctor".
     */
    private const val KeyProof = "recovery_proof"
    private const val KeyAttempt = "recovery_attempt"
    private var unlockedScope: String? = null

    private fun proof(scope: String, code: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest("$scope/$code".toByteArray()).joinToString("") { "%02x".format(it) }

    fun markKeepWebViewSession(context: Context, nowMillis: Long, scope: String, code: String) {
        unlockedScope = null
        prefs(context).edit(commit = true) {
            putString(KeyScope, scope)
            putString(KeyProof, proof(scope, code))
            remove(KeyAttempt)
            putLong(KeyKeepSessionUntil, nowMillis + KeepSessionMillis)
            putLong(KeyElapsed, android.os.SystemClock.elapsedRealtime())
        }
    }

    fun forgetRecovery(context: Context) {
        unlockedScope = null
        prefs(context).edit(commit = true) {
            remove(KeyScope)
            remove(KeyProof)
            remove(KeyAttempt)
            remove(KeyKeepSessionUntil)
            remove(KeyElapsed)
        }
    }

    fun pendingScope(context: Context, nowMillis: Long = System.currentTimeMillis()): String? {
        val prefs = prefs(context)
        val age = android.os.SystemClock.elapsedRealtime() - prefs.getLong(KeyElapsed, -1L)
        val until = prefs.getLong(KeyKeepSessionUntil, 0L)
        if (age !in 0 until KeepSessionMillis || !shouldKeepWebViewSession(until, nowMillis)) return null
        return prefs.getString(KeyScope, null)?.takeIf { it.isNotEmpty() }
    }

    fun unlock(context: Context, scope: String, code: String): Boolean {
        if (pendingScope(context) != scope) return false
        val prefs = prefs(context)
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < prefs.getLong(KeyAttempt, 0L)) return false
        if (prefs.getString(KeyProof, null) != proof(scope, code)) {
            prefs.edit(commit = true) { putLong(KeyAttempt, now + 5000L) }
            return false
        }
        unlockedScope = scope
        return true
    }

    fun lockRecovery() { unlockedScope = null }

    @Synchronized
    fun takeKeepWebViewSession(context: Context, nowMillis: Long, scope: String): Boolean {
        if (pendingScope(context, nowMillis) != scope || unlockedScope != scope) return false
        forgetRecovery(context)
        return true
    }

    private const val KeyScope = "keep_session_scope"
    private const val KeyElapsed = "keep_session_elapsed"
    private const val KeyKeepSessionUntil = "keep_session_until"
    private const val KeepSessionMillis = 30 * 60_000L
}

internal fun recoveryScope(payload: com.coblax.examlock.ExamQrPayload): String {
    // Direct links are rebuilt with fresh timestamps. Their stable identity is the saved URL.
    val fields = if (payload.locationPolicySource != com.coblax.examlock.LocationPolicySource.CustomQr) listOf(payload.examUrl)
        else listOf(payload.examUrl, payload.examName, payload.startDateTime, payload.endDateTime, payload.timezoneId)
    val input = fields.joinToString("") { "${it.length}:$it" }
    return java.security.MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal fun shouldKeepWebViewSession(keepUntilMillis: Long, nowMillis: Long): Boolean =
    keepUntilMillis > 0L && nowMillis < keepUntilMillis

internal fun encodeExamStallLog(entries: List<ExamStallLogEntry>): String =
    JSONArray().apply {
        entries.forEach { entry ->
            put(
                JSONObject()
                    .put("kind", entry.kind.code)
                    .put("at", entry.wallClockMs)
                    .put("note", entry.note)
                    .apply { entry.report?.let { put("report", encodeExamStallReport(it)) } }
            )
        }
    }.toString()

internal fun decodeExamStallLog(raw: String?): List<ExamStallLogEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val json = array.optJSONObject(index) ?: return@mapNotNull null
        val kind = ExamStallLogKind.fromCode(json.optString("kind")) ?: return@mapNotNull null
        ExamStallLogEntry(
            kind = kind,
            wallClockMs = json.optLong("at"),
            report = json.optJSONObject("report")?.let(::decodeExamStallReport),
            note = json.optString("note")
        )
    }
}

private fun encodeExamStallReport(report: ExamStallReport): JSONObject =
    JSONObject()
        .put("attempt", report.attempt)
        .put("at", report.wallClockMs)
        .put("examHost", report.examHost ?: JSONObject.NULL)
        .put(
            "page",
            JSONObject()
                .put("ready", report.page.readyState)
                .put("resources", report.page.resources)
                .put("finished", report.page.finished)
                .put("pending", JSONArray(report.page.pending))
                .put("pendingCount", report.page.pendingCount)
                .put("probeError", report.page.probeError ?: JSONObject.NULL)
                .put("trigger", report.page.trigger ?: JSONObject.NULL)
                .put("webViewUpdatedSinceBoot", report.page.webViewUpdatedSinceBoot ?: JSONObject.NULL)
        )
        .put(
            "network",
            JSONObject()
                .put("transport", report.network.transport)
                .put("validated", report.network.validated ?: JSONObject.NULL)
                .put("dns", JSONArray(report.network.dnsServers))
                .put("privateDns", report.network.privateDns)
                .put("ipv6", report.network.ipv6 ?: JSONObject.NULL)
                .put(
                    "lookups",
                    JSONArray().apply {
                        report.network.lookups.forEach { (host, outcome) -> put(JSONArray(listOf(host, outcome))) }
                    }
                )
        )

private fun decodeExamStallReport(json: JSONObject): ExamStallReport {
    val page = json.optJSONObject("page") ?: JSONObject()
    val network = json.optJSONObject("network") ?: JSONObject()
    fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key) || !has(key)) null else optString(key)
    fun JSONObject.optNullableBoolean(key: String): Boolean? =
        if (isNull(key) || !has(key)) null else optBoolean(key)
    fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it) }
    val lookups = network.optJSONArray("lookups")
    return ExamStallReport(
        attempt = json.optInt("attempt"),
        wallClockMs = json.optLong("at"),
        examHost = json.optNullableString("examHost"),
        page = ExamStallPageEvidence(
            readyState = page.optString("ready", "-"),
            resources = page.optInt("resources"),
            finished = page.optInt("finished"),
            pending = page.optJSONArray("pending").strings(),
            pendingCount = page.optInt("pendingCount"),
            probeError = page.optNullableString("probeError"),
            trigger = page.optNullableString("trigger"),
            webViewUpdatedSinceBoot = page.optNullableBoolean("webViewUpdatedSinceBoot")
        ),
        network = ExamStallNetworkEvidence(
            transport = network.optString("transport", "-"),
            validated = network.optNullableBoolean("validated"),
            dnsServers = network.optJSONArray("dns").strings(),
            privateDns = network.optString("privateDns", "-"),
            ipv6 = network.optNullableBoolean("ipv6"),
            lookups = if (lookups == null) {
                emptyList()
            } else {
                (0 until lookups.length()).mapNotNull { index ->
                    val pair = lookups.optJSONArray(index) ?: return@mapNotNull null
                    pair.optString(0) to pair.optString(1)
                }
            }
        )
    )
}
