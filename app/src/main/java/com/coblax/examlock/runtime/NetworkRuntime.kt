package com.coblax.examlock.runtime

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import com.coblax.examlock.model.BatteryDiagnostics
import com.coblax.examlock.model.CellularDiagnostics
import com.coblax.examlock.model.ExamBatteryStatus
import com.coblax.examlock.model.ExamNetworkStatus
import com.coblax.examlock.model.NetworkDiagnostics
import com.coblax.examlock.model.NetworkDnsProbeStatus
import com.coblax.examlock.model.NetworkDnsProbeVerdict
import com.coblax.examlock.model.NetworkLatencyBucket
import com.coblax.examlock.model.NetworkReadinessStatus
import com.coblax.examlock.model.NetworkReadinessUserVerdict
import com.coblax.examlock.model.NetworkReadinessVerdict
import com.coblax.examlock.model.WifiDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.util.Locale

internal const val GlobalDnsProbeHost = "one.one.one.one"

internal fun calculateWifiSignalLevel(rssi: Int): Int {
    return when {
        rssi >= -55 -> 4
        rssi >= -65 -> 3
        rssi >= -75 -> 2
        rssi >= -85 -> 1
        else -> 0
    }
}

internal fun getWifiBandLabel(frequencyMHz: Int?): String {
    return when (frequencyMHz) {
        null -> "-"
        in 2400..2500 -> "2.4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> "Lainnya"
    }
}

internal fun sanitizeWifiValue(rawValue: String?): String {
    val normalized = rawValue.orEmpty().trim().removePrefix("\"").removeSuffix("\"")
    return when {
        normalized.isBlank() -> "-"
        normalized.equals("<unknown ssid>", ignoreCase = true) -> "-"
        normalized.equals("02:00:00:00:00:00", ignoreCase = true) -> "-"
        else -> normalized
    }
}

internal fun getSimStateLabel(simState: Int): String {
    return when (simState) {
        TelephonyManager.SIM_STATE_ABSENT -> "ABSENT"
        TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "NETWORK_LOCKED"
        TelephonyManager.SIM_STATE_PIN_REQUIRED -> "PIN_REQUIRED"
        TelephonyManager.SIM_STATE_PUK_REQUIRED -> "PUK_REQUIRED"
        TelephonyManager.SIM_STATE_READY -> "READY"
        TelephonyManager.SIM_STATE_NOT_READY -> "NOT_READY"
        TelephonyManager.SIM_STATE_PERM_DISABLED -> "PERM_DISABLED"
        TelephonyManager.SIM_STATE_CARD_IO_ERROR -> "CARD_IO_ERROR"
        TelephonyManager.SIM_STATE_CARD_RESTRICTED -> "CARD_RESTRICTED"
        else -> "UNKNOWN"
    }
}

@Suppress("DEPRECATION")
internal fun getTelephonyNetworkTypeLabel(networkType: Int): String {
    return when (networkType) {
        TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
        TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
        TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
        TelephonyManager.NETWORK_TYPE_CDMA -> "CDMA"
        TelephonyManager.NETWORK_TYPE_EVDO_0 -> "EVDO_0"
        TelephonyManager.NETWORK_TYPE_EVDO_A -> "EVDO_A"
        TelephonyManager.NETWORK_TYPE_1xRTT -> "1xRTT"
        TelephonyManager.NETWORK_TYPE_HSDPA -> "HSDPA"
        TelephonyManager.NETWORK_TYPE_HSUPA -> "HSUPA"
        TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
        TelephonyManager.NETWORK_TYPE_IDEN -> "IDEN"
        TelephonyManager.NETWORK_TYPE_EVDO_B -> "EVDO_B"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_EHRPD -> "EHRPD"
        TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPAP"
        TelephonyManager.NETWORK_TYPE_GSM -> "GSM"
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "TD_SCDMA"
        TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
        TelephonyManager.NETWORK_TYPE_NR -> "NR / 5G"
        else -> "UNKNOWN"
    }
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal fun getNetworkDiagnostics(context: Context): NetworkDiagnostics {
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    val isAirplaneModeEnabled = runCatching {
        Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.AIRPLANE_MODE_ON,
            0
        ) == 1
    }.getOrDefault(false)

    if (connectivityManager == null) {
        return NetworkDiagnostics(
            activeNetworkAvailable = false,
            transports = emptyList(),
            hasInternetCapability = false,
            isValidated = false,
            isCaptivePortal = false,
            isMetered = false,
            isVpnActive = false,
            isAirplaneModeEnabled = isAirplaneModeEnabled,
            notRoaming = null,
            interfaceName = "-",
            wifi = null,
            cellular = null
        )
    }

    val activeNetwork = connectivityManager.activeNetwork
    val capabilities = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
    val linkProperties = activeNetwork?.let { connectivityManager.getLinkProperties(it) }

    if (activeNetwork == null || capabilities == null) {
        return NetworkDiagnostics(
            activeNetworkAvailable = false,
            transports = emptyList(),
            hasInternetCapability = false,
            isValidated = false,
            isCaptivePortal = false,
            isMetered = connectivityManager.isActiveNetworkMetered,
            isVpnActive = false,
            isAirplaneModeEnabled = isAirplaneModeEnabled,
            notRoaming = null,
            interfaceName = "-",
            wifi = null,
            cellular = null
        )
    }

    val transports = buildList {
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("WIFI")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("CELLULAR")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("ETHERNET")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) add("BLUETOOTH")
        if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
    }

    val isCellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    val isWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    val wifiDiagnostics =
        if (isWifi) {
            val wifiManager =
                context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiInfo = runCatching { wifiManager?.connectionInfo }.getOrNull()
            val rssi = wifiInfo?.rssi?.takeIf { it in -127..0 }
            val frequency = runCatching { wifiInfo?.frequency }.getOrNull()?.takeIf { it > 0 }
            val linkSpeed = runCatching { wifiInfo?.linkSpeed }.getOrNull()?.takeIf { it > 0 }
            WifiDiagnostics(
                ssid = sanitizeWifiValue(runCatching { wifiInfo?.ssid }.getOrNull()),
                bssid = sanitizeWifiValue(runCatching { wifiInfo?.bssid }.getOrNull()),
                rssiDbm = rssi,
                signalLevel = rssi?.let(::calculateWifiSignalLevel),
                linkSpeedMbps = linkSpeed,
                frequencyMHz = frequency,
                bandLabel = getWifiBandLabel(frequency),
                hiddenSsid = runCatching { wifiInfo?.hiddenSSID }.getOrNull(),
                locationPermissionGranted = hasLocationPermissionForWifi(context),
                locationServicesEnabled = isLocationServicesEnabled(context)
            )
        } else {
            null
        }
    val cellularDiagnostics =
        if (isCellular) {
            val telephonyManager = context.getSystemService(TelephonyManager::class.java)
            val networkType = runCatching {
                val dataType = telephonyManager?.dataNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
                val voiceType = telephonyManager?.voiceNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
                if (dataType != TelephonyManager.NETWORK_TYPE_UNKNOWN) {
                    dataType
                } else {
                    voiceType
                }
            }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)
            CellularDiagnostics(
                providerName = runCatching {
                    telephonyManager?.networkOperatorName.orEmpty().ifBlank { "-" }
                }.getOrDefault("-"),
                operatorCode = runCatching {
                    telephonyManager?.networkOperator.orEmpty().ifBlank { "-" }
                }.getOrDefault("-"),
                networkType = getTelephonyNetworkTypeLabel(networkType),
                roaming = runCatching { telephonyManager?.isNetworkRoaming }.getOrNull(),
                signalLevel = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        telephonyManager?.signalStrength?.level
                    } else {
                        null
                    }
                }.getOrNull(),
                simState = getSimStateLabel(
                    runCatching { telephonyManager?.simState ?: TelephonyManager.SIM_STATE_UNKNOWN }.getOrDefault(
                        TelephonyManager.SIM_STATE_UNKNOWN
                    )
                )
            )
        } else {
            null
        }

    return NetworkDiagnostics(
        activeNetworkAvailable = true,
        transports = transports,
        hasInternetCapability = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        isCaptivePortal = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
        isMetered = connectivityManager.isActiveNetworkMetered,
        isVpnActive = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            runCatching {
                @Suppress("DEPRECATION")
                connectivityManager.allNetworks.any { network ->
                    network != activeNetwork && connectivityManager.getNetworkCapabilities(network)
                        ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                }
            }.getOrDefault(false),
        isAirplaneModeEnabled = isAirplaneModeEnabled,
        notRoaming = if (isCellular && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)
        } else {
            null
        },
        interfaceName = linkProperties?.interfaceName ?: "-",
        wifi = wifiDiagnostics,
        cellular = cellularDiagnostics
    )
}

internal fun getBatteryDiagnostics(context: Context): BatteryDiagnostics {
    val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val rawStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val rawPlugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val rawHealth = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
    val rawTemperature = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
    val rawVoltage = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
    val rawLevel = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val rawScale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val powerManager = context.getSystemService(PowerManager::class.java)

    val statusLabel = when (rawStatus) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "CHARGING"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "DISCHARGING"
        BatteryManager.BATTERY_STATUS_FULL -> "FULL"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "NOT_CHARGING"
        else -> "UNKNOWN"
    }

    val pluggedSources = buildList {
        if (rawPlugged and BatteryManager.BATTERY_PLUGGED_USB != 0) add("USB")
        if (rawPlugged and BatteryManager.BATTERY_PLUGGED_AC != 0) add("AC")
        if (rawPlugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0) add("WIRELESS")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            rawPlugged and BatteryManager.BATTERY_PLUGGED_DOCK != 0
        ) {
            add("DOCK")
        }
    }

    val healthLabel = when (rawHealth) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "GOOD"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEAT"
        BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OVER_VOLTAGE"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "FAILURE"
        BatteryManager.BATTERY_HEALTH_COLD -> "COLD"
        else -> "UNKNOWN"
    }

    return BatteryDiagnostics(
        statusLabel = statusLabel,
        pluggedSource = pluggedSources.joinToString().ifBlank { "UNPLUGGED" },
        batterySaverEnabled = powerManager?.isPowerSaveMode == true,
        healthLabel = healthLabel,
        temperatureCelsius = if (rawTemperature >= 0) rawTemperature / 10f else null,
        voltageMillivolts = rawVoltage.takeIf { it >= 0 },
        levelRaw = rawLevel,
        scaleRaw = rawScale
    )
}

internal fun ExamNetworkStatus.toTransportLabel(): String {
    val normalizedLabel = label.trim().lowercase(Locale.US)
    val baseTransportLabel = when (normalizedLabel) {
        "wi-fi" -> "WiFi"
        "seluler", "cellular" -> "Cellular"
        "ethernet" -> "Ethernet"
        "online" -> "Online"
        "offline" -> "Offline"
        else -> label.ifBlank { "Unknown" }
    }
    return if (baseTransportLabel == "Cellular" && !cellularProvider.isNullOrBlank()) {
        "Cellular ($cellularProvider)"
    } else {
        baseTransportLabel
    }
}

internal fun resolveNetworkReadinessVerdict(
    connected: Boolean,
    diagnostics: NetworkDiagnostics
): NetworkReadinessVerdict = when {
    // Airplane mode only explains a missing connection. Students often turn it on to
    // silence calls and then turn Wi-Fi back on; that phone is online and used to be
    // refused the exam as "turn off airplane mode".
    diagnostics.isAirplaneModeEnabled && !connected -> NetworkReadinessVerdict.AirplaneMode
    !connected -> NetworkReadinessVerdict.Offline
    diagnostics.isVpnActive -> NetworkReadinessVerdict.VpnActive
    diagnostics.isCaptivePortal -> NetworkReadinessVerdict.CaptivePortal
    diagnostics.hasInternetCapability && !diagnostics.isValidated -> NetworkReadinessVerdict.Unvalidated
    else -> NetworkReadinessVerdict.ConnectedStable
}

internal fun readNetworkReadinessStatus(context: Context): NetworkReadinessStatus {
    val examStatus = readExamNetworkStatus(context)
    val diagnostics = getNetworkDiagnostics(context)
    val verdict = resolveNetworkReadinessVerdict(
        connected = examStatus.isConnected,
        diagnostics = diagnostics
    )
    val quickFixReason = when (verdict) {
        NetworkReadinessVerdict.Offline -> "offline"
        NetworkReadinessVerdict.Unvalidated -> "unvalidated"
        NetworkReadinessVerdict.CaptivePortal -> "captive_portal"
        NetworkReadinessVerdict.VpnActive -> "vpn_active"
        NetworkReadinessVerdict.AirplaneMode -> "airplane_mode"
        NetworkReadinessVerdict.Unstable -> "unstable"
        NetworkReadinessVerdict.ConnectedStable -> null
    }
    return NetworkReadinessStatus(
        examStatus = examStatus,
        diagnostics = diagnostics,
        verdict = verdict,
        transportLabel = examStatus.toTransportLabel(),
        quickFixReason = quickFixReason,
        userFacingVerdict = resolveNetworkReadinessUserVerdict(verdict, NetworkDnsProbeStatus()),
        userFacingQuickFixText = resolveNetworkReadinessQuickFixText(
            verdict = verdict,
            dnsProbeStatus = NetworkDnsProbeStatus()
        )
    )
}

internal fun networkProbeHostForExamUrl(
    examUrl: String,
    fallbackHost: String = "example.com"
): String {
    return runCatching { URI(examUrl.trim()).host.orEmpty().trim() }
        .getOrDefault("")
        .ifBlank { fallbackHost }
}

internal suspend fun readNetworkReadinessStatusWithExamHostProbe(
    context: Context,
    examUrl: String,
    timeoutMillis: Long = 3_000L,
    slowThresholdMillis: Long = 1_500L
): NetworkReadinessStatus {
    return readNetworkReadinessStatusWithProbe(
        context = context,
        probeHost = networkProbeHostForExamUrl(examUrl),
        timeoutMillis = timeoutMillis,
        slowThresholdMillis = slowThresholdMillis
    )
}

internal suspend fun readNetworkReadinessStatusWithProbe(
    context: Context,
    probeHost: String = "example.com",
    globalProbeHost: String = GlobalDnsProbeHost,
    timeoutMillis: Long = 3_000L,
    slowThresholdMillis: Long = 1_500L
): NetworkReadinessStatus {
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
    val initialNetwork = connectivityManager?.activeNetwork
    val baseStatus = readNetworkReadinessStatus(context)
    val skipProbeReason =
        if (!baseStatus.examStatus.isConnected ||
            baseStatus.verdict == NetworkReadinessVerdict.AirplaneMode ||
            baseStatus.verdict == NetworkReadinessVerdict.VpnActive
        ) {
            baseStatus.verdict
        } else {
            null
        }
    val (globalProbeStatus, probeStatus) = coroutineScope {
        val globalProbe = async {
            if (skipProbeReason != null) {
                NetworkDnsProbeStatus(
                    verdict = NetworkDnsProbeVerdict.Skipped,
                    host = globalProbeHost,
                    error = skipProbeReason.name.lowercase(Locale.US)
                )
            } else {
                probeNetworkDnsStatus(
                    host = globalProbeHost,
                    timeoutMillis = timeoutMillis,
                    slowThresholdMillis = slowThresholdMillis
                )
            }
        }
        val examProbe = async {
            if (skipProbeReason != null) {
                NetworkDnsProbeStatus(
                    verdict = NetworkDnsProbeVerdict.Skipped,
                    host = probeHost,
                    error = skipProbeReason.name.lowercase(Locale.US)
                )
            } else {
                probeNetworkDnsStatus(
                    host = probeHost,
                    timeoutMillis = timeoutMillis,
                    slowThresholdMillis = slowThresholdMillis
                )
            }
        }
        globalProbe.await() to examProbe.await()
    }
    // Discard stale probe results when Wi-Fi/data changed during resolution.
    if (initialNetwork != connectivityManager?.activeNetwork) {
        return readNetworkReadinessStatus(context)
    }
    // Escalate to Unstable when OS reports connected but DNS probes confirm
    // the connection is not actually functional (both global and exam host fail).
    val effectiveVerdict =
        if (baseStatus.verdict == NetworkReadinessVerdict.ConnectedStable &&
            dnsProbeFailedOrTimedOut(globalProbeStatus) &&
            dnsProbeFailedOrTimedOut(probeStatus)
        ) {
            NetworkReadinessVerdict.Unstable
        } else {
            baseStatus.verdict
        }
    return baseStatus.copy(
        verdict = effectiveVerdict,
        quickFixReason = if (effectiveVerdict != baseStatus.verdict) "unstable" else baseStatus.quickFixReason,
        dnsProbeStatus = probeStatus,
        globalDnsProbeStatus = globalProbeStatus,
        userFacingVerdict = resolveNetworkReadinessUserVerdict(
            effectiveVerdict, probeStatus, globalProbeStatus
        ),
        userFacingQuickFixText = resolveNetworkReadinessQuickFixText(
            verdict = effectiveVerdict,
            dnsProbeStatus = probeStatus,
            globalDnsProbeStatus = globalProbeStatus
        )
    )
}

internal suspend fun probeNetworkDnsStatus(
    host: String,
    timeoutMillis: Long = 3_000L,
    slowThresholdMillis: Long = 1_500L,
    resolver: suspend (String) -> Unit = { resolveNetworkDnsHost(it) }
): NetworkDnsProbeStatus {
    val startedAt = System.nanoTime()
    val result = withTimeoutOrNull(timeoutMillis) {
        try {
            resolver(host)
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure<Unit>(error)
        }
    } ?: return NetworkDnsProbeStatus(
        verdict = NetworkDnsProbeVerdict.Timeout,
        host = host,
        latencyMillis = timeoutMillis,
        latencyBucket = NetworkLatencyBucket.Timeout,
        error = "timeout"
    )
    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
    return result.fold(
        onSuccess = {
            NetworkDnsProbeStatus(
                verdict = NetworkDnsProbeVerdict.Resolved,
                host = host,
                latencyMillis = elapsedMs,
                latencyBucket = resolveNetworkLatencyBucket(elapsedMs, slowThresholdMillis)
            )
        },
        onFailure = { throwable ->
            // A busy resolver means the host was never looked up. Reporting that as a
            // DNS failure told students their network was broken when nothing had been
            // asked of it, so it stays inconclusive and the global probe decides.
            if (throwable is DnsResolverBusyException) {
                NetworkDnsProbeStatus(
                    verdict = NetworkDnsProbeVerdict.Skipped,
                    host = host,
                    error = "resolver_busy"
                )
            } else {
                NetworkDnsProbeStatus(
                    verdict = NetworkDnsProbeVerdict.Failed,
                    host = host,
                    latencyMillis = elapsedMs,
                    latencyBucket = resolveNetworkLatencyBucket(elapsedMs, slowThresholdMillis),
                    error = throwable.javaClass.simpleName.take(80)
                )
            }
        }
    )
}

internal fun resolveNetworkLatencyBucket(
    latencyMillis: Long?,
    slowThresholdMillis: Long = 900L
): NetworkLatencyBucket {
    val latency = latencyMillis ?: return NetworkLatencyBucket.Unknown
    return when {
        latency >= slowThresholdMillis -> NetworkLatencyBucket.Slow
        latency >= slowThresholdMillis / 2 -> NetworkLatencyBucket.Moderate
        else -> NetworkLatencyBucket.Fast
    }
}

private fun dnsProbeFailedOrTimedOut(status: NetworkDnsProbeStatus): Boolean {
    return status.verdict == NetworkDnsProbeVerdict.Failed ||
        status.verdict == NetworkDnsProbeVerdict.Timeout
}

private fun dnsProbeSlow(status: NetworkDnsProbeStatus): Boolean {
    return status.latencyBucket == NetworkLatencyBucket.Slow
}

private fun dnsProbeUnresolved(status: NetworkDnsProbeStatus): Boolean {
    return status.verdict == NetworkDnsProbeVerdict.NotRun ||
        status.verdict == NetworkDnsProbeVerdict.Skipped
}

internal fun resolveNetworkReadinessUserVerdict(
    verdict: NetworkReadinessVerdict,
    dnsProbeStatus: NetworkDnsProbeStatus,
    globalDnsProbeStatus: NetworkDnsProbeStatus
): NetworkReadinessUserVerdict {
    return when (verdict) {
        NetworkReadinessVerdict.Offline -> NetworkReadinessUserVerdict.Offline
        NetworkReadinessVerdict.CaptivePortal -> NetworkReadinessUserVerdict.CaptivePortal
        NetworkReadinessVerdict.Unvalidated -> NetworkReadinessUserVerdict.Unvalidated
        NetworkReadinessVerdict.VpnActive -> NetworkReadinessUserVerdict.VpnActive
        NetworkReadinessVerdict.AirplaneMode -> NetworkReadinessUserVerdict.AirplaneMode
        NetworkReadinessVerdict.Unstable -> NetworkReadinessUserVerdict.Unstable
        NetworkReadinessVerdict.ConnectedStable -> when {
            dnsProbeFailedOrTimedOut(dnsProbeStatus) ||
                (dnsProbeUnresolved(dnsProbeStatus) && dnsProbeFailedOrTimedOut(globalDnsProbeStatus)) ->
                NetworkReadinessUserVerdict.DnsFailed
            dnsProbeSlow(dnsProbeStatus) ||
                (dnsProbeUnresolved(dnsProbeStatus) && dnsProbeSlow(globalDnsProbeStatus)) ->
                NetworkReadinessUserVerdict.Slow
            else -> NetworkReadinessUserVerdict.Stable
        }
    }
}

internal fun resolveNetworkReadinessUserVerdict(
    verdict: NetworkReadinessVerdict,
    dnsProbeStatus: NetworkDnsProbeStatus
): NetworkReadinessUserVerdict {
    return resolveNetworkReadinessUserVerdict(
        verdict = verdict,
        dnsProbeStatus = dnsProbeStatus,
        globalDnsProbeStatus = NetworkDnsProbeStatus()
    )
}

internal fun resolveNetworkReadinessQuickFixText(
    verdict: NetworkReadinessVerdict,
    dnsProbeStatus: NetworkDnsProbeStatus,
    globalDnsProbeStatus: NetworkDnsProbeStatus
): String? {
    return when (resolveNetworkReadinessUserVerdict(verdict, dnsProbeStatus, globalDnsProbeStatus)) {
        NetworkReadinessUserVerdict.Stable -> null
        NetworkReadinessUserVerdict.Slow ->
            "Koneksi terdeteksi lambat. Pindah ke Wi-Fi/data yang lebih stabil sebelum mulai ujian."
        NetworkReadinessUserVerdict.DnsFailed -> {
            val globalFailed = dnsProbeFailedOrTimedOut(globalDnsProbeStatus)
            val examFailed = dnsProbeFailedOrTimedOut(dnsProbeStatus)
            when {
                globalFailed && examFailed ->
                    "DNS global dan host ujian gagal. Ganti jaringan/DNS, matikan VPN bila perlu, lalu refresh."
                globalFailed ->
                    "DNS global gagal. Ganti jaringan/DNS, matikan VPN bila perlu, lalu refresh."
                else ->
                    "DNS host ujian gagal. Cek jaringan/server ujian, ganti DNS bila perlu, lalu refresh."
            }
        }
        NetworkReadinessUserVerdict.VpnActive ->
            "VPN terdeteksi aktif. Matikan VPN dari pengaturan jaringan, lalu refresh."
        NetworkReadinessUserVerdict.Offline ->
            "Aktifkan Wi-Fi atau data seluler, lalu refresh."
        NetworkReadinessUserVerdict.CaptivePortal ->
            "Selesaikan login captive portal jaringan, lalu kembali dan refresh."
        NetworkReadinessUserVerdict.Unvalidated ->
            "Android belum memvalidasi internet. Tunggu sebentar atau pindah jaringan."
        NetworkReadinessUserVerdict.AirplaneMode ->
            "Matikan mode pesawat atau aktifkan Wi-Fi/data seluler."
        NetworkReadinessUserVerdict.Unstable ->
            "Gunakan jaringan paling stabil sebelum mulai ujian."
    }
}

internal fun resolveNetworkReadinessQuickFixText(
    verdict: NetworkReadinessVerdict,
    dnsProbeStatus: NetworkDnsProbeStatus
): String? {
    return resolveNetworkReadinessQuickFixText(
        verdict = verdict,
        dnsProbeStatus = dnsProbeStatus,
        globalDnsProbeStatus = NetworkDnsProbeStatus()
    )
}

internal fun readExamNetworkStatus(context: Context): ExamNetworkStatus {
    val connectivityManager = context.getSystemService(ConnectivityManager::class.java)
        ?: return ExamNetworkStatus(
            label = "Offline",
            detail = "Perangkat belum menemukan koneksi aktif",
            isConnected = false
        )

    val activeNetwork = connectivityManager.activeNetwork
        ?: return ExamNetworkStatus(
            label = "Offline",
            detail = "Periksa Wi-Fi atau data seluler",
            isConnected = false
        )

    val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
        ?: return ExamNetworkStatus(
            label = "Offline",
            detail = "Koneksi aktif tidak bisa dibaca",
            isConnected = false
        )

    return when {
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
            ExamNetworkStatus(
                label = "Wi-Fi",
                detail = "Jaringan lokal siap dipakai",
                isConnected = true
            )

        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
            ExamNetworkStatus(
                label = "Seluler",
                detail = "Pastikan sinyal stabil",
                isConnected = true,
                cellularProvider = runCatching {
                    context.getSystemService(TelephonyManager::class.java)
                        ?.networkOperatorName
                        ?.trim()
                }.getOrNull().orEmpty().ifBlank { null }
            )

        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ->
            ExamNetworkStatus(
                label = "Ethernet",
                detail = "Koneksi kabel aktif",
                isConnected = true
            )

        else ->
            ExamNetworkStatus(
                label = "Online",
                detail = "Koneksi terdeteksi",
                isConnected = true
            )
    }
}

internal fun readExamBatteryStatus(context: Context): ExamBatteryStatus {
    val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    return readExamBatteryStatus(batteryIntent)
}

internal fun readExamBatteryStatus(intent: Intent?): ExamBatteryStatus {
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val rawStatus = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val isCharging =
        rawStatus == BatteryManager.BATTERY_STATUS_CHARGING ||
            rawStatus == BatteryManager.BATTERY_STATUS_FULL

    val levelPercent =
        if (level >= 0 && scale > 0) {
            ((level * 100f) / scale).toInt().coerceIn(0, 100)
        } else {
            0
        }

    return ExamBatteryStatus(
        levelPercent = levelPercent,
        isCharging = isCharging
    )
}
