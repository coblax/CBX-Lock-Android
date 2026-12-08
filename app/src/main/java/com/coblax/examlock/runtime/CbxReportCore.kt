package com.coblax.examlock.runtime

import com.coblax.examlock.LowRamTier
import com.coblax.examlock.model.DiagnosticEventLevel
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.Locale

/*
 * Reports to CBX Exam System (POST /api/lock/laporan, contract v1). Pure JVM code: mapping from the
 * app's diagnostic codes to the contract's event kinds, the privacy filter for details, request
 * bodies, the server's answers, and the on-disk queue format. Android glue lives in CbxReportHub.
 *
 * Contract: CBX-Exam-System docs/integrasi-cbx-lock.md (also shown on the server's admin page
 * "Laporan CBX Lock > Panduan API").
 */

internal const val CbxReportContractVersion = 1
internal const val CbxReportPath = "/api/lock/laporan"
internal const val CbxReportMaxEventsPerPost = 50
internal const val CbxReportMaxBytes = 64 * 1024
internal const val CbxReportDefaultHeartbeatSeconds = 30
/** Queue limit of the Low tier (and the default); see [cbxReportQueueLimit]. */
internal const val CbxReportQueueMaxEntries = 500
internal const val CbxReportQueueMaxAgeMillis = 48L * 3600_000L
internal const val CbxReportDisabledRecheckMillis = 5L * 60_000L
/** Events without a pesertaId from an earlier app run are kept this long (e.g. before login, app restarted). */
internal const val CbxReportPreviousRunKeepMillis = 30L * 60_000L
internal const val CbxReportPreviousRunKey = "sesi_lalu"
/** A server without the report API (404 / not CBX) is not asked again for this long. */
internal const val CbxReportAbsentRememberMillis = 6L * 3600_000L
/** A severe event is written to disk right away, but not more often than this. */
internal const val CbxReportSeverePersistMinMillis = 10_000L

/**
 * Queue size per memory tier. The whole queue is rewritten to SharedPreferences after every
 * answer (~300 bytes per event), so weak phones keep a smaller one: Normal ~700 KB, Ultra ~100 KB.
 */
internal fun cbxReportQueueLimit(tier: LowRamTier): Int = when (tier) {
    LowRamTier.Normal -> 2000
    LowRamTier.Low -> CbxReportQueueMaxEntries
    LowRamTier.Ultra -> 300
}

/** While the server cannot be reached, the queue is still saved to disk this often. */
internal fun cbxReportOfflinePersistMillis(tier: LowRamTier): Long =
    if (tier == LowRamTier.Ultra) 180_000L else 120_000L

/**
 * Wait before asking again: network errors 30 s -> 60 s -> 120 s (cap), server errors
 * (5xx, gateway pages) 30 s -> 1 -> 2 -> 5 -> 10 min (cap), so a broken server is not hammered.
 */
internal fun cbxReportRetryMillis(failures: Int, networkError: Boolean): Long {
    val steps = if (networkError) longArrayOf(30_000L, 60_000L, 120_000L)
    else longArrayOf(30_000L, 60_000L, 120_000L, 300_000L, 600_000L)
    return steps[(failures - 1).coerceIn(0, steps.size - 1)]
}

/**
 * 503 SIBUK (and other 5xx answers to a POST): the server's `cobaLagiDetik`, then the contract's
 * 30 -> 60 -> 120 s backoff, so a busy server is not asked by a whole class every 30 s.
 */
internal fun cbxReportBusyRetryMillis(failures: Int, serverRetryMillis: Long?): Long =
    maxOf(serverRetryMillis ?: 0L, cbxReportRetryMillis(failures, networkError = true))

/** Diagnostic codes that mean the network is back: the send loop stops waiting and sends at once. */
internal fun cbxReportIsBackOnline(code: String): Boolean = code == "NETWORK_OFFLINE_RECOVERED"

/** One event as the server stores it. `t` is the phone clock (epoch ms); the server corrects drift. */
internal data class CbxReportEvent(
    val id: String,
    val kind: String,
    val level: String,
    val t: Long,
    val session: String,
    val pesertaId: Int?,
    val durationMs: Long?,
    val detail: Map<String, String>,
    /** Closing event of a pair (e.g. back online): id of the opening event; the server writes the duration there. */
    val endOf: String? = null
)

internal data class CbxReportDevice(
    val id: String,
    val app: String,
    val appCode: Int,
    val android: String,
    val sdk: Int,
    val model: String,
    val webView: String,
    val ramMb: Int,
    val profile: String
)

internal data class CbxReportHeartbeat(
    val session: String,
    val pesertaId: Int?,
    val status: Map<String, Any>
)

private const val LevelInfo = "info"
private const val LevelWarning = "peringatan"
private const val LevelSevere = "berat"

/**
 * App diagnostic code -> contract kind. Exact codes first, then prefixes/suffixes. Codes that are
 * not listed are only sent while the server asks for every event (`semuaKejadian`, test mode).
 */
private val ExactKinds: Map<String, String> = mapOf(
    "SCREEN_PINNING_LOST_DURING_EXAM" to "sematan_lepas",
    "SCREEN_PINNING_BYPASSED" to "sematan_lepas",
    "APP_SWITCH_DETECTED" to "pindah_aplikasi",
    "ACCESSIBILITY_GUARD_APP_SWITCH_DETECTED" to "pindah_aplikasi",
    "ACCESSIBILITY_GUARD_NOTIFICATION_SHADE_DETECTED" to "lainnya",
    "ACCESSIBILITY_GUARD_SYSTEM_PANEL_DETECTED" to "lainnya",
    "ACCESSIBILITY_GUARD_SERVICE_DISABLED" to "aksesibilitas",
    com.coblax.examlock.AppSwitchVisibilityInterruptedCode to "lainnya",
    "OVERLAY_TOUCH_DETECTED" to "overlay",
    "MULTI_WINDOW_DETECTED" to "layar_terbagi",
    "SCREEN_RECORDER_DETECTED" to "rekam_layar",
    "DISPLAY_MIRROR_DETECTED" to "mirroring",
    "FAKE_LOCATION_RUNTIME_SPOOF_DETECTED" to "lokasi_palsu",
    "GEOFENCE_RUNTIME_OUTSIDE" to "luar_area",
    "ROOT_INDICATOR_DETECTED" to "root",
    "VIRTUAL_ENVIRONMENT_DETECTED" to "emulator",
    "SIGNATURE_MISMATCH_DETECTED" to "integritas",
    "CLIPBOARD_CHANGED" to "clipboard",
    "BLUETOOTH_ENABLED_DURING_EXAM" to "bluetooth",
    "ACCESSIBILITY_ENABLED_DURING_EXAM" to "aksesibilitas",
    "KEYBOARD_POLICY_VIOLATION" to "keyboard",
    "ADB_ENABLED_DURING_EXAM" to "adb",
    "WIRELESS_ADB_ENABLED_DURING_EXAM" to "adb",
    "NETWORK_VPN_DETECTED" to "vpn",
    "DEVICE_TIME_DRIFT_DETECTED" to "jam_hp",
    "DEVICE_TIME_AUTO_DISABLED" to "jam_hp",
    "DEVICE_TIME_AUTO_TIME_ZONE_DISABLED" to "jam_hp",
    "NETWORK_OFFLINE_STARTED" to "jaringan_putus",
    "EXAM_PAGE_STALLED" to "halaman_macet",
    "EXAM_PAGE_STUCK_SAFETY_NET" to "halaman_macet",
    "APP_RESTARTING" to "mulai_ulang_aplikasi",
    "CBX_SESSION_STARTED" to "sesi_mulai",
    "CBX_SESSION_ENDED" to "sesi_selesai",
    "EXIT_TO_MENU_REQUESTED" to "sesi_selesai",
    CbxReportBypassCode to "bypass",
    CbxReportBypassedConditionCode to "kondisi_bypass"
)

private const val VirtualEnvironmentCode = "VIRTUAL_ENVIRONMENT_DETECTED"
private const val CloneContainerIndicator = "virtual_container"

/**
 * Kind for one event. CBX Lock running inside a clone / virtual-space app is reported with the
 * same code as an emulator; its `virtual_container` evidence makes it `aplikasi_kloning`.
 */
internal fun cbxReportKindFor(code: String, details: String): String? =
    if (code == VirtualEnvironmentCode && CloneContainerIndicator in details) "aplikasi_kloning"
    else cbxReportKindFor(code)

internal fun cbxReportKindFor(code: String): String? {
    ExactKinds[code]?.let { return it }
    return when {
        code.startsWith("TAMPER_") -> "integritas"
        code.endsWith("_BYPASS_TAMPER_DETECTED") -> "integritas"
        else -> null
    }
}

internal fun cbxReportLevelFor(kind: String?, level: DiagnosticEventLevel): String = when {
    level == DiagnosticEventLevel.SECURITY -> LevelSevere
    kind == "sesi_mulai" || kind == "sesi_selesai" -> LevelInfo
    level == DiagnosticEventLevel.WARNING || level == DiagnosticEventLevel.ERROR -> LevelWarning
    kind != null && kind in SevereKinds -> LevelSevere
    else -> LevelInfo
}

private val SevereKinds = setOf(
    "sematan_lepas", "pindah_aplikasi", "overlay", "layar_terbagi", "rekam_layar", "mirroring",
    "lokasi_palsu", "luar_area", "root", "emulator", "aplikasi_kloning", "integritas"
)

/**
 * Detail keys never sent: places, network names, hosts/URLs, typed or copied text. The server only
 * gets flags, counts, package names and verdicts. Keys are split on '_' and any matching part drops it.
 */
private val BlockedDetailKeyParts = setOf(
    "lat", "lng", "lon", "latitude", "longitude", "center", "current", "coord", "coords",
    "coordinates", "location", "ssid", "bssid", "wifi", "host", "url", "uri", "ip", "address",
    "text", "content", "token", "password", "secret", "cookie"
)
private const val MaxDetailKeys = 20
private const val MaxDetailValue = 300
private val DetailKeyChars = Regex("[^A-Za-z0-9_]")

private val FreeToken = Regex("^[A-Za-z0-9_-]{1,40}$")

/**
 * "a=1 | b=two; c=3 | strict_all" -> filtered flat map, plus the original code so nothing is lost in
 * test mode. Bare tokens (flags without '=') are kept in `catatan` when they are plain words.
 */
internal fun cbxReportDetail(code: String, details: String, unknownKind: Boolean): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    val notes = ArrayList<String>()
    if (code == "EXAM_PAGE_STALLED") {
        out["kode"] = code
        // Never forward free-form DNS, pending resource names or resolver output.
        for (field in details.split(" | ")) {
            val key = field.substringBefore('=')
            val value = field.substringAfter('=', "")
            if (key in setOf("attempt", "webview_updated_after_boot", "validated", "ipv6") &&
                (value.toIntOrNull() != null || value == "yes" || value == "no")
            ) out[key] = value
        }
        return out
    }
    out["kode"] = code
    if (unknownKind) out["jenisAsli"] = code.lowercase(Locale.ROOT)
    for (raw in details.split(" | ", "\n", ";")) {
        val part = raw.trim()
        // Three keys stay free for `catatan`, the repeat count `ulang` and its span (server keeps 20 keys).
        if (out.size >= MaxDetailKeys - 3) break
        val eq = part.indexOf('=')
        if (eq <= 0) {
            if (FreeToken.matches(part) && part != "-" && notes.size < 8) notes += part
            continue
        }
        val key = DetailKeyChars.replace(part.substring(0, eq).trim(), "_").take(40)
        if (key.isEmpty() || key in out) continue
        if (key.lowercase(Locale.ROOT).split('_').any { it in BlockedDetailKeyParts }) continue
        val value = part.substring(eq + 1).trim()
        if (value.isEmpty() || value == "-") continue
        out[key] = value.take(MaxDetailValue)
    }
    if (notes.isNotEmpty() && "catatan" !in out) out["catatan"] = notes.joinToString(" ").take(MaxDetailValue)
    return out
}

// ---- pairs & repeats ----

/** Closing code -> opening code. The pair is sent as one event with a duration. */
private val PairEnds: Map<String, String> = mapOf(
    "NETWORK_OFFLINE_RECOVERED" to "NETWORK_OFFLINE_STARTED",
    "MULTI_WINDOW_CLEARED" to "MULTI_WINDOW_DETECTED",
    "SCREEN_RECORDER_CLEARED" to "SCREEN_RECORDER_DETECTED",
    "DISPLAY_MIRROR_CLEARED" to "DISPLAY_MIRROR_DETECTED",
    "NETWORK_VPN_CLEARED" to "NETWORK_VPN_DETECTED",
    "GEOFENCE_RUNTIME_RECOVERED" to "GEOFENCE_RUNTIME_OUTSIDE",
    "FAKE_LOCATION_RUNTIME_RECOVERED" to "FAKE_LOCATION_RUNTIME_SPOOF_DETECTED",
    "SCREEN_PINNING_ACTIVE" to "SCREEN_PINNING_LOST_DURING_EXAM"
)
private val PairStarts: Set<String> = PairEnds.values.toSet()

/** Opening code of a closing code, or null. */
internal fun cbxReportPairStartOf(code: String): String? = PairEnds[code]

internal fun cbxReportIsPairStart(code: String): Boolean = code in PairStarts

/** An opening event still waiting for its closing code. */
internal data class CbxReportOpenEvent(val id: String, val t: Long, val kind: String, val level: String, val pesertaId: Int?)

/**
 * Closes an open pair. When the opening event is still queued it just gets the duration (nothing new
 * is sent); otherwise a closing event points to it with [CbxReportEvent.endOf]. Returns the new queue
 * and the event to append (or null).
 */
internal fun closeCbxReportPair(
    queue: List<CbxReportEvent>,
    open: CbxReportOpenEvent,
    end: CbxReportEvent
): Pair<List<CbxReportEvent>, CbxReportEvent?> {
    val duration = (end.t - open.t).coerceAtLeast(0L)
    val i = queue.indexOfFirst { it.id == open.id }
    if (i >= 0) {
        val updated = queue.toMutableList()
        updated[i] = queue[i].copy(durationMs = duration)
        return updated to null
    }
    val detail = LinkedHashMap(end.detail).apply { remove("jenisAsli") }
    return queue to end.copy(kind = open.kind, level = open.level, pesertaId = end.pesertaId ?: open.pesertaId, durationMs = duration, detail = detail, endOf = open.id)
}

internal const val CbxReportRepeatWindowMillis = 10_000L
internal const val CbxReportRepeatKey = "ulang"
/** Milliseconds from the first to the last merged repeat. */
internal const val CbxReportRepeatSpanKey = "ulang_rentang_ms"
// State events carry the whole current state: merging two of them would lose the later one.
private val NeverMerged = setOf("CBX_SESSION_STARTED", "CBX_SESSION_ENDED", CbxReportBypassCode, CbxReportBypassedConditionCode)

/**
 * Same code again within [CbxReportRepeatWindowMillis] of a still-queued event: that event's
 * `ulang` count goes up (and `ulang_rentang_ms` = time from the first to the latest repeat)
 * instead of queueing a new one. Null = not merged (queue the event).
 */
internal fun mergeCbxReportRepeat(queue: List<CbxReportEvent>, event: CbxReportEvent): List<CbxReportEvent>? {
    val code = event.detail["kode"] ?: return null
    if (code in NeverMerged || cbxReportIsPairStart(code) || event.endOf != null) return null
    val i = queue.indexOfLast {
        it.session == event.session && it.kind == event.kind && it.endOf == null && it.detail["kode"] == code &&
            event.t - it.t in 0..CbxReportRepeatWindowMillis
    }
    if (i < 0) return null
    val first = queue[i]
    val count = (first.detail[CbxReportRepeatKey]?.toIntOrNull() ?: 1) + 1
    val updated = queue.toMutableList()
    updated[i] = first.copy(
        detail = LinkedHashMap(first.detail).apply {
            put(CbxReportRepeatKey, count.toString())
            put(CbxReportRepeatSpanKey, (event.t - first.t).toString())
        }
    )
    return updated
}

/** Builds the event to queue, or null when the code is not reported (and the server did not ask for all). */
internal fun buildCbxReportEvent(
    code: String,
    details: String,
    level: DiagnosticEventLevel,
    session: String,
    sequence: Long,
    nowMillis: Long,
    pesertaId: Int?,
    sendAll: Boolean
): CbxReportEvent? {
    val kind = cbxReportKindFor(code, details)
    if (kind == null && !sendAll) return null
    return CbxReportEvent(
        id = "$session-$sequence",
        kind = kind ?: code.lowercase(Locale.ROOT).take(60),
        level = cbxReportLevelFor(kind, level),
        t = nowMillis,
        session = session,
        pesertaId = pesertaId,
        durationMs = null,
        detail = cbxReportDetail(code, details, unknownKind = kind == null)
    )
}

private val PesertaPath = Regex("/ujian/(\\d{1,10})(?:[/?#]|$)")

/** pesertaId from an exam page URL (`/ujian/<id>`), null elsewhere (home page, login). */
internal fun cbxReportPesertaIdFromUrl(url: String?): Int? =
    url?.let { PesertaPath.find(it)?.groupValues?.get(1)?.toLongOrNull() }
        ?.takeIf { it in 1..Int.MAX_VALUE.toLong() }
        ?.toInt()

internal fun CbxReportEvent.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("jenis", kind)
    put("tingkat", level)
    put("t", t)
    put("sesi", session)
    pesertaId?.let { put("pesertaId", it) }
    durationMs?.let { put("durasiMs", it) }
    endOf?.let { put("akhirDari", it) }
    if (detail.isNotEmpty()) put("detail", JSONObject(detail as Map<*, *>))
}

internal fun CbxReportDevice.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("app", app.take(30))
    put("kodeApp", appCode)
    put("android", android.take(20))
    put("sdk", sdk)
    put("model", model.take(100))
    if (webView.isNotBlank()) put("webview", webView.take(40))
    put("ramMb", ramMb)
    put("profil", profile.take(20))
}

/** One POST body. Heartbeat is optional; an empty event list is a heartbeat only. */
internal fun buildCbxReportBody(
    sentAtMillis: Long,
    device: CbxReportDevice,
    heartbeat: CbxReportHeartbeat?,
    events: List<CbxReportEvent>
): String = JSONObject().apply {
    put("v", CbxReportContractVersion)
    put("kirimT", sentAtMillis)
    put("perangkat", device.toJson())
    heartbeat?.let { hb ->
        put("detak", JSONObject().apply {
            put("sesi", hb.session)
            hb.pesertaId?.let { put("pesertaId", it) }
            if (hb.status.isNotEmpty()) put("status", JSONObject(hb.status as Map<*, *>))
        })
    }
    put("kejadian", JSONArray().apply { events.forEach { put(it.toJson()) } })
}.toString()

/**
 * Largest prefix of the queue that fits one POST: at most [maxEvents] events and [maxBytes]
 * (50 and 64 KB by contract, lower when the server's GET or a 413 says so).
 */
internal fun cbxReportBatch(
    queue: List<CbxReportEvent>,
    sentAtMillis: Long,
    device: CbxReportDevice,
    heartbeat: CbxReportHeartbeat?,
    maxEvents: Int = CbxReportMaxEventsPerPost,
    maxBytes: Int = CbxReportMaxBytes
): List<CbxReportEvent> {
    var batch = queue.take(maxEvents.coerceIn(1, CbxReportMaxEventsPerPost))
    val byteLimit = maxBytes.coerceAtMost(CbxReportMaxBytes)
    while (batch.size > 1 &&
        buildCbxReportBody(sentAtMillis, device, heartbeat, batch).toByteArray(StandardCharsets.UTF_8).size > byteLimit
    ) {
        batch = batch.dropLast(maxOf(1, batch.size / 4))
    }
    return batch
}

/** What the app does with the server's answer. */
internal sealed interface CbxReportOutcome {
    /** 200: drop `remove` from the queue; follow the server's heartbeat and "send everything" flags. */
    data class Accepted(val remove: Set<String>, val heartbeatSeconds: Int, val sendAll: Boolean) : CbxReportOutcome
    /** Admin switched reports off (or the server is too old): drop the queue, ask again later. */
    data class Disabled(val retryAfterMillis: Long) : CbxReportOutcome
    /**
     * Keep the queue and try again later (no login yet, rate limit, server busy, network).
     * [busy] (503 SIBUK, 5xx): the wait grows 30 -> 60 -> 120 s with each busy answer in a row.
     */
    data class Retry(val retryAfterMillis: Long, val code: String, val busy: Boolean = false) : CbxReportOutcome
    /** The body was rejected as malformed: drop this batch only (an app bug; keep sending the rest). */
    data class DropBatch(val code: String) : CbxReportOutcome
    /** 413 BESAR: send smaller batches; a single event that is still too big is dropped. */
    data class TooLarge(val code: String) : CbxReportOutcome
    /** Not for this session (staff account, admin view-as): stop sending until the next session. */
    data class StopSession(val code: String) : CbxReportOutcome
}

internal fun parseCbxReportResponse(httpStatus: Int, body: String?, batchIds: Set<String>): CbxReportOutcome {
    val json = runCatching { JSONObject(body.orEmpty()) }.getOrNull()
    val code = json?.optString("code").orEmpty()
    val retryMs = (json?.optInt("cobaLagiDetik", 0) ?: 0).takeIf { it > 0 }?.let { it * 1000L }
    if (httpStatus == 200 && json?.optBoolean("ok") == true) {
        val remove = HashSet<String>()
        json.optJSONArray("diterima")?.let { arr -> for (i in 0 until arr.length()) remove += arr.optString(i) }
        json.optJSONArray("ditolak")?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.optString("id")?.let { remove += it }
        }
        // An old server that answers 200 without lists: treat the batch as delivered.
        if (json.optJSONArray("diterima") == null) remove += batchIds
        val heartbeat = json.optInt("detakDetik", CbxReportDefaultHeartbeatSeconds).coerceIn(15, 600)
        return CbxReportOutcome.Accepted(remove, heartbeat, json.optBoolean("semuaKejadian", false))
    }
    return when {
        httpStatus == 404 -> CbxReportOutcome.Disabled(CbxReportDisabledRecheckMillis * 6)
        code == "NONAKTIF" -> CbxReportOutcome.Disabled(retryMs ?: CbxReportDisabledRecheckMillis)
        code == "BUKAN_SISWA" || code == "MODE_LIHAT" -> CbxReportOutcome.StopSession(code)
        code == "BESAR" || httpStatus == 413 -> CbxReportOutcome.TooLarge(code.ifEmpty { "HTTP_413" })
        code == "FORMAT" || httpStatus == 400 || httpStatus == 415 -> CbxReportOutcome.DropBatch(code.ifEmpty { "HTTP_$httpStatus" })
        code == "SESI" || httpStatus == 401 -> CbxReportOutcome.Retry(retryMs ?: 30_000L, "SESI")
        code == "BUKAN_LOCK" -> CbxReportOutcome.Retry(retryMs ?: 120_000L, code)
        code == "LAMBAT" || httpStatus == 429 -> CbxReportOutcome.Retry(retryMs ?: 10_000L, code.ifEmpty { "LAMBAT" })
        code == "SIBUK" || httpStatus >= 500 ->
            CbxReportOutcome.Retry(retryMs ?: 30_000L, code.ifEmpty { "HTTP_$httpStatus" }, busy = true)
        else -> CbxReportOutcome.Retry(retryMs ?: 30_000L, code.ifEmpty { "HTTP_$httpStatus" })
    }
}

/**
 * Batch size after a 413: half of the batch that was refused (at least 1), or null when that
 * batch was already a single event, which cannot be split and is dropped instead.
 */
internal fun cbxReportSmallerBatchAfterTooLarge(refusedBatchSize: Int): Int? =
    if (refusedBatchSize <= 1) null else (refusedBatchSize / 2).coerceAtLeast(1)

/** GET discovery: (enabled, heartbeatSeconds, sendAll), or null when the server has no report API. */
internal data class CbxReportDiscovery(
    val enabled: Boolean,
    val heartbeatSeconds: Int,
    val sendAll: Boolean,
    /** Server's `maksKejadian` / `maksByte`, never above the contract's 50 events / 64 KB. */
    val maxEvents: Int = CbxReportMaxEventsPerPost,
    val maxBytes: Int = CbxReportMaxBytes
)

internal fun parseCbxReportDiscovery(httpStatus: Int, body: String?): CbxReportDiscovery? {
    if (httpStatus != 200) return null
    val json = runCatching { JSONObject(body.orEmpty()) }.getOrNull() ?: return null
    if (!json.optBoolean("ok") || json.optInt("v", 0) != CbxReportContractVersion) return null
    return CbxReportDiscovery(
        enabled = json.optBoolean("aktif", true),
        heartbeatSeconds = json.optInt("detakDetik", CbxReportDefaultHeartbeatSeconds).coerceIn(15, 600),
        sendAll = json.optBoolean("semuaKejadian", false),
        maxEvents = json.optInt("maksKejadian", CbxReportMaxEventsPerPost)
            .takeIf { it > 0 }?.coerceAtMost(CbxReportMaxEventsPerPost) ?: CbxReportMaxEventsPerPost,
        // Below 4 KB is not a real limit (one event with its envelope is about 1 KB): ignore it.
        maxBytes = json.optInt("maksByte", CbxReportMaxBytes)
            .takeIf { it >= 4 * 1024 }?.coerceAtMost(CbxReportMaxBytes) ?: CbxReportMaxBytes
    )
}

/** Heartbeat interval actually used: the server's value, never faster than 60 s on low-RAM phones. */
internal fun cbxReportHeartbeatMillis(serverSeconds: Int, lowRam: Boolean): Long =
    (if (lowRam) maxOf(serverSeconds, 60) else serverSeconds).coerceIn(15, 600) * 1000L

// ---- queue on disk ----

internal fun serializeCbxReportQueue(events: List<CbxReportEvent>): String =
    JSONArray().apply { events.forEach { put(it.toJson()) } }.toString()

internal fun deserializeCbxReportQueue(raw: String?, nowMillis: Long): List<CbxReportEvent> {
    val arr = runCatching { JSONArray(raw.orEmpty()) }.getOrNull() ?: return emptyList()
    val out = ArrayList<CbxReportEvent>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val id = o.optString("id")
        val kind = o.optString("jenis")
        val t = o.optLong("t", 0L)
        if (id.isEmpty() || kind.isEmpty() || t <= 0L) continue
        if (nowMillis - t > CbxReportQueueMaxAgeMillis) continue
        val detail = LinkedHashMap<String, String>()
        o.optJSONObject("detail")?.let { d -> d.keys().forEach { k -> detail[k] = d.optString(k) } }
        out += CbxReportEvent(
            id = id,
            kind = kind,
            level = o.optString("tingkat", LevelInfo),
            t = t,
            session = o.optString("sesi"),
            pesertaId = if (o.has("pesertaId")) o.optInt("pesertaId") else null,
            durationMs = if (o.has("durasiMs")) o.optLong("durasiMs") else null,
            detail = detail,
            endOf = o.optString("akhirDari").ifEmpty { null }
        )
    }
    return out
}

/**
 * Queue restored when a new session starts. Events with a pesertaId are kept (the server checks their
 * owner). Events without one (before login / outside an exam) could belong to another student who used
 * this phone, so only recent ones are kept and they are marked `sesi_lalu=1`; they keep their old session id.
 */
internal fun restoreCbxReportQueue(stored: List<CbxReportEvent>, nowMillis: Long): List<CbxReportEvent> =
    stored.mapNotNull { e ->
        when {
            e.pesertaId != null -> e
            nowMillis - e.t > CbxReportPreviousRunKeepMillis -> null
            CbxReportPreviousRunKey in e.detail -> e
            else -> e.copy(detail = LinkedHashMap(e.detail).apply { put(CbxReportPreviousRunKey, "1") })
        }
    }

/** Adds an event, keeping the newest entries: severe events are kept over info when full. */
internal fun appendCbxReportQueue(
    queue: List<CbxReportEvent>,
    event: CbxReportEvent,
    maxEntries: Int = CbxReportQueueMaxEntries
): List<CbxReportEvent> {
    if (queue.any { it.id == event.id }) return queue
    return trimCbxReportQueue(queue + event, maxEntries)
}

/** Cuts the queue to [maxEntries]: oldest info events go first, then the oldest of the rest. */
internal fun trimCbxReportQueue(queue: List<CbxReportEvent>, maxEntries: Int): List<CbxReportEvent> {
    val extra = queue.size - maxEntries.coerceAtLeast(1)
    if (extra <= 0) return queue
    val drop = HashSet<Int>()
    for (i in queue.indices) {
        if (drop.size == extra) break
        if (queue[i].level == LevelInfo) drop += i
    }
    for (i in queue.indices) {
        if (drop.size == extra) break
        drop += i
    }
    return queue.filterIndexed { i, _ -> i !in drop }
}

/** Answer of the discovery GET. */
internal sealed interface CbxReportProbe {
    data class Found(val discovery: CbxReportDiscovery) : CbxReportProbe
    /** No report API here (older CBX, another exam system): stop for this server. */
    data object Absent : CbxReportProbe
    /** Same host under another scheme/port (http -> https): use that origin. */
    data class Moved(val origin: String) : CbxReportProbe
    /** Server error or gateway page: try again later with a growing pause. */
    data object Temporary : CbxReportProbe
}

internal fun classifyCbxReportProbe(httpStatus: Int, body: String?, location: String?, target: String): CbxReportProbe {
    if (httpStatus == 200) {
        return parseCbxReportDiscovery(httpStatus, body)?.let { CbxReportProbe.Found(it) } ?: CbxReportProbe.Absent
    }
    if (httpStatus == 404 || httpStatus == 405 || httpStatus == 410) return CbxReportProbe.Absent
    if (httpStatus in 300..399) {
        val moved = runCatching { java.net.URI(location.orEmpty()) }.getOrNull()
        val from = runCatching { java.net.URI(target) }.getOrNull()
        // Only allow a standard HTTP to HTTPS upgrade on the same host.
        if (!from?.scheme.equals("http", true) || !moved?.scheme.equals("https", true) ||
            from?.port !in setOf(-1, 80) || moved?.port !in setOf(-1, 443) || moved?.rawUserInfo != null
        ) return CbxReportProbe.Absent
        if (moved?.host == null || from?.host == null || !moved.host.equals(from.host, ignoreCase = true) ||
            moved.path?.trimEnd('/') != CbxReportPath
        ) return CbxReportProbe.Absent
        val port = if (moved.port > 0) ":${moved.port}" else ""
        val origin = "${moved.scheme.lowercase(Locale.ROOT)}://${moved.host.lowercase(Locale.ROOT)}$port"
        return if (origin == target) CbxReportProbe.Absent else CbxReportProbe.Moved(origin)
    }
    return CbxReportProbe.Temporary
}

/** Admin screen line from the stored status JSON: "OK 3 · queue 0 · 08:15:02". */
internal fun formatCbxReportStatus(raw: String, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
    val json = runCatching { JSONObject(raw) }.getOrNull() ?: return raw.take(80)
    val time = json.optLong("t", 0L).takeIf { it > 0 }?.let {
        java.text.SimpleDateFormat("dd-MM HH:mm:ss", Locale.ROOT).apply { timeZone = zone }.format(java.util.Date(it))
    }
    return listOfNotNull(
        json.optString("jawaban").takeIf { it.isNotBlank() },
        "antrean ${json.optInt("antrean", 0)}",
        time
    ).joinToString(" · ")
}

// ---- security bypasses ----

internal const val CbxReportBypassCode = "CBX_BYPASS_STATE"

/**
 * Bypasses the exam runs with: switched on in Secret Admin on this phone ([device]), carried by
 * the exam QR ([qr]), and switches whose seal did not match ([tampered], already switched off).
 */
internal data class CbxReportBypassState(val device: Set<String>, val qr: Set<String>, val tampered: Set<String>) {
    val isEmpty: Boolean get() = device.isEmpty() && qr.isEmpty() && tampered.isEmpty()

    /** "perangkat=root,adb | qr=vpn | segel_rusak=root"; "none" keeps an empty group readable. */
    fun details(): String {
        fun list(keys: Set<String>) = if (keys.isEmpty()) "none" else keys.sorted().joinToString(",")
        return "perangkat=${list(device)} | qr=${list(qr - device)} | segel_rusak=${list(tampered)}"
    }

    /** Heartbeat value: every bypass in effect, "" when none. */
    fun heartbeat(): String = (device + qr).sorted().joinToString(",")
}

/** Severe when a seal was broken (someone changed the switches outside Secret Admin). */
internal fun cbxReportBypassLevel(state: CbxReportBypassState): DiagnosticEventLevel =
    if (state.tampered.isNotEmpty()) DiagnosticEventLevel.SECURITY else DiagnosticEventLevel.WARNING

// ---- real state of bypassed checks ----

internal const val CbxReportBypassedConditionCode = "CBX_BYPASSED_CONDITION"

/** What the app still reads while a check is bypassed (the check itself does not block). */
internal data class CbxReportRealConditions(
    val developerOptions: Boolean = false,
    val usbAdb: Boolean = false,
    val wirelessAdb: Boolean = false,
    /** Root indicator label, null when no root was found. */
    val root: String? = null,
    val bluetooth: Boolean = false,
    /** Active accessibility service packages, null when none blocks. */
    val accessibility: List<String>? = null,
    val virtualEnvironment: Boolean = false,
    val apkMismatch: Boolean = false
)

/**
 * Bypassed checks whose condition is really present on the phone, key = bypass key
 * ("adb" -> "developer_options,usb"). Checks that are not bypassed are reported by their own events.
 */
internal fun cbxReportBypassedActive(bypassed: Set<String>, c: CbxReportRealConditions): Map<String, String> {
    fun clean(v: String) = v.replace(Regex("[|;\\r\\n=]"), ",").trim().take(120)
    val out = sortedMapOf<String, String>()
    if ("adb" in bypassed) {
        val parts = buildList {
            if (c.developerOptions) add("developer_options")
            if (c.usbAdb) add("usb")
            if (c.wirelessAdb) add("wireless")
        }
        if (parts.isNotEmpty()) out["adb"] = parts.joinToString(",")
    }
    if ("root" in bypassed && c.root != null) out["root"] = clean(c.root).ifEmpty { "detected" }
    if ("bluetooth" in bypassed && c.bluetooth) out["bluetooth"] = "on"
    if ("accessibility" in bypassed && c.accessibility != null) {
        out["accessibility"] = clean(c.accessibility.distinct().take(3).joinToString(",")).ifEmpty { "on" }
    }
    if ("virtual_environment" in bypassed && c.virtualEnvironment) out["virtual_environment"] = "detected"
    if ("apk_integrity" in bypassed && c.apkMismatch) out["apk_integrity"] = "mismatch"
    return out
}

/** "aktif=adb,root | adb=usb | root=Magisk"; "aktif=none" when every bypassed check is off again. */
internal fun cbxReportBypassedDetails(active: Map<String, String>): String =
    if (active.isEmpty()) "aktif=none"
    else (listOf("aktif=${active.keys.joinToString(",")}") + active.map { (k, v) -> "$k=$v" }).joinToString(" | ")

