package dev.netting.muse

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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

/** Live-speed hero, at the very top of the main screen. */
fun LazyListScope.heroItems(
    state: LiveState,
    onResetSession: () -> Unit,
) {
    item { HeroCard(state, onResetSession) }
}

/** Connection / mobile radio / session card, below the per-app section. */
fun LazyListScope.connectionItems(
    state: LiveState,
    onRequestPhonePermission: () -> Unit,
) {
    val net = state.network

        item {
            // Connection, mobile radio and session total in one card.
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("接続", Modifier.weight(1f))
                        GlassChip(
                            if (net.isMobile) "${net.typeLabel} ${net.radioLabel}" else net.typeLabel,
                            icon = if (net.isWifi) Icons.Filled.Wifi else Icons.Filled.SignalCellularAlt,
                            accent = Glass.Wifi,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    InfoRow(
                        "接続種別",
                        net.typeLabel + when {
                            net.isWifi -> "（${net.ssid ?: "SSID不明"}）"
                            net.isMobile -> "（${net.carrier ?: "モバイル回線"}）"
                            else -> if (net.connected) "" else "（未接続）"
                        }
                    )
                    if (net.linkDownKbps > 0) {
                        InfoRow("リンク速度 ↓", formatBps(net.linkDownKbps * 1000.0))
                    }
                    InfoRow(
                        "モバイル回線",
                        "${net.radioLabel}（${net.radioRaw}）" +
                            (net.carrier ?: net.simOperator)?.let { " ・ $it" }.orEmpty() +
                            if (net.roaming) " ・ ローミング中" else ""
                    )
                    InfoRow("セッション累計", formatBytes(state.sessionTotal))
                    InfoRow(
                        "　受信 ↓ / 送信 ↑",
                        "${formatBytes(state.sessionDown)} / ${formatBytes(state.sessionUp)}"
                    )
                }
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

}

/** Compact cumulative totals, kept small at the bottom of the main screen. */
fun LazyListScope.cumulativeItems(
    state: LiveState,
    todayState: TodayUsageState,
    onOpenUsageAccess: () -> Unit,
) {
    val net = state.network
    val today = todayState.today
    item {
        GlassCard(
            Modifier.fillMaxWidth(),
            radius = 24.dp,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "累計使用量",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    if (net.usageAccess) {
                        IconButton(
                            onClick = { todayState.refreshKey++ },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "今日の使用量を更新",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    CompactTotal("セッション", formatBytes(state.sessionTotal), Modifier.weight(1f))
                    CompactTotal("端末起動後", formatBytes(state.bootTotal), Modifier.weight(1f))
                    CompactTotal(
                        "今日",
                        if (today != null) formatBytes(today!!.first + today!!.second) else "—",
                        Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                SplitBar(
                    wifi = state.bootWifiDown + state.bootWifiUp,
                    mobile = state.bootMobileDown + state.bootMobileUp,
                )
                if (today == null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "今日の使用量には使用状況へのアクセスが必要です。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenUsageAccess) { Text("開く") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactTotal(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

fun LazyListScope.connectionChipsItem(state: LiveState) {
    val net = state.network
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
    // Tween the displayed numbers so 0.5 s samples glide instead of jumping.
    val animatedTotal by animateFloatAsState(
        targetValue = state.totalBps.toFloat(),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "total-bps",
    )
    val animatedDown by animateFloatAsState(
        targetValue = state.downBps.toFloat(),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "down-bps",
    )
    val animatedUp by animateFloatAsState(
        targetValue = state.upBps.toFloat(),
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "up-bps",
    )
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
                formatBps(animatedTotal.toDouble()),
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
                    formatBps(animatedDown.toDouble()), Glass.Down,
                )
                SpeedPill(
                    Modifier.weight(1f), Icons.Filled.ArrowUpward, "送信",
                    formatBps(animatedUp.toDouble()), Glass.Up,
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
    // Animate the scale so the chart rescales smoothly instead of snapping.
    val animatedMax by animateFloatAsState(
        targetValue = (maxOf(down.maxOrNull() ?: 0.0, up.maxOrNull() ?: 0.0, 1_000.0) * 1.15).toFloat(),
        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing),
        label = "chart-max",
    )
    Canvas(modifier) {
        val maxValue = animatedMax.toDouble().coerceAtLeast(1.0)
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
                // Smooth curve through midpoints for a liquid feel.
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val cur = pts[i]
                    val midX = (prev.x + cur.x) / 2f
                    val midY = (prev.y + cur.y) / 2f
                    quadraticBezierTo(prev.x, prev.y, midX, midY)
                }
                lineTo(pts.last().x, pts.last().y)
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
