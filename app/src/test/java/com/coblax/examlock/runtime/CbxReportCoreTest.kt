package com.coblax.examlock.runtime

import com.coblax.examlock.LowRamTier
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
        assertEquals("pindah_aplikasi", cbxReportKindFor("APP_SWITCH_DETECTED"))
        assertEquals("lainnya", cbxReportKindFor(com.coblax.examlock.AppSwitchVisibilityInterruptedCode))
        assertEquals("pindah_aplikasi", cbxReportKindFor("ACCESSIBILITY_GUARD_APP_SWITCH_DETECTED"))
        assertEquals("lainnya", cbxReportKindFor("ACCESSIBILITY_GUARD_SYSTEM_PANEL_DETECTED"))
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
        assertEquals(17, detail.size)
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
        assertTrue(parseCbxReportResponse(413, null, emptySet()) is CbxReportOutcome.TooLarge)
        assertTrue(parseCbxReportResponse(400, """{"code":"BESAR"}""", emptySet()) is CbxReportOutcome.TooLarge)
        assertEquals("SESI", (parseCbxReportResponse(401, """{"code":"SESI"}""", emptySet()) as CbxReportOutcome.Retry).code)
        assertEquals(120_000L, (parseCbxReportResponse(403, """{"code":"BUKAN_LOCK"}""", emptySet()) as CbxReportOutcome.Retry).retryAfterMillis)
        val slow = parseCbxReportResponse(429, """{"code":"LAMBAT","cobaLagiDetik":5}""", emptySet()) as CbxReportOutcome.Retry
        assertEquals(5_000L, slow.retryAfterMillis)
        assertFalse(slow.busy)
        assertTrue((parseCbxReportResponse(503, "<html>", emptySet()) as CbxReportOutcome.Retry).busy)
        assertTrue((parseCbxReportResponse(503, """{"code":"SIBUK","cobaLagiDetik":30}""", emptySet()) as CbxReportOutcome.Retry).busy)
    }

    @Test
    fun busyServerBacksOffThirtySixtyThenTwoMinutes() {
        assertEquals(30_000L, cbxReportBusyRetryMillis(1, 30_000L))
        assertEquals(60_000L, cbxReportBusyRetryMillis(2, 30_000L))
        assertEquals(120_000L, cbxReportBusyRetryMillis(3, 30_000L))
        assertEquals(120_000L, cbxReportBusyRetryMillis(9, null))
        // A longer server hint always wins.
        assertEquals(300_000L, cbxReportBusyRetryMillis(1, 300_000L))
    }

    @Test
    fun tooLargeBatchIsHalvedUntilOneEventIsLeft() {
        assertEquals(25, cbxReportSmallerBatchAfterTooLarge(50))
        assertEquals(1, cbxReportSmallerBatchAfterTooLarge(2))
        assertNull(cbxReportSmallerBatchAfterTooLarge(1))
    }

    @Test
    fun batchFollowsServerLimitsButNeverExceedsContract() {
        val events = (1..80).map { event("s1-$it") }
        assertEquals(10, cbxReportBatch(events, 1L, device, null, maxEvents = 10).size)
        assertEquals(50, cbxReportBatch(events, 1L, device, null, maxEvents = 500).size)
        // One oversized event is still sent alone, so a 413 can drop it instead of looping.
        val huge = listOf(CbxReportEvent("s1-1", "lainnya", "info", 1L, "s1", null, null, mapOf("k" to "x".repeat(9_000))))
        assertEquals(1, cbxReportBatch(huge, 1L, device, null, maxBytes = 4 * 1024).size)
        val bodySize = { b: List<CbxReportEvent> -> buildCbxReportBody(1L, device, null, b).toByteArray(StandardCharsets.UTF_8).size }
        val medium = (1..30).map { CbxReportEvent("s1-$it", "lainnya", "info", 1L, "s1", null, null, mapOf("k" to "x".repeat(300))) }
        val limited = cbxReportBatch(medium, 1L, device, null, maxBytes = 4 * 1024)
        assertTrue(limited.size in 1 until 30)
        assertTrue(bodySize(limited) <= 4 * 1024)
    }

    @Test
    fun discoveryReadsServerBatchLimits() {
        val d = parseCbxReportDiscovery(200, """{"ok":true,"v":1,"maksKejadian":20,"maksByte":32768}""")!!
        assertEquals(20, d.maxEvents)
        assertEquals(32_768, d.maxBytes)
        val capped = parseCbxReportDiscovery(200, """{"ok":true,"v":1,"maksKejadian":500,"maksByte":1048576}""")!!
        assertEquals(50, capped.maxEvents)
        assertEquals(CbxReportMaxBytes, capped.maxBytes)
        val junk = parseCbxReportDiscovery(200, """{"ok":true,"v":1,"maksKejadian":0,"maksByte":100}""")!!
        assertEquals(50, junk.maxEvents)
        assertEquals(CbxReportMaxBytes, junk.maxBytes)
        val absent = parseCbxReportDiscovery(200, """{"ok":true,"v":1}""")!!
        assertEquals(50, absent.maxEvents)
        assertEquals(CbxReportMaxBytes, absent.maxBytes)
    }

    @Test
    fun onlyNetworkRecoveryWakesTheOfflineWait() {
        assertTrue(cbxReportIsBackOnline("NETWORK_OFFLINE_RECOVERED"))
        assertFalse(cbxReportIsBackOnline("NETWORK_OFFLINE_STARTED"))
        assertFalse(cbxReportIsBackOnline("APP_SWITCH_DETECTED"))
    }

    @Test
    fun cloneContainerIsReportedAsCloneAppWithItsEvidence() {
        val emulatorDetails = "fingerprint=generic/sdk_gphone64:14/x | model=sdk_gphone64_x86_64 | ro.kernel.qemu=1 | no_battery"
        val emulator = buildCbxReportEvent("VIRTUAL_ENVIRONMENT_DETECTED", emulatorDetails, DiagnosticEventLevel.SECURITY, "s1", 1, 5L, null, sendAll = false)!!
        assertEquals("emulator", emulator.kind)
        assertEquals("sdk_gphone64_x86_64", emulator.detail["model"])
        assertEquals("1", emulator.detail["ro_kernel_qemu"])
        assertEquals("generic/sdk_gphone64:14/x", emulator.detail["fingerprint"])
        assertEquals("no_battery", emulator.detail["catatan"])

        val clone = buildCbxReportEvent(
            "VIRTUAL_ENVIRONMENT_DETECTED",
            "virtual_container=process:com.lbe.parallel:p0 | clone_app_installed_info=com.lbe.parallel.intl",
            DiagnosticEventLevel.SECURITY, "s1", 2, 5L, null, sendAll = false
        )!!
        assertEquals("aplikasi_kloning", clone.kind)
        assertEquals("berat", clone.level)
        assertEquals("com.lbe.parallel.intl", clone.detail["clone_app_installed_info"])
        // Only an installed clone app (not running inside it) stays an emulator report.
        assertEquals("emulator", cbxReportKindFor("VIRTUAL_ENVIRONMENT_DETECTED", "clone_app_installed_info=com.lbe.parallel.intl"))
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

    @Test
    fun detailSplitsSemicolonsAndKeepsPlainFlags() {
        val detail = cbxReportDetail("CLIPBOARD_CHANGED", "decision=block;source=listener | strict_all | still_pinned | https://x.y/z", unknownKind = false)
        assertEquals("block", detail["decision"])
        assertEquals("listener", detail["source"])
        assertEquals("strict_all still_pinned", detail["catatan"])
    }

    @Test
    fun pairClosesQueuedStartWithDuration() {
        assertEquals("NETWORK_OFFLINE_STARTED", cbxReportPairStartOf("NETWORK_OFFLINE_RECOVERED"))
        assertNull(cbxReportPairStartOf("NETWORK_OFFLINE_STARTED"))
        val start = CbxReportEvent("s1-1", "jaringan_putus", "peringatan", 1_000L, "s1", 7, null, mapOf("kode" to "NETWORK_OFFLINE_STARTED"))
        val end = CbxReportEvent("s1-2", "network_offline_recovered", "info", 46_000L, "s1", 7, null, mapOf("kode" to "NETWORK_OFFLINE_RECOVERED", "jenisAsli" to "network_offline_recovered"))
        val open = CbxReportOpenEvent("s1-1", 1_000L, "jaringan_putus", "peringatan", 7)
        val (queue, extra) = closeCbxReportPair(listOf(start), open, end)
        assertNull(extra)
        assertEquals(45_000L, queue[0].durationMs)
    }

    @Test
    fun pairSentAlreadyBecomesClosingEvent() {
        val end = CbxReportEvent("s1-9", "network_offline_recovered", "info", 61_000L, "s1", null, null, mapOf("kode" to "NETWORK_OFFLINE_RECOVERED", "jenisAsli" to "x"))
        val open = CbxReportOpenEvent("s1-1", 1_000L, "jaringan_putus", "peringatan", 7)
        val (queue, extra) = closeCbxReportPair(emptyList(), open, end)
        assertTrue(queue.isEmpty())
        assertEquals("s1-1", extra!!.endOf)
        assertEquals("jaringan_putus", extra.kind)
        assertEquals("peringatan", extra.level)
        assertEquals(60_000L, extra.durationMs)
        assertEquals(7, extra.pesertaId)
        assertFalse(extra.detail.containsKey("jenisAsli"))
        assertEquals("s1-1", JSONObject(buildCbxReportBody(1L, device, null, listOf(extra))).getJSONArray("kejadian").getJSONObject(0).getString("akhirDari"))
        val back = deserializeCbxReportQueue(serializeCbxReportQueue(listOf(extra.copy(t = 100L))), 200L)
        assertEquals("s1-1", back[0].endOf)
    }

    @Test
    fun bypassedConditionsOnlyForBypassedChecks() {
        val c = CbxReportRealConditions(
            developerOptions = true, usbAdb = true, root = "Magisk | su", bluetooth = true,
            accessibility = listOf("com.a", "com.a"), virtualEnvironment = true
        )
        val active = cbxReportBypassedActive(setOf("adb", "root", "accessibility", "apk_integrity"), c)
        assertEquals(mapOf("accessibility" to "com.a", "adb" to "developer_options,usb", "root" to "Magisk , su"), active)
        assertEquals("aktif=accessibility,adb,root | accessibility=com.a | adb=developer_options,usb | root=Magisk , su", cbxReportBypassedDetails(active))
        assertEquals("aktif=none", cbxReportBypassedDetails(emptyMap()))
        assertTrue(cbxReportBypassedActive(setOf("adb"), CbxReportRealConditions()).isEmpty())
        val parsed = cbxReportDetail(CbxReportBypassedConditionCode, cbxReportBypassedDetails(active), unknownKind = false)
        assertEquals("developer_options,usb", parsed["adb"])
        assertEquals("kondisi_bypass", cbxReportKindFor(CbxReportBypassedConditionCode))
    }

    @Test
    fun stateEventsAreNeverMerged() {
        val a = CbxReportEvent("s-1", "bypass", "peringatan", 1_000L, "s", null, null, mapOf("kode" to CbxReportBypassCode, "perangkat" to "adb"))
        assertNull(mergeCbxReportRepeat(listOf(a), a.copy(id = "s-2", t = 2_000L, detail = mapOf("kode" to CbxReportBypassCode, "perangkat" to "none"))))
        val b = a.copy(kind = "kondisi_bypass", detail = mapOf("kode" to CbxReportBypassedConditionCode))
        assertNull(mergeCbxReportRepeat(listOf(b), b.copy(id = "s-3", t = 2_000L)))
    }

    @Test
    fun queueLimitFollowsMemoryTier() {
        assertEquals(2000, cbxReportQueueLimit(LowRamTier.Normal))
        assertEquals(500, cbxReportQueueLimit(LowRamTier.Low))
        assertEquals(300, cbxReportQueueLimit(LowRamTier.Ultra))
        assertEquals(180_000L, cbxReportOfflinePersistMillis(LowRamTier.Ultra))
    }

    @Test
    fun trimDropsOldestInfoFirst() {
        fun e(id: String, level: String) = CbxReportEvent(id, "x", level, 1L, "s", null, null, emptyMap())
        val q = listOf(e("1", "berat"), e("2", "info"), e("3", "peringatan"), e("4", "info"), e("5", "berat"))
        assertEquals(listOf("1", "3", "5"), trimCbxReportQueue(q, 3).map { it.id })
        assertEquals(listOf("3", "5"), trimCbxReportQueue(q, 2).map { it.id })
        assertEquals(q, trimCbxReportQueue(q, 10))
        assertEquals(listOf("1", "3", "4", "5"), appendCbxReportQueue(q.take(4), e("5", "berat"), 4).map { it.id })
    }

    @Test
    fun probeTellsMissingApiFromTemporaryErrors() {
        val t = "http://exam.sch.id"
        val ok = """{"ok":true,"v":1,"aktif":true,"detakDetik":30}"""
        assertTrue(classifyCbxReportProbe(200, ok, null, t) is CbxReportProbe.Found)
        assertEquals(CbxReportProbe.Absent, classifyCbxReportProbe(404, "<html>", null, t))
        assertEquals(CbxReportProbe.Absent, classifyCbxReportProbe(200, "<html>login</html>", null, t))
        assertEquals(CbxReportProbe.Absent, classifyCbxReportProbe(302, null, "http://exam.sch.id/login", t))
        assertEquals(CbxReportProbe.Absent, classifyCbxReportProbe(301, null, "https://other.id/api/lock/laporan", t))
        assertEquals(CbxReportProbe.Moved("https://exam.sch.id"), classifyCbxReportProbe(301, null, "https://exam.sch.id/api/lock/laporan", t))
        val secure = "https://exam.sch.id"
        for (origin in listOf(t, "$secure:8443", "https://other.id")) {
            assertEquals(CbxReportProbe.Absent, classifyCbxReportProbe(302, null, "$origin/api/lock/laporan", secure))
        }
        assertEquals(mapOf("kode" to "EXAM_PAGE_STALLED", "attempt" to "1"),
            cbxReportDetail("EXAM_PAGE_STALLED", "attempt=1 | dns=private | pending=host | resolve=address", false))
        assertEquals(CbxReportProbe.Temporary, classifyCbxReportProbe(502, "<html>Bad gateway</html>", null, t))
        assertEquals(CbxReportProbe.Temporary, classifyCbxReportProbe(503, null, null, t))
    }

    @Test
    fun retryBacksOff() {
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 120_000L), (1..4).map { cbxReportRetryMillis(it, networkError = true) })
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 600_000L), (1..6).map { cbxReportRetryMillis(it, networkError = false) })
    }

    @Test
    fun restoredQueueKeepsRecentEventsWithoutPeserta() {
        val now = 10_000_000L
        val withPeserta = CbxReportEvent("a-1", "root", "berat", now - 40 * 60_000L, "a", 7, null, mapOf("kode" to "ROOT"))
        val recent = withPeserta.copy(id = "a-2", t = now - 5 * 60_000L, pesertaId = null)
        val old = recent.copy(id = "a-3", t = now - 31 * 60_000L)
        val restored = restoreCbxReportQueue(listOf(withPeserta, recent, old), now)
        assertEquals(listOf("a-1", "a-2"), restored.map { it.id })
        assertNull(restored[0].detail["sesi_lalu"])
        assertEquals("1", restored[1].detail["sesi_lalu"])
        assertEquals("a", restored[1].session)
    }

    @Test
    fun repeatsWithinWindowAreCounted() {
        val first = CbxReportEvent("s1-1", "pindah_aplikasi", "berat", 1_000L, "s1", 7, null, mapOf("kode" to "APP_SWITCH_DETECTED"))
        val again = first.copy(id = "s1-2", t = 5_000L)
        val q1 = mergeCbxReportRepeat(listOf(first), again)!!
        assertEquals("2", q1[0].detail["ulang"])
        assertEquals("4000", q1[0].detail["ulang_rentang_ms"])
        val q2 = mergeCbxReportRepeat(q1, first.copy(id = "s1-3", t = 9_000L))!!
        assertEquals("3", q2[0].detail["ulang"])
        assertEquals("8000", q2[0].detail["ulang_rentang_ms"])
        assertNull(mergeCbxReportRepeat(q2, first.copy(id = "s1-4", t = 12_000L)))
        assertNull(mergeCbxReportRepeat(q2, first.copy(id = "s1-5", t = 5_000L, detail = mapOf("kode" to "OVERLAY_TOUCH_DETECTED"))))
        val start = first.copy(kind = "jaringan_putus", detail = mapOf("kode" to "NETWORK_OFFLINE_STARTED"))
        assertNull(mergeCbxReportRepeat(listOf(start), start.copy(id = "s1-6", t = 2_000L)))
    }

    @Test
    fun bypassStateDetailsAndLevel() {
        val state = CbxReportBypassState(device = setOf("root", "adb"), qr = setOf("vpn", "root"), tampered = emptySet())
        assertEquals("perangkat=adb,root | qr=vpn | segel_rusak=none", state.details())
        assertEquals("adb,root,vpn", state.heartbeat())
        assertEquals(DiagnosticEventLevel.WARNING, cbxReportBypassLevel(state))
        val broken = CbxReportBypassState(emptySet(), emptySet(), setOf("root"))
        assertEquals(DiagnosticEventLevel.SECURITY, cbxReportBypassLevel(broken))
        assertTrue(CbxReportBypassState(emptySet(), emptySet(), emptySet()).isEmpty)
        val event = buildCbxReportEvent(CbxReportBypassCode, state.details(), cbxReportBypassLevel(state), "s1", 3, 5L, 7, sendAll = false)!!
        assertEquals("bypass", event.kind)
        assertEquals("peringatan", event.level)
        assertEquals("adb,root", event.detail["perangkat"])
        assertEquals("none", event.detail["segel_rusak"])
    }
}
