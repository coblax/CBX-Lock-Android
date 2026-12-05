package com.coblax.examlock.runtime

import com.coblax.examlock.model.DiagnosticEventLevel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.TimeZone

class CbxReportCoreTest {
    private val device = CbxReportDevice(
        id = "dev1",
        app = "3.3.20",
        appCode = 392,
        android = "14",
        sdk = 34,
        model = "Samsung SM-A155F",
        webView = "131.0.6778.200",
        ramMb = 3800,
        profile = "normal"
    )

    private fun event(id: String, level: String = "info", t: Long = 1_000L, pesertaId: Int? = 7) =
        CbxReportEvent(id, "pindah_aplikasi", level, t, "s1", pesertaId, null, mapOf("kode" to "X"))

    @Test
    fun mapsKnownCodesAndPrefixes() {
        assertEquals("pindah_aplikasi", cbxReportKindFor("APP_SWITCH_DETECTED"))
        assertEquals("sematan_lepas", cbxReportKindFor("SCREEN_PINNING_LOST_DURING_EXAM"))
        assertEquals("integritas", cbxReportKindFor("TAMPER_HOOK_DETECTED"))
        assertEquals("integritas", cbxReportKindFor("ROOT_BYPASS_TAMPER_DETECTED"))
        assertEquals("sesi_mulai", cbxReportKindFor("CBX_SESSION_STARTED"))
        assertEquals("sesi_selesai", cbxReportKindFor("CBX_SESSION_ENDED"))
        assertEquals("mirroring", cbxReportKindFor("DISPLAY_MIRROR_DETECTED"))
        assertNull(cbxReportKindFor("CAST_SETTINGS_OPENED"))
        assertNull(cbxReportKindFor("EXAM_PAGE_LOADED"))
    }

    @Test
    fun levelFollowsKindAndDiagnosticLevel() {
        assertEquals("berat", cbxReportLevelFor("pindah_aplikasi", DiagnosticEventLevel.INFO))
        assertEquals("info", cbxReportLevelFor("sesi_mulai", DiagnosticEventLevel.WARNING))
        assertEquals("berat", cbxReportLevelFor(null, DiagnosticEventLevel.SECURITY))
        assertEquals("peringatan", cbxReportLevelFor(null, DiagnosticEventLevel.ERROR))
        assertEquals("info", cbxReportLevelFor(null, DiagnosticEventLevel.INFO))
    }

    @Test
    fun unmappedCodeIsSentOnlyWhenServerAsksForEverything() {
        assertNull(buildCbxReportEvent("EXAM_PAGE_LOADED", "-", DiagnosticEventLevel.INFO, "s1", 1, 5L, null, sendAll = false))
        val all = buildCbxReportEvent("EXAM_PAGE_LOADED", "-", DiagnosticEventLevel.INFO, "s1", 1, 5L, null, sendAll = true)
        assertNotNull(all)
        assertEquals("exam_page_loaded", all!!.kind)
        assertEquals("exam_page_loaded", all.detail["jenisAsli"])
        assertEquals("s1-1", all.id)
        val known = buildCbxReportEvent("APP_SWITCH_DETECTED", "pkg_count=2", DiagnosticEventLevel.SECURITY, "s1", 2, 5L, 9, sendAll = false)
        assertEquals(9, known!!.pesertaId)
        assertFalse(known.detail.containsKey("jenisAsli"))
    }

    @Test
    fun detailDropsPrivateKeysAndKeepsCode() {
        val detail = cbxReportDetail(
            "CLIPBOARD_CHANGED",
            "length=12 | clip_text=secret | current_lat=-2.7 | wifi_ssid=Sekolah | exam_host=x.sch.id | source=listener | empty=-",
            unknownKind = false
        )
        assertEquals("CLIPBOARD_CHANGED", detail["kode"])
        assertEquals("12", detail["length"])
        assertEquals("listener", detail["source"])
        listOf("clip_text", "current_lat", "wifi_ssid", "exam_host", "empty").forEach {
            assertFalse(it, detail.containsKey(it))
        }
    }

    @Test
    fun detailIsCappedAndKeysSanitized() {
        val many = (1..40).joinToString(" | ") { "key-$it=${"v".repeat(400)}" }
        val detail = cbxReportDetail("X", many, unknownKind = false)
        assertEquals(20, detail.size)
        assertTrue(detail.containsKey("key_1"))
        assertTrue(detail.values.all { it.length <= 300 })
    }

    @Test
    fun pesertaIdComesFromExamPathOnly() {
        assertEquals(1234, cbxReportPesertaIdFromUrl("https://exam.example.sch.id/ujian/1234"))
        assertEquals(55, cbxReportPesertaIdFromUrl("http://192.168.1.20/ujian/55?x=1"))
        assertNull(cbxReportPesertaIdFromUrl("https://exam.example.sch.id/siswa"))
        assertNull(cbxReportPesertaIdFromUrl("https://exam.example.sch.id/ujian/99999999999"))
        assertNull(cbxReportPesertaIdFromUrl(null))
    }

    @Test
    fun bodyMatchesContract() {
        val body = JSONObject(
            buildCbxReportBody(
                10_000L,
                device,
                CbxReportHeartbeat("s1", 7, mapOf("sematan" to true, "baterai" to 80)),
                listOf(event("s1-1", "berat"))
            )
        )
        assertEquals(1, body.getInt("v"))
        assertEquals(10_000L, body.getLong("kirimT"))
        assertEquals("dev1", body.getJSONObject("perangkat").getString("id"))
        assertEquals(392, body.getJSONObject("perangkat").getInt("kodeApp"))
        assertEquals(7, body.getJSONObject("detak").getInt("pesertaId"))
        assertTrue(body.getJSONObject("detak").getJSONObject("status").getBoolean("sematan"))
        val k = body.getJSONArray("kejadian").getJSONObject(0)
        assertEquals("pindah_aplikasi", k.getString("jenis"))
        assertEquals("berat", k.getString("tingkat"))
        assertEquals("s1", k.getString("sesi"))
    }

    @Test
    fun batchRespectsCountAndSize() {
        val small = (1..80).map { event("s1-$it") }
        assertEquals(50, cbxReportBatch(small, 1L, device, null).size)
        val big = (1..50).map {
            CbxReportEvent("s1-$it", "lainnya", "info", 1L, "s1", null, null, (1..20).associate { k -> "k$k" to "x".repeat(300) })
        }
        val batch = cbxReportBatch(big, 1L, device, null)
        assertTrue(batch.isNotEmpty())
        assertTrue(buildCbxReportBody(1L, device, null, batch).toByteArray(StandardCharsets.UTF_8).size <= CbxReportMaxBytes)
    }

    @Test
    fun acceptedRemovesDeliveredAndRejectedIds() {
        val outcome = parseCbxReportResponse(
            200,
            """{"ok":true,"v":1,"diterima":["a"],"ditolak":[{"id":"b","code":"PESERTA"}],"baru":1,"aktif":true,"detakDetik":60,"semuaKejadian":true}""",
            setOf("a", "b", "c")
        )
        outcome as CbxReportOutcome.Accepted
        assertEquals(setOf("a", "b"), outcome.remove)
        assertEquals(60, outcome.heartbeatSeconds)
        assertTrue(outcome.sendAll)
    }

    @Test
    fun errorCodesMapToActions() {
        assertTrue(parseCbxReportResponse(403, """{"ok":false,"code":"NONAKTIF","cobaLagiDetik":300}""", emptySet()) is CbxReportOutcome.Disabled)
        assertEquals(300_000L, (parseCbxReportResponse(403, """{"code":"NONAKTIF","cobaLagiDetik":300}""", emptySet()) as CbxReportOutcome.Disabled).retryAfterMillis)
        assertTrue(parseCbxReportResponse(403, """{"code":"BUKAN_SISWA"}""", emptySet()) is CbxReportOutcome.StopSession)
        assertTrue(parseCbxReportResponse(403, """{"code":"MODE_LIHAT"}""", emptySet()) is CbxReportOutcome.StopSession)
        assertTrue(parseCbxReportResponse(400, """{"code":"FORMAT"}""", emptySet()) is CbxReportOutcome.DropBatch)
        assertTrue(parseCbxReportResponse(413, null, emptySet()) is CbxReportOutcome.DropBatch)
        assertEquals("SESI", (parseCbxReportResponse(401, """{"code":"SESI"}""", emptySet()) as CbxReportOutcome.Retry).code)
        assertEquals(120_000L, (parseCbxReportResponse(403, """{"code":"BUKAN_LOCK"}""", emptySet()) as CbxReportOutcome.Retry).retryAfterMillis)
        assertEquals(5_000L, (parseCbxReportResponse(429, """{"code":"LAMBAT","cobaLagiDetik":5}""", emptySet()) as CbxReportOutcome.Retry).retryAfterMillis)
        assertTrue(parseCbxReportResponse(503, "<html>", emptySet()) is CbxReportOutcome.Retry)
    }

    @Test
    fun discoveryReadsSwitchAndHeartbeat() {
        val d = parseCbxReportDiscovery(200, """{"ok":true,"v":1,"aktif":false,"detakDetik":120,"semuaKejadian":true}""")
        assertNotNull(d)
        assertFalse(d!!.enabled)
        assertEquals(120, d.heartbeatSeconds)
        assertTrue(d.sendAll)
        assertNull(parseCbxReportDiscovery(404, "Not found"))
        assertNull(parseCbxReportDiscovery(200, """{"ok":true,"v":2}"""))
    }

    @Test
    fun heartbeatIsSlowerOnLowRam() {
        assertEquals(30_000L, cbxReportHeartbeatMillis(30, lowRam = false))
        assertEquals(60_000L, cbxReportHeartbeatMillis(30, lowRam = true))
        assertEquals(15_000L, cbxReportHeartbeatMillis(1, lowRam = false))
    }

    @Test
    fun queueRoundTripDropsOldEntries() {
        val now = 100L * 3600_000L
        val fresh = event("s1-1", t = now - 1_000L)
        val old = event("s1-2", t = now - CbxReportQueueMaxAgeMillis - 1L)
        val back = deserializeCbxReportQueue(serializeCbxReportQueue(listOf(fresh, old)), now)
        assertEquals(listOf(fresh), back)
        assertTrue(deserializeCbxReportQueue("not json", now).isEmpty())
        assertNull(deserializeCbxReportQueue(serializeCbxReportQueue(listOf(event("s1-3", pesertaId = null, t = now))), now)[0].pesertaId)
    }

    @Test
    fun queueDedupsAndDropsInfoFirstWhenFull() {
        var queue: List<CbxReportEvent> = listOf(event("s1-0", "berat"))
        queue = appendCbxReportQueue(queue, event("s1-0", "berat"))
        assertEquals(1, queue.size)
        for (i in 1 until CbxReportQueueMaxEntries) queue = appendCbxReportQueue(queue, event("s1-$i", "info"))
        assertEquals(CbxReportQueueMaxEntries, queue.size)
        queue = appendCbxReportQueue(queue, event("s1-new", "berat"))
        assertEquals(CbxReportQueueMaxEntries, queue.size)
        assertEquals("s1-0", queue.first().id)
        assertEquals("s1-new", queue.last().id)
        assertFalse(queue.any { it.id == "s1-1" })
    }

    @Test
    fun statusLineIsReadable() {
        val line = formatCbxReportStatus("""{"jawaban":"OK 3","antrean":0,"t":0}""", TimeZone.getTimeZone("UTC"))
        assertEquals("OK 3 · antrean 0", line)
        val withTime = formatCbxReportStatus("""{"jawaban":"SESI","antrean":4,"t":86400000}""", TimeZone.getTimeZone("UTC"))
        assertEquals("SESI · antrean 4 · 02-01 00:00:00", withTime)
    }
}
