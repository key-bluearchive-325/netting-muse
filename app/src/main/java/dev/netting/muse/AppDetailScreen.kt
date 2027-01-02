package dev.netting.muse

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Detail page for one app: live speed, period totals, a tappable bar chart
 * of its usage over time, and the Wi-Fi/mobile, receive/send breakdown.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    app: AppUsage,
    initialPeriod: Period,
    liveBps: Double,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var period by remember { mutableStateOf(initialPeriod) }
    var detail by remember { mutableStateOf(app) }
    var buckets by remember { mutableStateOf<List<PeriodBucket>>(emptyList()) }
    var selectedBucket by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(period) {
        selectedBucket = null
        buckets = withContext(Dispatchers.IO) {
            queryAppBuckets(context, app.uid, period)
        }
        val fresh = withContext(Dispatchers.IO) {
            queryAppUsage(context, period.startTime(), System.currentTimeMillis())
                .firstOrNull { it.uid == app.uid }
        }
        if (fresh != null) detail = fresh
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                GlassCard(
                    modifier = Modifier.size(42.dp),
                    radius = 50.dp,
                    contentPadding = PaddingValues(0.dp),
                    onClick = onBack,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "戻る",
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "アプリ詳細",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth(), radius = 28.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(detail, size = 56)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                detail.label,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (liveBps >= 100.0) {
                                Text(
                                    "  ● ${formatBps(liveBps)}",
                                    style = MaterialTheme.typography.labelLarge
                                        .copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (Glass.allWhiteText) Color.White else Glass.Violet,
                                    maxLines = 1,
                                )
                            }
                        }
                        Text(
                            detail.packageName ?: "UID ${detail.uid}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassChip(
                                if (detail.isSystem) "システムアプリ" else "ユーザーアプリ",
                                accent = Glass.Blue,
                            )
                            GlassChip("UID ${detail.uid}", accent = Glass.Mint)
                        }
                    }
                }
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Period.entries.forEachIndexed { index, p ->
                    SegmentedButton(
                        selected = period == p,
                        onClick = { period = p },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = Period.entries.size,
                        ),
                        label = { Text(p.label, maxLines = 1) },
                    )
                }
            }
        }

        if (buckets.isNotEmpty()) {
            item {
                PeriodBarChart(
                    buckets = buckets,
                    selectedIndex = selectedBucket ?: buckets.lastIndex,
                    onSelect = { selectedBucket = it },
                )
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    SectionTitle("${period.label}の使用量")
                    Spacer(Modifier.height(6.dp))
                    InfoRow("合計", formatBytes(detail.total))
                    InfoRow("受信 ↓", formatBytes(detail.rx))
                    InfoRow("送信 ↑", formatBytes(detail.tx))
                    Spacer(Modifier.height(10.dp))
                    SplitBar(wifi = detail.wifiTotal, mobile = detail.mobileTotal)
                    Spacer(Modifier.height(10.dp))
                    InfoRow("Wi-Fi 受信 ↓", formatBytes(detail.wifiRx))
                    InfoRow("Wi-Fi 送信 ↑", formatBytes(detail.wifiTx))
                    InfoRow("モバイル受信 ↓", formatBytes(detail.mobileRx))
                    InfoRow("モバイル送信 ↑", formatBytes(detail.mobileTx))
                }
            }
        }
    }
}
