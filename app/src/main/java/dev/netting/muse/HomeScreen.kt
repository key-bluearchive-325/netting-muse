package dev.netting.muse

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Today's totals, refreshed when Usage Access flips or on demand. */
class TodayUsageState {
    var today by mutableStateOf<Pair<Long, Long>?>(null)
    var refreshKey by mutableIntStateOf(0)
}

@Composable
fun rememberTodayUsage(liveState: State<LiveState>): TodayUsageState {
    val context = LocalContext.current
    val state = remember { TodayUsageState() }
    val usageAccess by remember {
        androidx.compose.runtime.derivedStateOf { liveState.value.network.usageAccess }
    }
    LaunchedEffect(usageAccess, state.refreshKey) {
        state.today = if (usageAccess) {
            withContext(Dispatchers.IO) { queryTodayTotal(context) }
        } else null
    }
    return state
}

/** Everything except settings lives on one screen: live speed, connection,
 *  battery, cumulative totals, then the per-app list (see AppsScreen). */
fun LazyListScope.homeItems(
    state: LiveState,
    todayState: TodayUsageState,
    onResetSession: () -> Unit,
    onRequestPhonePermission: () -> Unit,
    onOpenUsageAccess: () -> Unit,
) {
    val net = state.network
    val battery = state.battery
    val today = todayState.today
        item { HeroCard(state, onResetSession) }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = if (net.isWifi) Icons.Filled.Wifi else Icons.Filled.WifiOff,
                    accent = Glass.Wifi,
                    label = "接続",
                    value = net.typeLabel,
                    sub = when {
                        net.isWifi -> net.ssid ?: "SSID不明"
                        net.isMobile -> net.carrier ?: "モバイル回線"
                        else -> if (net.connected) "接続中" else "未接続"
                    } + if (net.linkDownKbps > 0) "\nリンク ↓${formatBps(net.linkDownKbps * 1000.0)}" else "",
                )
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.SignalCellularAlt,
                    accent = Glass.Mobile,
                    label = "モバイル回線",
                    value = net.radioLabel,
                    sub = buildString {
                        append(net.carrier ?: net.simOperator ?: "キャリア不明")
                        append("\n").append(net.radioRaw)
                        if (net.roaming) append(" ・ ローミング中")
                    },
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = if (battery.charging) Icons.Filled.BatteryChargingFull
                    else Icons.Filled.BatteryFull,
                    accent = Glass.Mint,
                    label = "電池残量",
                    value = if (battery.percent >= 0) "${battery.percent}%" else "—",
                    sub = buildString {
                        append(battery.statusLabel)
                        battery.temperatureC?.let { append("\n%.1f℃".format(it)) }
                        battery.voltageV?.let { append(" ・ %.2fV".format(it)) }
                    },
                )
                StatCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.Refresh,
                    accent = Glass.Amber,
                    label = "セッション累計",
                    value = formatBytes(state.sessionTotal),
                    sub = "↓ ${formatBytes(state.sessionDown)}\n↑ ${formatBytes(state.sessionUp)}",
                )
            }
        }

        if (!net.phonePermission) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        SectionTitle("4G / 5G を判定するには")
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "回線種別（NR / LTE）の取得に電話権限が必要です。通話や電話番号にはアクセスしません。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onRequestPhonePermission,
                            shape = RoundedCornerShape(50),
                        ) { Text("電話権限を許可") }
                    }
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("累計使用量", Modifier.weight(1f))
                        if (net.usageAccess) {
                            IconButton(onClick = { todayState.refreshKey++ }) {
                                Icon(Icons.Filled.Refresh, contentDescription = "今日の使用量を更新")
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    InfoRow("このセッション", formatBytes(state.sessionTotal))
                    InfoRow(
                        "　Wi-Fi等 / モバイル",
                        "${formatBytes(state.sessionWifiDown + state.sessionWifiUp)} / " +
                            formatBytes(state.sessionMobileDown + state.sessionMobileUp)
                    )
                    InfoRow("端末起動後", formatBytes(state.bootTotal))
                    InfoRow("　受信 ↓ / 送信 ↑", "${formatBytes(state.bootDown)} / ${formatBytes(state.bootUp)}")
                    Spacer(Modifier.height(10.dp))
                    SplitBar(
                        wifi = state.bootWifiDown + state.bootWifiUp,
                        mobile = state.bootMobileDown + state.bootMobileUp,
                    )
                    Spacer(Modifier.height(14.dp))
                    if (today != null) {
                        val (wifiToday, mobileToday) = today!!
                        InfoRow("今日（0時から）", formatBytes(wifiToday + mobileToday))
                        SplitBar(wifi = wifiToday, mobile = mobileToday)
                    } else {
                        Text(
                            "今日の使用量とアプリ別集計には「使用状況へのアクセス」が必要です。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(10.dp))
                        FilledTonalButton(
                            onClick = onOpenUsageAccess,
                            shape = RoundedCornerShape(50),
                        ) { Text("使用状況へのアクセスを開く") }
                    }
                }
            }
        }

        item {
            val chips = buildList {
                if (net.isVpn) add("VPN接続中")
                if (net.isMetered) add("従量制ネットワーク")
                if (net.dataSaver) add("データセーバー有効")
                if (net.roaming) add("ローミング中")
            }
            if (chips.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    chips.forEach { GlassChip(it, accent = Glass.Amber) }
                }
            }
        }
}

@Composable
private fun HeroCard(state: LiveState, onResetSession: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), radius = 32.dp, contentPadding = PaddingValues(22.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "現在の通信速度",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                GlassChip("LIVE ・ 0.5秒更新", accent = Glass.Mint)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                formatBps(state.totalBps),
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 44.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpeedPill(
                    Modifier.weight(1f), Icons.Filled.ArrowDownward, "受信",
                    formatBps(state.downBps), Glass.Down,
                )
                SpeedPill(
                    Modifier.weight(1f), Icons.Filled.ArrowUpward, "送信",
                    formatBps(state.upBps), Glass.Up,
                )
            }
            Spacer(Modifier.height(16.dp))
            SpeedChart(state.historyDown, state.historyUp, Modifier.fillMaxWidth().height(84.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(
                    "直近60秒",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                LegendDot(Glass.Down, "受信")
                Spacer(Modifier.width(12.dp))
                LegendDot(Glass.Up, "送信")
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "ピーク ↓${formatBps(state.peakDownBps)} / ↑${formatBps(state.peakUpBps)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "平均 ↓${formatBps(state.avgDownBps)} / ↑${formatBps(state.avgUpBps)}" +
                            " ・ 経過 ${formatElapsed(state.sessionElapsedMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onResetSession) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("リセット")
                }
            }
        }
    }
}

@Composable
private fun SpeedPill(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    accent: Color,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.16f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(28.dp).background(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), accent)),
                CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, Modifier.size(16.dp), tint = Color(0xFF0A1E3C))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun StatCard(
    modifier: Modifier,
    icon: ImageVector,
    accent: Color,
    label: String,
    value: String,
    sub: String,
) {
    GlassCard(modifier, radius = 26.dp, contentPadding = PaddingValues(18.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(34.dp).background(
                        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), accent)),
                        CircleShape,
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, Modifier.size(19.dp), tint = Color(0xFF0A1E3C))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                value,
                style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
            )
        }
    }
}

@Composable
private fun SpeedChart(down: List<Double>, up: List<Double>, modifier: Modifier) {
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Canvas(modifier) {
        val maxValue = maxOf(
            down.maxOrNull() ?: 0.0,
            up.maxOrNull() ?: 0.0,
            1_000.0,
        ) * 1.15
        // Grid
        for (i in 0..3) {
            val y = size.height * i / 3f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        fun points(values: List<Double>): List<Offset> {
            if (values.isEmpty()) return emptyList()
            val stepX = size.width / 119f
            val startX = size.width - (values.size - 1) * stepX
            return values.mapIndexed { index, v ->
                Offset(
                    x = startX + index * stepX,
                    y = size.height - (v / maxValue).toFloat().coerceIn(0f, 1f) * size.height,
                )
            }
        }
        fun linePath(pts: List<Offset>): Path = Path().apply {
            if (pts.isNotEmpty()) {
                moveTo(pts.first().x, pts.first().y)
                pts.drop(1).forEach { lineTo(it.x, it.y) }
            }
        }
        val downPts = points(down)
        val upPts = points(up)
        if (downPts.size > 1) {
            val fill = linePath(downPts).apply {
                lineTo(downPts.last().x, size.height)
                lineTo(downPts.first().x, size.height)
                close()
            }
            drawPath(
                fill,
                Brush.verticalGradient(
                    listOf(Glass.Down.copy(alpha = 0.38f), Glass.Down.copy(alpha = 0.02f))
                ),
            )
            drawPath(
                linePath(downPts), Glass.Down,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        if (upPts.size > 1) {
            drawPath(
                linePath(upPts), Glass.Up,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        downPts.lastOrNull()?.let {
            drawCircle(Color.White, radius = 4.dp.toPx(), center = it)
            drawCircle(Glass.Down, radius = 2.5.dp.toPx(), center = it)
        }
    }
}
