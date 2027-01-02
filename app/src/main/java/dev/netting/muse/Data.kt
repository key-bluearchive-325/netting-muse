package dev.netting.muse

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.telephony.TelephonyManager
import java.io.File
import java.util.Calendar

// ---------------------------------------------------------------------------
// Models
// ---------------------------------------------------------------------------

enum class Period(val label: String) {
    DAY("1日"), WEEK("1週間"), MONTH("1ヶ月"), HALF_YEAR("6ヶ月"), YEAR("1年");

    fun startTime(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        when (this) {
            DAY -> cal.add(Calendar.DAY_OF_YEAR, -1)
            WEEK -> cal.add(Calendar.DAY_OF_YEAR, -7)
            MONTH -> cal.add(Calendar.MONTH, -1)
            HALF_YEAR -> cal.add(Calendar.MONTH, -6)
            YEAR -> cal.add(Calendar.YEAR, -1)
        }
        return cal.timeInMillis
    }
}

data class AppUsage(
    val uid: Int,
    val label: String,
    val packageName: String?,
    val isSystem: Boolean,
    val wifiRx: Long,
    val wifiTx: Long,
    val mobileRx: Long,
    val mobileTx: Long,
) {
    val rx: Long get() = wifiRx + mobileRx
    val tx: Long get() = wifiTx + mobileTx
    val total: Long get() = rx + tx
    val wifiTotal: Long get() = wifiRx + wifiTx
    val mobileTotal: Long get() = mobileRx + mobileTx
}

data class BatteryState(
    val percent: Int = -1,
    val charging: Boolean = false,
    val statusLabel: String = "不明",
    val pluggedLabel: String = "バッテリー",
    val temperatureC: Float? = null,
    val voltageV: Float? = null,
    val currentMa: Int? = null,
    val healthLabel: String = "不明",
)

data class NetworkState(
    val connected: Boolean = false,
    val typeLabel: String = "オフライン",
    val isWifi: Boolean = false,
    val isMobile: Boolean = false,
    val isVpn: Boolean = false,
    val isMetered: Boolean = false,
    val dataSaver: Boolean = false,
    val ssid: String? = null,
    val carrier: String? = null,
    val simOperator: String? = null,
    /** "5G", "5G (NSA)", "4G", "4G+", "3G", "2G", "—" … */
    val radioLabel: String = "—",
    val radioRaw: String = "UNKNOWN",
    val roaming: Boolean = false,
    val linkDownKbps: Int = 0,
    val linkUpKbps: Int = 0,
    val interfaceName: String? = null,
    val ipAddresses: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val phonePermission: Boolean = false,
    val usageAccess: Boolean = false,
    val locationPermission: Boolean = false,
)

data class LiveState(
    val downBps: Double = 0.0,
    val upBps: Double = 0.0,
    val sessionDown: Long = 0,
    val sessionUp: Long = 0,
    val sessionMobileDown: Long = 0,
    val sessionMobileUp: Long = 0,
    val bootDown: Long = 0,
    val bootUp: Long = 0,
    val bootMobileDown: Long = 0,
    val bootMobileUp: Long = 0,
    val peakDownBps: Double = 0.0,
    val peakUpBps: Double = 0.0,
    val sessionElapsedMs: Long = 0,
    val historyDown: List<Double> = emptyList(),
    val historyUp: List<Double> = emptyList(),
    val network: NetworkState = NetworkState(),
    val battery: BatteryState = BatteryState(),
) {
    val totalBps: Double get() = downBps + upBps
    val sessionTotal: Long get() = sessionDown + sessionUp
    val sessionWifiDown: Long get() = (sessionDown - sessionMobileDown).coerceAtLeast(0)
    val sessionWifiUp: Long get() = (sessionUp - sessionMobileUp).coerceAtLeast(0)
    val bootTotal: Long get() = bootDown + bootUp
    val bootWifiDown: Long get() = (bootDown - bootMobileDown).coerceAtLeast(0)
    val bootWifiUp: Long get() = (bootUp - bootMobileUp).coerceAtLeast(0)
    val avgDownBps: Double
        get() = if (sessionElapsedMs > 0) sessionDown * 8_000.0 / sessionElapsedMs else 0.0
    val avgUpBps: Double
        get() = if (sessionElapsedMs > 0) sessionUp * 8_000.0 / sessionElapsedMs else 0.0
}

/** TelephonyDisplayInfo override type, updated by a callback in MainActivity.
 *  Values: 0=NONE, 1=NR_NSA, 2=NR_NSA_MMWAVE, 3=LTE_CA, 4=LTE_ADVANCED_PRO, 5=NR_ADVANCED */
object RadioState {
    @Volatile var overrideType: Int = 0
}

// ---------------------------------------------------------------------------
// Permissions
// ---------------------------------------------------------------------------

fun hasPermission(context: Context, permission: String): Boolean =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

fun hasUsageAccess(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        )
    } else {
        @Suppress("DEPRECATION")
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
        )
    }
    return mode == AppOpsManager.MODE_ALLOWED
}

// ---------------------------------------------------------------------------
// Live sampling (1 s)
// ---------------------------------------------------------------------------

class LiveSampler(private val context: Context) {
    private var prevRx = -1L
    private var prevTx = -1L
    private var prevMobileRx = -1L
    private var prevMobileTx = -1L
    private var prevTimeMs = 0L
    private var sessionStartMs = SystemClock.elapsedRealtime()

    private var sessionDown = 0L
    private var sessionUp = 0L
    private var sessionMobileDown = 0L
    private var sessionMobileUp = 0L
    private var peakDown = 0.0
    private var peakUp = 0.0
    private var smoothDown = 0.0
    private var smoothUp = 0.0
    private var firstSample = true

    private val historyDown = ArrayDeque<Double>()
    private val historyUp = ArrayDeque<Double>()

    private var tickCount = 0
    private var cachedNetwork = NetworkState()
    private var cachedBattery = BatteryState()

    fun resetSession() {
        sessionDown = 0; sessionUp = 0
        sessionMobileDown = 0; sessionMobileUp = 0
        peakDown = 0.0; peakUp = 0.0
        historyDown.clear(); historyUp.clear()
        sessionStartMs = SystemClock.elapsedRealtime()
        prevRx = -1L // re-baseline on next tick
    }

    /** Call every 1 s. Shows the true measured speed, no smoothing. */
    fun tick(): LiveState {
        val now = SystemClock.elapsedRealtime()
        val (rx, tx) = readTotals()
        val mobileRx = TrafficStats.getMobileRxBytes().coerceAtLeast(0)
        val mobileTx = TrafficStats.getMobileTxBytes().coerceAtLeast(0)

        if (prevRx >= 0 && rx >= prevRx && tx >= prevTx) {
            val dtMs = (now - prevTimeMs).coerceAtLeast(1)
            val dRx = rx - prevRx
            val dTx = tx - prevTx
            val dMobileRx = (mobileRx - prevMobileRx).coerceIn(0, dRx)
            val dMobileTx = (mobileTx - prevMobileTx).coerceIn(0, dTx)

            sessionDown += dRx
            sessionUp += dTx
            sessionMobileDown += dMobileRx
            sessionMobileUp += dMobileTx

            // After a long pause (app in background) the delta is an average
            // over the whole gap, not a current speed: show 0 and re-baseline.
            val rawDown = if (dtMs > 2_000) 0.0 else dRx * 8_000.0 / dtMs
            val rawUp = if (dtMs > 2_000) 0.0 else dTx * 8_000.0 / dtMs
            // True measured speed for this 1 s interval, unsmoothed.
            smoothDown = rawDown
            smoothUp = rawUp
            firstSample = false
            if (smoothDown > peakDown) peakDown = smoothDown
            if (smoothUp > peakUp) peakUp = smoothUp
        }
        prevRx = rx; prevTx = tx
        prevMobileRx = mobileRx; prevMobileTx = mobileTx
        prevTimeMs = now

        historyDown.addLast(smoothDown)
        historyUp.addLast(smoothUp)
        while (historyDown.size > 60) { historyDown.removeFirst(); historyUp.removeFirst() }

        if (true) {
            cachedNetwork = readNetworkState(context)
            cachedBattery = readBatteryState(context)
        }
        tickCount++

        return LiveState(
            downBps = smoothDown,
            upBps = smoothUp,
            sessionDown = sessionDown,
            sessionUp = sessionUp,
            sessionMobileDown = sessionMobileDown,
            sessionMobileUp = sessionMobileUp,
            bootDown = rx,
            bootUp = tx,
            bootMobileDown = mobileRx,
            bootMobileUp = mobileTx,
            peakDownBps = peakDown,
            peakUpBps = peakUp,
            sessionElapsedMs = now - sessionStartMs,
            historyDown = historyDown.toList(),
            historyUp = historyUp.toList(),
            network = cachedNetwork,
            battery = cachedBattery,
        )
    }

    private fun readTotals(): Pair<Long, Long> {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        if (rx != TrafficStats.UNSUPPORTED.toLong() && tx != TrafficStats.UNSUPPORTED.toLong()) {
            return rx.coerceAtLeast(0) to tx.coerceAtLeast(0)
        }
        // Fallback: sum /proc/net/dev (excluding loopback).
        return try {
            var totalRx = 0L
            var totalTx = 0L
            File("/proc/net/dev").forEachLine { line ->
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size >= 10 && parts[0].endsWith(":") && !parts[0].startsWith("lo")) {
                    totalRx += parts[1].toLongOrNull() ?: 0
                    totalTx += parts[9].toLongOrNull() ?: 0
                }
            }
            totalRx to totalTx
        } catch (e: Exception) {
            0L to 0L
        }
    }
}

// ---------------------------------------------------------------------------
// Network / battery snapshots
// ---------------------------------------------------------------------------

fun readNetworkState(context: Context): NetworkState {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    val phonePerm = hasPermission(context, Manifest.permission.READ_PHONE_STATE)
    val locationPerm = hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ||
        (Build.VERSION.SDK_INT >= 33 &&
            hasPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES))

    val network = cm.activeNetwork
    val caps = network?.let { cm.getNetworkCapabilities(it) }
    val link = network?.let { cm.getLinkProperties(it) }

    val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    val isMobile = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    val isEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    val typeLabel = when {
        caps == null -> "オフライン"
        isWifi -> "Wi-Fi"
        isMobile -> "モバイル"
        isEthernet -> "有線LAN"
        isVpn -> "VPN"
        else -> "その他"
    }

    var ssid: String? = null
    if (isWifi) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val info = caps?.transportInfo as? WifiInfo
            ssid = info?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        }
        if (ssid == null) {
            try {
                @Suppress("DEPRECATION")
                val wm = context.applicationContext
                    .getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                ssid = wm.connectionInfo?.ssid?.trim('"')
                    ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            } catch (e: Exception) { /* redacted without location permission */ }
        }
    }

    // Radio generation (4G / 5G …)
    var radioRaw = "UNKNOWN"
    var radioLabel = "—"
    if (phonePerm) {
        try {
            @Suppress("DEPRECATION")
            val type = tm.dataNetworkType
            radioRaw = networkTypeName(type)
            // TelephonyDisplayInfo override types:
            // 1 = LTE_CA, 2 = LTE_ADVANCED_PRO (both "4G+"),
            // 3 = NR_NSA, 4 = NR_ADVANCED, 5 = NR_NSA_MMWAVE (all 5G).
            radioLabel = when {
                type == TelephonyManager.NETWORK_TYPE_NR -> "5G"
                RadioState.overrideType in 3..5 -> "5G (NSA)"
                RadioState.overrideType in 1..2 -> "4G+"
                else -> radioGeneration(type)
            }
        } catch (e: SecurityException) {
            radioLabel = "要許可"
        }
    } else {
        radioLabel = "要許可"
    }

    val roaming = try {
        @Suppress("DEPRECATION") tm.isNetworkRoaming
    } catch (e: Exception) { false }

    return NetworkState(
        connected = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        typeLabel = typeLabel,
        isWifi = isWifi,
        isMobile = isMobile,
        isVpn = isVpn,
        isMetered = cm.isActiveNetworkMetered,
        dataSaver = cm.restrictBackgroundStatus ==
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
        ssid = ssid,
        carrier = tm.networkOperatorName?.takeIf { it.isNotBlank() },
        simOperator = tm.simOperatorName?.takeIf { it.isNotBlank() },
        radioLabel = radioLabel,
        radioRaw = radioRaw,
        roaming = roaming,
        linkDownKbps = caps?.linkDownstreamBandwidthKbps ?: 0,
        linkUpKbps = caps?.linkUpstreamBandwidthKbps ?: 0,
        interfaceName = link?.interfaceName,
        ipAddresses = link?.linkAddresses?.mapNotNull { it.address?.hostAddress } ?: emptyList(),
        dnsServers = link?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList(),
        phonePermission = phonePerm,
        usageAccess = hasUsageAccess(context),
        locationPermission = locationPerm,
    )
}

private fun radioGeneration(type: Int): String = when (type) {
    TelephonyManager.NETWORK_TYPE_NR -> "5G"
    TelephonyManager.NETWORK_TYPE_LTE -> "4G"
    TelephonyManager.NETWORK_TYPE_HSPAP,
    TelephonyManager.NETWORK_TYPE_HSPA,
    TelephonyManager.NETWORK_TYPE_HSUPA,
    TelephonyManager.NETWORK_TYPE_HSDPA,
    TelephonyManager.NETWORK_TYPE_UMTS,
    TelephonyManager.NETWORK_TYPE_EVDO_0,
    TelephonyManager.NETWORK_TYPE_EVDO_A,
    TelephonyManager.NETWORK_TYPE_EVDO_B,
    TelephonyManager.NETWORK_TYPE_EHRPD,
    TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
    TelephonyManager.NETWORK_TYPE_EDGE,
    TelephonyManager.NETWORK_TYPE_GPRS,
    TelephonyManager.NETWORK_TYPE_CDMA,
    TelephonyManager.NETWORK_TYPE_1xRTT,
    TelephonyManager.NETWORK_TYPE_IDEN,
    TelephonyManager.NETWORK_TYPE_GSM -> "2G"
    TelephonyManager.NETWORK_TYPE_IWLAN -> "Wi-Fi通話"
    else -> "—"
}

private fun networkTypeName(type: Int): String = when (type) {
    TelephonyManager.NETWORK_TYPE_NR -> "NR (5G)"
    TelephonyManager.NETWORK_TYPE_LTE -> "LTE (4G)"
    TelephonyManager.NETWORK_TYPE_HSPAP -> "HSPA+"
    TelephonyManager.NETWORK_TYPE_HSPA -> "HSPA"
    TelephonyManager.NETWORK_TYPE_UMTS -> "UMTS"
    TelephonyManager.NETWORK_TYPE_EDGE -> "EDGE"
    TelephonyManager.NETWORK_TYPE_GPRS -> "GPRS"
    TelephonyManager.NETWORK_TYPE_IWLAN -> "IWLAN"
    TelephonyManager.NETWORK_TYPE_UNKNOWN -> "UNKNOWN"
    else -> "TYPE_$type"
}

fun readBatteryState(context: Context): BatteryState {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val percent = when {
        level >= 0 && scale > 0 -> level * 100 / scale
        else -> bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            .takeIf { it in 0..100 } ?: -1
    }
    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        ?: Int.MIN_VALUE
    val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
    val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
    val currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)

    return BatteryState(
        percent = percent,
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL,
        statusLabel = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "充電中"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "放電中"
            BatteryManager.BATTERY_STATUS_FULL -> "満充電"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "充電停止"
            else -> "不明"
        },
        pluggedLabel = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC電源"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB電源"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "ワイヤレス充電"
            else -> "バッテリー"
        },
        temperatureC = if (tempTenths != Int.MIN_VALUE) tempTenths / 10f else null,
        voltageV = if (voltageMv > 0) voltageMv / 1000f else null,
        currentMa = if (currentUa != Int.MIN_VALUE && currentUa != 0) currentUa / 1000 else null,
        healthLabel = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "良好"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "過熱"
            BatteryManager.BATTERY_HEALTH_DEAD -> "劣化"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "過電圧"
            BatteryManager.BATTERY_HEALTH_COLD -> "低温"
            else -> "不明"
        },
    )
}

// ---------------------------------------------------------------------------
// Per-app usage history (NetworkStatsManager)
// ---------------------------------------------------------------------------

private class MutableUsage {
    var wifiRx = 0L; var wifiTx = 0L; var mobileRx = 0L; var mobileTx = 0L
}

/**
 * Aggregates Wi-Fi + mobile usage per UID for [startMs, endMs].
 * Requires Usage Access; throws SecurityException without it.
 * Note: Android only keeps a limited history, so long periods return
 * whatever the device still has.
 */
fun queryAppUsage(context: Context, startMs: Long, endMs: Long): List<AppUsage> {
    val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
    val byUid = HashMap<Int, MutableUsage>()

    fun collect(networkType: Int, isWifi: Boolean) {
        @Suppress("DEPRECATION")
        val stats = nsm.querySummary(networkType, null, startMs, endMs)
        val bucket = NetworkStats.Bucket()
        while (stats.hasNextBucket()) {
            stats.getNextBucket(bucket)
            val entry = byUid.getOrPut(bucket.uid) { MutableUsage() }
            if (isWifi) {
                entry.wifiRx += bucket.rxBytes
                entry.wifiTx += bucket.txBytes
            } else {
                entry.mobileRx += bucket.rxBytes
                entry.mobileTx += bucket.txBytes
            }
        }
        stats.close()
    }

    @Suppress("DEPRECATION")
    collect(ConnectivityManager.TYPE_WIFI, isWifi = true)
    @Suppress("DEPRECATION")
    collect(ConnectivityManager.TYPE_MOBILE, isWifi = false)

    val pm = context.packageManager
    return byUid.entries
        .map { (uid, u) -> resolveApp(context, pm, uid, u) }
        .filter { it.total > 0 }
        .sortedByDescending { it.total }
}

/** Total device usage (Wi-Fi + mobile) since local midnight, or null. */
fun queryTodayTotal(context: Context): Pair<Long, Long>? {
    if (!hasUsageAccess(context)) return null
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
    var wifi = 0L
    var mobile = 0L
    try {
        @Suppress("DEPRECATION")
        nsm.querySummaryForDevice(
            ConnectivityManager.TYPE_WIFI, null, cal.timeInMillis, System.currentTimeMillis()
        )?.let { wifi = it.rxBytes + it.txBytes }
        @Suppress("DEPRECATION")
        nsm.querySummaryForDevice(
            ConnectivityManager.TYPE_MOBILE, null, cal.timeInMillis, System.currentTimeMillis()
        )?.let { mobile = it.rxBytes + it.txBytes }
    } catch (e: Exception) {
        return null
    }
    return wifi to mobile
}

private fun resolveApp(
    context: Context,
    pm: PackageManager,
    uid: Int,
    u: MutableUsage,
): AppUsage {
    val specialLabel = when (uid) {
        NetworkStats.Bucket.UID_REMOVED -> "削除済みアプリ"
        NetworkStats.Bucket.UID_TETHERING -> "テザリング"
        0 -> "カーネル / ルート"
        1000 -> "Android OS"
        else -> null
    }
    val packages = try {
        pm.getPackagesForUid(uid)?.toList() ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }
    val pkg = packages.firstOrNull()
    var label = specialLabel
    var isSystem = uid < 10000
    if (pkg != null) {
        try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION") pm.getApplicationInfo(pkg, 0)
            }
            if (label == null) label = pm.getApplicationLabel(info).toString()
            isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 || uid < 10000
        } catch (e: Exception) {
            if (label == null) label = pkg
        }
    }
    if (label == null) label = if (packages.size > 1) "共有UID $uid" else "UID $uid"
    return AppUsage(
        uid = uid,
        label = label,
        packageName = pkg,
        isSystem = isSystem,
        wifiRx = u.wifiRx, wifiTx = u.wifiTx,
        mobileRx = u.mobileRx, mobileTx = u.mobileTx,
    )
}

// ---------------------------------------------------------------------------
// Period buckets (for the tappable bar chart)
// ---------------------------------------------------------------------------

data class PeriodBucket(
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val wifi: Long,
    val mobile: Long,
) {
    val total: Long get() = wifi + mobile
}

/** Splits the period into bars: 1日=24時間, 1週間=7日, 1ヶ月=15×2日,
 *  6ヶ月=26週, 1年=12ヶ月. Totals come from querySummaryForDevice. */
fun queryPeriodBuckets(context: Context, period: Period): List<PeriodBucket> {
    val now = System.currentTimeMillis()
    val start = period.startTime(now)
    val count = when (period) {
        Period.DAY -> 24
        Period.WEEK -> 7
        Period.MONTH -> 15
        Period.HALF_YEAR -> 26
        Period.YEAR -> 12
    }
    val span = (now - start).coerceAtLeast(1)
    val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager

    fun deviceTotal(networkType: Int, from: Long, to: Long): Long = try {
        @Suppress("DEPRECATION")
        nsm.querySummaryForDevice(networkType, null, from, to)
            ?.let { it.rxBytes + it.txBytes } ?: 0L
    } catch (e: Exception) {
        0L
    }

    return (0 until count).map { i ->
        val from = start + span * i / count
        val to = if (i == count - 1) now else start + span * (i + 1) / count
        val cal = Calendar.getInstance().apply { timeInMillis = from }
        val label = when (period) {
            Period.DAY -> "${cal.get(Calendar.HOUR_OF_DAY)}時"
            Period.YEAR -> "${cal.get(Calendar.MONTH) + 1}月"
            else -> "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)}"
        }
        @Suppress("DEPRECATION")
        val wifi = deviceTotal(ConnectivityManager.TYPE_WIFI, from, to)
        @Suppress("DEPRECATION")
        val mobile = deviceTotal(ConnectivityManager.TYPE_MOBILE, from, to)
        PeriodBucket(label, from, to, wifi, mobile)
    }
}

// ---------------------------------------------------------------------------
// Per-app real-time usage
// ---------------------------------------------------------------------------

data class RealtimeAppUsage(
    val uid: Int,
    val label: String,
    val packageName: String?,
    val isSystem: Boolean,
    val downBps: Double,
    val upBps: Double,
) {
    val totalBps: Double get() = downBps + upBps
}

/**
 * Estimates each app's current speed. Prefers TrafficStats per-UID counters
 * (1 s sampling); on devices where those are unsupported for other apps it
 * falls back to diffing NetworkStats totals over a recent window.
 */
object SamplerDiag {
    var method by mutableStateOf("未計測")
}

class RealtimeAppSampler(private val context: Context) {
    private var prevUidCounters: Map<Int, Pair<Long, Long>> = emptyMap()
    private var prevUidTotals: Map<Int, Pair<Long, Long>> = emptyMap()
    private var prevTimeMs: Long = 0
    private var uidCountersSupported: Boolean? = null
    private val smoothed = HashMap<Int, Pair<Double, Double>>()

    fun sample(apps: List<AppUsage>): List<RealtimeAppUsage> {
        if (apps.isEmpty()) return emptyList()
        val now = SystemClock.elapsedRealtime()
        val dtSec = if (prevTimeMs > 0) (now - prevTimeMs) / 1000.0 else 0.0

        val counters = HashMap<Int, Pair<Long, Long>>()
        var supportedOthers = 0
        for (app in apps) {
            @Suppress("DEPRECATION")
            val rx = TrafficStats.getUidRxBytes(app.uid)
            @Suppress("DEPRECATION")
            val tx = TrafficStats.getUidTxBytes(app.uid)
            if (rx >= 0 && tx >= 0) {
                counters[app.uid] = rx to tx
                if (app.uid != Process.myUid() && rx + tx > 0) supportedOthers++
            }
        }
        if (uidCountersSupported == null && apps.size > 1) {
            uidCountersSupported = supportedOthers > 0
        }

        val raw = HashMap<Int, Pair<Double, Double>>()
        // Shizuku kernel counters first: TrafficStats per-UID values are
        // zero/stale for other apps on modern Android.
        val viaKernel = ShizukuHelper.permissionGranted &&
            sampleKernelCounters(apps, dtSec, raw)
        val viaDumpsys = !viaKernel && ShizukuHelper.permissionGranted &&
            sampleDumpsysCounters(apps, dtSec, raw)
        val viaShizuku = viaKernel || viaDumpsys
        SamplerDiag.method = when {
            viaKernel -> "Shizuku・カーネルカウンタ"
            viaDumpsys -> "Shizuku・netstats"
            uidCountersSupported == true -> "TrafficStats"
            else -> "使用量統計（遅延あり）"
        }
        if (!viaShizuku && uidCountersSupported == true) {
            if (dtSec > 0) {
                for ((uid, cur) in counters) {
                    val prev = prevUidCounters[uid] ?: continue
                    val down = (cur.first - prev.first).coerceAtLeast(0) * 8.0 / dtSec
                    val up = (cur.second - prev.second).coerceAtLeast(0) * 8.0 / dtSec
                    raw[uid] = down to up
                }
            }
            prevUidCounters = counters
        } else if (!viaShizuku) {
            // Fallback: diff NetworkStats totals for the last minute.
            val totals = queryUidTotals(
                context,
                System.currentTimeMillis() - 60_000,
                System.currentTimeMillis(),
            )
            if (dtSec > 0 && prevUidTotals.isNotEmpty()) {
                for ((uid, cur) in totals) {
                    val prev = prevUidTotals[uid] ?: continue
                    val down = (cur.first - prev.first).coerceAtLeast(0) * 8.0 / dtSec
                    val up = (cur.second - prev.second).coerceAtLeast(0) * 8.0 / dtSec
                    raw[uid] = down to up
                }
            }
            prevUidTotals = totals
        }
        prevTimeMs = now

        // No smoothing: the raw 1-second counter difference.
        return apps.map { app ->
            val (down, up) = raw[app.uid] ?: (0.0 to 0.0)
            RealtimeAppUsage(app.uid, app.label, app.packageName, app.isSystem, down, up)
        }.filter { it.totalBps >= 100.0 }
            .sortedByDescending { it.totalBps }
            .take(8)
    }

    private var prevKernelCounters: Map<Int, Pair<Long, Long>> = emptyMap()

    /**
     * Reads /proc/net/xt_qtaguid/stats through Shizuku (shell UID can read
     * it; apps cannot). Columns: idx iface acct_tag uid_tag cnt_set
     * rx_bytes rx_packets tx_bytes tx_packets ...
     * Returns false when the file is unavailable (eBPF-only devices).
     */
    private fun sampleKernelCounters(
        apps: List<AppUsage>,
        dtSec: Double,
        raw: HashMap<Int, Pair<Double, Double>>,
    ): Boolean {
        val out = ShizukuHelper.runShellOutput("cat /proc/net/xt_qtaguid/stats")
            ?: return false
        if (out.isBlank()) return false
        val wanted = apps.map { it.uid }.toSet()
        val totals = HashMap<Int, Pair<Long, Long>>()
        for (line in out.lineSequence()) {
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size < 9) continue
            val uid = cols[3].toIntOrNull() ?: continue
            if (uid !in wanted) continue
            val rx = cols[5].toLongOrNull() ?: continue
            val tx = cols[7].toLongOrNull() ?: continue
            val prev = totals[uid] ?: (0L to 0L)
            totals[uid] = (prev.first + rx) to (prev.second + tx)
        }
        if (totals.isEmpty()) return false
        if (dtSec > 0) {
            for ((uid, cur) in totals) {
                val prev = prevKernelCounters[uid] ?: continue
                val down = (cur.first - prev.first).coerceAtLeast(0) * 8.0 / dtSec
                val up = (cur.second - prev.second).coerceAtLeast(0) * 8.0 / dtSec
                raw[uid] = down to up
            }
        }
        prevKernelCounters = totals
        return true
    }

    private var prevDumpsysCounters: Map<Int, Pair<Long, Long>> = emptyMap()

    /**
     * Parses `dumpsys netstats detail` through Shizuku. Lines carry
     * uid=..., rxBytes=..., txBytes=... per bucket; summing per UID and
     * diffing each second gives per-app realtime speeds on eBPF devices
     * where xt_qtaguid no longer exists.
     */
    private fun sampleDumpsysCounters(
        apps: List<AppUsage>,
        dtSec: Double,
        raw: HashMap<Int, Pair<Double, Double>>,
    ): Boolean {
        val out = ShizukuHelper.runShellOutput("dumpsys netstats detail")
            ?: return false
        if (out.isBlank()) return false
        val wanted = apps.map { it.uid }.toSet()
        val totals = HashMap<Int, Pair<Long, Long>>()
        val uidRe = Regex("uid=(\\d+)")
        val rxRe = Regex("rxBytes=(\\d+)")
        val txRe = Regex("txBytes=(\\d+)")
        val setRe = Regex("set=(\\w+)")
        val tagRe = Regex("tag=(0x[0-9a-fA-F]+)")
        val startRe = Regex("bucketStart=(\\d+)")
        var currentUid: Int? = null
        var currentKey = ""
        // Keep only the newest bucket per uid+set+tag to avoid double
        // counting history buckets.
        val latest = HashMap<String, Triple<Long, Long, Long>>()
        for (line in out.lineSequence()) {
            uidRe.find(line)?.let {
                currentUid = it.groupValues[1].toIntOrNull()
                currentKey = "${currentUid}|${setRe.find(line)?.groupValues?.get(1)}|" +
                    "${tagRe.find(line)?.groupValues?.get(1)}"
            }
            val uid = currentUid ?: continue
            if (uid !in wanted) continue
            val rx = rxRe.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: continue
            val tx = txRe.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val start = startRe.find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val existing = latest[currentKey]
            if (existing == null || start >= existing.first) {
                latest[currentKey] = Triple(start, rx, tx)
            }
        }
        for ((key, value) in latest) {
            val uid = key.substringBefore("|").toIntOrNull() ?: continue
            val prev = totals[uid] ?: (0L to 0L)
            totals[uid] = (prev.first + value.second) to (prev.second + value.third)
        }
        if (totals.isEmpty()) return false
        if (dtSec > 0) {
            for ((uid, cur) in totals) {
                val prev = prevDumpsysCounters[uid] ?: continue
                val down = (cur.first - prev.first).coerceAtLeast(0) * 8.0 / dtSec
                val up = (cur.second - prev.second).coerceAtLeast(0) * 8.0 / dtSec
                raw[uid] = down to up
            }
        }
        prevDumpsysCounters = totals
        return true
    }

    private fun queryUidTotals(
        context: Context,
        startMs: Long,
        endMs: Long,
    ): Map<Int, Pair<Long, Long>> {
        val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val byUid = HashMap<Int, Pair<Long, Long>>()
        for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            try {
                @Suppress("DEPRECATION")
                val stats = nsm.querySummary(type, null, startMs, endMs)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val prev = byUid[bucket.uid] ?: (0L to 0L)
                    byUid[bucket.uid] =
                        (prev.first + bucket.rxBytes) to (prev.second + bucket.txBytes)
                }
                stats.close()
            } catch (e: Exception) {
                // Usage access revoked mid-flight; treat as no data.
            }
        }
        return byUid
    }
}

/** Per-app version of [queryPeriodBuckets] for the app detail page. */
fun queryAppBuckets(context: Context, uid: Int, period: Period): List<PeriodBucket> {
    val now = System.currentTimeMillis()
    val start = period.startTime(now)
    val count = when (period) {
        Period.DAY -> 24
        Period.WEEK -> 7
        Period.MONTH -> 15
        Period.HALF_YEAR -> 26
        Period.YEAR -> 12
    }
    val span = (now - start).coerceAtLeast(1)
    val nsm = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager

    fun uidTotal(networkType: Int, from: Long, to: Long): Long {
        var total = 0L
        try {
            @Suppress("DEPRECATION")
            val stats = nsm.querySummary(networkType, null, from, to)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                if (bucket.uid == uid) total += bucket.rxBytes + bucket.txBytes
            }
            stats.close()
        } catch (e: Exception) {
            // No usage access; chart stays at zero.
        }
        return total
    }

    return (0 until count).map { i ->
        val from = start + span * i / count
        val to = if (i == count - 1) now else start + span * (i + 1) / count
        val cal = Calendar.getInstance().apply { timeInMillis = from }
        val label = when (period) {
            Period.DAY -> "${cal.get(Calendar.HOUR_OF_DAY)}時"
            Period.YEAR -> "${cal.get(Calendar.MONTH) + 1}月"
            else -> "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)}"
        }
        @Suppress("DEPRECATION")
        val wifi = uidTotal(ConnectivityManager.TYPE_WIFI, from, to)
        @Suppress("DEPRECATION")
        val mobile = uidTotal(ConnectivityManager.TYPE_MOBILE, from, to)
        PeriodBucket(label, from, to, wifi, mobile)
    }
}
