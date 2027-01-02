package dev.netting.muse

import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Per-app usage state, hoisted so the list can share the main screen's
 *  single LazyColumn with the live-speed sections above it. */
class AppUsageState {
    var period by mutableStateOf(Period.DAY)
    var query by mutableStateOf("")
    var showSystem by mutableStateOf(true)
    var refreshKey by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var selected by mutableStateOf<AppUsage?>(null)
    val cache = mutableStateMapOf<Period, List<AppUsage>>()
    val bucketCache = mutableStateMapOf<Period, List<PeriodBucket>>()
    var selectedBucket by mutableStateOf<Int?>(null)
    /** uid -> current total bps, sampled once a second for the list rows. */
    var realtimeBps by mutableStateOf<Map<Int, Double>>(emptyMap())
}

@Composable
fun rememberAppUsageState(liveState: State<LiveState>): AppUsageState {
    val context = LocalContext.current
    val state = remember { AppUsageState() }
    // Only recompose when this actually flips, not on every 0.1 s sample.
    val usageAccess by remember {
        androidx.compose.runtime.derivedStateOf { liveState.value.network.usageAccess }
    }
    LaunchedEffect(state.period) { state.selectedBucket = null }
    LaunchedEffect(state.period, usageAccess, state.refreshKey) {
        if (!usageAccess) return@LaunchedEffect
        if (!state.bucketCache.containsKey(state.period)) {
            try {
                state.bucketCache[state.period] = withContext(Dispatchers.IO) {
                    queryPeriodBuckets(context, state.period)
                }
            } catch (e: Exception) { /* chart stays empty */ }
        }
        if (state.cache.containsKey(state.period)) return@LaunchedEffect
        state.loading = true
        state.error = null
        try {
            val result = withContext(Dispatchers.IO) {
                queryAppUsage(context, state.period.startTime(), System.currentTimeMillis())
            }
            state.cache[state.period] = result
        } catch (e: SecurityException) {
            state.error = "使用状況へのアクセスが許可されていません。"
        } catch (e: Exception) {
            state.error = "集計に失敗しました: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            state.loading = false
        }
    }
    // Auto-refresh the per-app totals every second.
    LaunchedEffect(usageAccess, state.period) {
        if (!usageAccess) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(1_000)
            tick++
            try {
                val result = withContext(Dispatchers.IO) {
                    queryAppUsage(
                        context, state.period.startTime(), System.currentTimeMillis()
                    )
                }
                state.cache[state.period] = result
                if (tick % 15 == 0) {
                    state.bucketCache[state.period] = withContext(Dispatchers.IO) {
                        queryPeriodBuckets(context, state.period)
                    }
                }
            } catch (e: Exception) { /* keep previous values */ }
        }
    }
    val sampler = remember { RealtimeAppSampler(context.applicationContext) }
    LaunchedEffect(usageAccess, state.period) {
        if (!usageAccess) {
            state.realtimeBps = emptyMap()
            return@LaunchedEffect
        }
        while (true) {
            val apps = state.cache[state.period] ?: emptyList()
            if (apps.isNotEmpty()) {
                val rows = withContext(Dispatchers.IO) { sampler.sample(apps) }
                state.realtimeBps = rows.associate { it.uid to it.totalBps }
            }
            delay(1_000)
        }
    }
    return state
}

@OptIn(ExperimentalMaterial3Api::class)
fun LazyListScope.appUsageItems(
    state: AppUsageState,
    usageAccess: Boolean,
    shizukuMessage: String?,
    onOpenUsageAccess: () -> Unit,
    onRequestShizuku: () -> Unit,
    onGrantWithShizuku: () -> Unit,
) {
    val period = state.period
    val query = state.query
    val showSystem = state.showSystem
    val loading = state.loading
    val error = state.error
    val allApps = state.cache[period] ?: emptyList()
    val totalAll = allApps.sumOf { it.total }
    val filtered = allApps.filter { app ->
        (showSystem || !app.isSystem) &&
            (query.isBlank() ||
                app.label.contains(query, ignoreCase = true) ||
                (app.packageName?.contains(query, ignoreCase = true) == true))
    }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "アプリ別使用量",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        "Wi-Fi + モバイル合計・使用量順",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = {
                    state.cache.remove(period)
                    state.bucketCache.remove(period)
                    state.refreshKey++
                }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "再集計")
                }
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Period.entries.forEachIndexed { index, p ->
                    SegmentedButton(
                        selected = period == p,
                        onClick = { state.period = p },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index, count = Period.entries.size
                        ),
                        label = { Text(p.label, maxLines = 1) },
                    )
                }
            }
        }

        if (!usageAccess) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        SectionTitle("使用状況へのアクセスが必要です")
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "アプリごとの通信量はAndroidの使用状況統計から取得します。" +
                                "設定でNettingを許可してください。データは端末内でのみ使います。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onOpenUsageAccess,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("設定を開いて許可する") }
                        Spacer(Modifier.height(8.dp))
                        if (ShizukuHelper.binderAlive) {
                            if (ShizukuHelper.permissionGranted) {
                                TextButton(
                                    onClick = onGrantWithShizuku,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Shizukuで権限を付与する") }
                            } else {
                                TextButton(
                                    onClick = onRequestShizuku,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Shizukuの許可をリクエスト") }
                            }
                        } else {
                            Text(
                                "Shizukuが起動していれば、そちらから付与することもできます（任意）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (shizukuMessage != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(shizukuMessage, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        } else {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${period.label}の合計",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    formatBytes(totalAll),
                                    style = MaterialTheme.typography.headlineMedium
                                        .copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            GlassChip("${allApps.size} アプリ", icon = Icons.Filled.Apps)
                        }
                        Spacer(Modifier.height(12.dp))
                        SplitBar(
                            wifi = allApps.sumOf { it.wifiTotal },
                            mobile = allApps.sumOf { it.mobileTotal },
                        )
                        Spacer(Modifier.height(6.dp))
                        InfoRow("受信 ↓", formatBytes(allApps.sumOf { it.rx }))
                        InfoRow("送信 ↑", formatBytes(allApps.sumOf { it.tx }))
                    }
                }
            }

            val buckets = state.bucketCache[period] ?: emptyList()
            if (buckets.isNotEmpty()) {
                item {
                    PeriodBarChart(
                        buckets = buckets,
                        selectedIndex = state.selectedBucket ?: buckets.lastIndex,
                        onSelect = { state.selectedBucket = it },
                    )
                }
            }

            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { state.query = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("アプリを検索") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(50),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Color.White.copy(alpha = 0.10f),
                            focusedContainerColor = Color.White.copy(alpha = 0.16f),
                        ),
                    )
                    FilterChip(
                        selected = showSystem,
                        onClick = { state.showSystem = !state.showSystem },
                        label = { Text("システム") },
                    )
                }
            }

            when {
                loading && allApps.isEmpty() -> item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.width(14.dp))
                            Text("${period.label}分を集計中…")
                        }
                    }
                }
                error != null -> item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column {
                            Text(error!!, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = { state.cache.remove(period); state.bucketCache.remove(period); state.refreshKey++ },
                                shape = RoundedCornerShape(50),
                            ) { Text("再試行") }
                        }
                    }
                }
                filtered.isEmpty() && !loading -> item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(
                            if (query.isBlank()) "この期間の通信記録がありません。"
                            else "「$query」に一致するアプリがありません。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(filtered, key = { "${it.uid}-${it.packageName}" }) { app ->
                AppRow(
                    app = app,
                    totalAll = totalAll,
                    liveBps = state.realtimeBps[app.uid] ?: 0.0,
                    modifier = Modifier.animateItem(),
                ) { state.selected = app }
            }

            item {
                Text(
                    "Androidが保持している履歴の範囲で集計します。端末や期間によっては" +
                        "6ヶ月・1年分すべてが残っていない場合があります。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
}

@Composable
private fun AppRow(
    app: AppUsage,
    totalAll: Long,
    liveBps: Double = 0.0,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    GlassCard(
        modifier.fillMaxWidth(),
        radius = 24.dp,
        contentPadding = PaddingValues(16.dp),
        onClick = onClick,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            app.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        AnimatedVisibility(
                            visible = liveBps >= 100.0,
                            enter = fadeIn(tween(300)) + expandHorizontally(tween(300)),
                            exit = fadeOut(tween(300)) + shrinkHorizontally(tween(300)),
                        ) {
                            Text(
                                "  ● ${formatBps(liveBps)}",
                                style = MaterialTheme.typography.labelMedium
                                    .copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.ExtraBold,
                                color = if (Glass.allWhiteText) Color.White else Glass.Violet,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        app.packageName ?: "UID ${app.uid}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        formatBytes(app.total),
                        style = MaterialTheme.typography.titleMedium
                            .copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        formatPercent(app.total, totalAll),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val fraction = if (totalAll > 0) app.total.toFloat() / totalAll else 0f
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction.coerceIn(0.01f, 1f))
                        .height(7.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            glassBrush(
                                listOf(Glass.Cyan, Glass.Violet, Glass.Pink)
                            )
                        )
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(
                    "↓ ${formatBytes(app.rx)}　↑ ${formatBytes(app.tx)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Wi-Fi ${formatBytes(app.wifiTotal)} ・ モバイル ${formatBytes(app.mobileTotal)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun AppIcon(app: AppUsage, size: Int = 46) {
    val context = LocalContext.current
    var drawable by remember(app.packageName) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(app.packageName) {
        val pkg = app.packageName ?: return@LaunchedEffect
        drawable = withContext(Dispatchers.IO) {
            try {
                context.packageManager.getApplicationIcon(pkg)
            } catch (e: Exception) {
                null
            }
        }
    }
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape((size / 3.5f).dp))
            .background(
                Brush.linearGradient(
                    listOf(Glass.Cyan.copy(alpha = 0.45f), Glass.Violet.copy(alpha = 0.45f))
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        val icon = drawable
        if (icon != null) {
            AndroidView(
                factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                update = { it.setImageDrawable(icon) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                app.label.take(1),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailSheet(app: AppUsage, totalAll: Long, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 36.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app, size = 56)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        app.label,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        app.packageName ?: "UID ${app.uid}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            InfoRow("合計", "${formatBytes(app.total)}（全体の${formatPercent(app.total, totalAll)}）")
            InfoRow("受信 ↓", formatBytes(app.rx))
            InfoRow("送信 ↑", formatBytes(app.tx))
            InfoRow("Wi-Fi 受信 / 送信", "${formatBytes(app.wifiRx)} / ${formatBytes(app.wifiTx)}")
            InfoRow("モバイル 受信 / 送信", "${formatBytes(app.mobileRx)} / ${formatBytes(app.mobileTx)}")
            InfoRow("UID", app.uid.toString())
            InfoRow("種別", if (app.isSystem) "システムアプリ" else "ユーザーアプリ")
            Spacer(Modifier.height(14.dp))
            SplitBar(wifi = app.wifiTotal, mobile = app.mobileTotal)
        }
    }
}

/** Apps using the network right now, sampled once a second. */
@Composable
fun RealtimeAppsCard(apps: List<AppUsage>) {
    val context = LocalContext.current
    val sampler = remember { RealtimeAppSampler(context.applicationContext) }
    var rows by remember { mutableStateOf<List<RealtimeAppUsage>>(emptyList()) }
    LaunchedEffect(apps) {
        while (true) {
            rows = withContext(Dispatchers.IO) { sampler.sample(apps) }
            delay(1_000)
        }
    }
    GlassCard(Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("リアルタイム（アプリ別）", Modifier.weight(1f))
                GlassChip("LIVE ・ 1秒更新", accent = Glass.Mint)
            }
            Spacer(Modifier.height(10.dp))
            if (rows.isEmpty()) {
                Text(
                    "現在通信中のアプリはありません。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val maxBps = rows.maxOf { it.totalBps }.coerceAtLeast(1.0)
                rows.forEach { row ->
                    val fraction by animateFloatAsState(
                        targetValue = (row.totalBps / maxBps).toFloat().coerceIn(0.02f, 1f),
                        label = "realtime-bar",
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(
                            AppUsage(row.uid, row.label, row.packageName, row.isSystem, 0, 0, 0, 0),
                            size = 34,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    row.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    formatBps(row.totalBps),
                                    style = MaterialTheme.typography.bodyMedium
                                        .copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(fraction)
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            glassBrush(
                                                listOf(Glass.Cyan, Glass.Pink)
                                            )
                                        )
                                )
                            }
                            Text(
                                "↓ ${formatBps(row.downBps)}　↑ ${formatBps(row.upBps)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

/**
 * Tappable period bar chart. Tapping a bar highlights it and shows a
 * speech-bubble tooltip with its value; tapping another bar switches.
 */
@Composable
fun PeriodBarChart(
    buckets: List<PeriodBucket>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val selected = buckets.getOrNull(selectedIndex) ?: return
    val maxTotal = buckets.maxOf { it.total }.coerceAtLeast(1)
    GlassCard(Modifier.fillMaxWidth()) {
        Column {
            SectionTitle("期間の推移")
            Spacer(Modifier.height(8.dp))

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val barWidth = maxWidth / buckets.size
                val bubbleWidth = 168.dp
                val centerX = barWidth * (selectedIndex + 0.5f)
                val bubbleX = (centerX - bubbleWidth / 2)
                    .coerceIn(0.dp, (maxWidth - bubbleWidth).coerceAtLeast(0.dp))
                Column {
                    // Speech-bubble tooltip
                    Box(Modifier.fillMaxWidth().height(58.dp)) {
                        Column(
                            Modifier
                                .offset { IntOffset(bubbleX.roundToPx(), 0) }
                                .width(bubbleWidth)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    glassBrush(
                                        listOf(Glass.Pink, Glass.Violet)
                                    )
                                )
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                "${selected.label} ・ ${formatBytes(selected.total)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                            )
                            Text(
                                "Wi-Fi ${formatBytes(selected.wifi)} / モバイル ${formatBytes(selected.mobile)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 1,
                            )
                        }
                        // Bubble tail pointing at the selected bar
                        val tailColor = Glass.Violet
                        Canvas(
                            Modifier
                                .offset { IntOffset(centerX.roundToPx() - 8.dp.roundToPx(), 46.dp.roundToPx()) }
                                .size(width = 16.dp, height = 10.dp)
                        ) {
                            val path = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(size.width, 0f)
                                lineTo(size.width / 2, size.height)
                                close()
                            }
                            drawPath(path, tailColor)
                        }
                    }

                    // Bars
                    var chartWidthPx by remember { mutableIntStateOf(1) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(96.dp)
                            .onSizeChanged { chartWidthPx = it.width }
                            .pointerInput(buckets.size) {
                                detectHorizontalDragGestures { change, _ ->
                                    val index = (change.position.x / chartWidthPx *
                                        buckets.size).toInt()
                                        .coerceIn(0, buckets.lastIndex)
                                    onSelect(index)
                                }
                            },
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        buckets.forEachIndexed { index, bucket ->
                            val isSelected = index == selectedIndex
                            val fraction = bucket.total.toFloat() / maxTotal
                            val barHeight by animateFloatAsState(
                                targetValue = (fraction * 72f).coerceAtLeast(4f),
                                animationSpec = spring(
                                    dampingRatio = 0.75f,
                                    stiffness = 220f,
                                ),
                                label = "period-bar",
                            )
                            Column(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { onSelect(index) }
                                    .padding(horizontal = 1.5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(0.78f)
                                        .height(barHeight.dp)
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = 7.dp, topEnd = 7.dp,
                                                bottomStart = 3.dp, bottomEnd = 3.dp,
                                            )
                                        )
                                        .background(
                                            if (isSelected) {
                                                glassBrushV(
                                                    listOf(Glass.Pink, Glass.Violet)
                                                )
                                            } else {
                                                glassBrushV(
                                                    listOf(
                                                        Glass.Cyan.copy(alpha = 0.75f),
                                                        Glass.Blue.copy(alpha = 0.45f),
                                                    )
                                                )
                                            }
                                        )
                                )
                                Spacer(Modifier.height(5.dp))
                                val showLabel = buckets.size <= 12 ||
                                    index % 3 == 0 || index == buckets.lastIndex
                                Text(
                                    if (showLabel) bucket.label else "",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Normal,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
