package dev.netting.muse

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InfoScreen(
    liveState: State<LiveState>,
    shizukuMessage: String?,
    onRequestPhonePermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestShizuku: () -> Unit,
    onGrantWithShizuku: () -> Unit,
) {
    // Network/battery snapshots refresh once a second; avoid recomposing
    // this screen on every 0.1 s speed sample.
    val net by remember { derivedStateOf { liveState.value.network } }
    val battery by remember { derivedStateOf { liveState.value.battery } }
    // Live state from Shizuku's binder listeners (see MainActivity).
    val shizukuRunning = ShizukuHelper.binderAlive
    val shizukuGranted = ShizukuHelper.permissionGranted

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column {
                Text(
                    "設定",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    "権限・Shizuku・接続とバッテリーの詳細",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            val context = LocalContext.current
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    SectionTitle("テーマ")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "現在: ${Glass.theme.label}" +
                            if (Glass.theme == ThemeKind.MONOCHROME) "（初期設定）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeKind.entries.forEach { kind ->
                            FilterChip(
                                selected = Glass.theme == kind,
                                onClick = {
                                    Glass.theme = kind
                                    context.getSharedPreferences(
                                        "netting", android.content.Context.MODE_PRIVATE
                                    ).edit().putString("theme", kind.name).apply()
                                },
                                label = { Text(kind.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SectionTitle("フォント")
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FontKind.entries.forEach { kind ->
                            FilterChip(
                                selected = Glass.fontKind == kind,
                                onClick = {
                                    Glass.fontKind = kind
                                    context.getSharedPreferences(
                                        "netting", android.content.Context.MODE_PRIVATE
                                    ).edit().putString("font", kind.name).apply()
                                },
                                label = { Text(kind.label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val fontLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri != null) {
                            try {
                                val name = context.contentResolver.query(
                                    uri, null, null, null, null
                                )?.use { cursor ->
                                    val idx = cursor.getColumnIndex(
                                        android.provider.OpenableColumns.DISPLAY_NAME
                                    )
                                    if (cursor.moveToFirst() && idx >= 0) {
                                        cursor.getString(idx)
                                    } else {
                                        null
                                    }
                                } ?: "custom_font"
                                // No copy: keep a persistable reference to
                                // the original file.
                                try {
                                    context.contentResolver
                                        .takePersistableUriPermission(
                                            uri,
                                            android.content.Intent
                                                .FLAG_GRANT_READ_URI_PERMISSION,
                                        )
                                } catch (e: Exception) { /* provider may not offer it */ }
                                Glass.customFontPath = uri.toString()
                                Glass.customFontName = name
                                Glass.fontKind = FontKind.CUSTOM
                                context.getSharedPreferences(
                                    "netting", android.content.Context.MODE_PRIVATE
                                ).edit()
                                    .putString("custom_font_path", uri.toString())
                                    .putString("custom_font_name", name)
                                    .putString("font", FontKind.CUSTOM.name)
                                    .apply()
                            } catch (e: Exception) {
                                // Keep previous font on failure.
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = {
                                fontLauncher.launch(
                                    arrayOf(
                                        "font/ttf", "font/otf",
                                        "application/x-font-ttf",
                                        "application/x-font-otf",
                                        "application/octet-stream",
                                    )
                                )
                            },
                        ) { Text("フォントファイルを選ぶ（ttf / otf）") }
                    }
                    if (Glass.customFontName != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "カスタム: ${Glass.customFontName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "グラデーション",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "初期設定では無効（単色）です",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = Glass.gradientsEnabled,
                            onCheckedChange = { enabled ->
                                Glass.gradientsEnabled = enabled
                                context.getSharedPreferences(
                                    "netting", android.content.Context.MODE_PRIVATE
                                ).edit().putBoolean("gradients", enabled).apply()
                            },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "文字を全て白くする",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "テーマ色の文字も含めて真っ白にします",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = Glass.allWhiteText,
                            onCheckedChange = { enabled ->
                                Glass.allWhiteText = enabled
                                context.getSharedPreferences(
                                    "netting", android.content.Context.MODE_PRIVATE
                                ).edit().putBoolean("all_white_text", enabled).apply()
                            },
                        )
                    }

                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    val context = LocalContext.current
                    SectionTitle("アップデート")
                    Spacer(Modifier.height(6.dp))
                    InfoRow("現在のバージョン", currentVersion(context))
                    InfoRow("アプリ別速度の計測方式", SamplerDiag.method)
                    Spacer(Modifier.height(8.dp))
                    var updateStatus by remember { mutableStateOf<String?>(null) }
                    var pendingUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
                    var busy by remember { mutableStateOf(false) }
                    val scope = rememberCoroutineScope()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                updateStatus = "確認中…"
                                scope.launch {
                                    try {
                                        val info = checkForUpdate(context)
                                        pendingUpdate = info
                                        updateStatus = if (info != null) {
                                            "Netting ${info.version} があります"
                                        } else {
                                            "最新です"
                                        }
                                    } catch (e: Exception) {
                                        updateStatus = "確認できませんでした"
                                    }
                                    busy = false
                                }
                            },
                        ) { Text("アップデートを確認") }
                        val info = pendingUpdate
                        if (info != null) {
                            Spacer(Modifier.width(10.dp))
                            Button(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        try {
                                            downloadAndInstall(context, info)
                                        } catch (e: Exception) {
                                            updateStatus = "ダウンロードできませんでした"
                                        }
                                        busy = false
                                    }
                                },
                            ) { Text("更新する") }
                        }
                    }
                    if (updateStatus != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            updateStatus!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("ネットワーク", Modifier.weight(1f))
                        GlassChip(net.typeLabel, icon = Icons.Filled.Wifi, accent = Glass.Wifi)
                    }
                    Spacer(Modifier.height(6.dp))
                    InfoRow("接続種別", net.typeLabel + if (net.isVpn) "（VPN経由）" else "")
                    InfoRow("SSID", net.ssid ?: "—")
                    InfoRow("モバイル回線", "${net.radioLabel}（${net.radioRaw}）")
                    InfoRow("キャリア", net.carrier ?: "—")
                    InfoRow("SIM事業者", net.simOperator ?: "—")
                    InfoRow("ローミング", if (net.roaming) "中" else "なし")
                    InfoRow(
                        "リンク速度 ↓ / ↑",
                        if (net.linkDownKbps > 0 || net.linkUpKbps > 0)
                            "${formatBps(net.linkDownKbps * 1000.0)} / ${formatBps(net.linkUpKbps * 1000.0)}"
                        else "—"
                    )
                    InfoRow("インターフェース", net.interfaceName ?: "—")
                    InfoRow(
                        "IPアドレス",
                        net.ipAddresses.joinToString("\n").ifBlank { "—" }
                    )
                    InfoRow("DNS", net.dnsServers.joinToString("\n").ifBlank { "—" })
                    InfoRow("従量制", if (net.isMetered) "はい" else "いいえ")
                    InfoRow("データセーバー", if (net.dataSaver) "有効" else "無効")
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("バッテリー", Modifier.weight(1f))
                        GlassChip(
                            if (battery.percent >= 0) "${battery.percent}%" else "—",
                            icon = Icons.Filled.BatteryChargingFull,
                            accent = Glass.Mint,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    InfoRow("残量", if (battery.percent >= 0) "${battery.percent}%" else "—")
                    InfoRow("状態", battery.statusLabel)
                    InfoRow("電源", battery.pluggedLabel)
                    InfoRow("温度", battery.temperatureC?.let { "%.1f℃".format(it) } ?: "—")
                    InfoRow("電圧", battery.voltageV?.let { "%.2fV".format(it) } ?: "—")
                    InfoRow(
                        "電流",
                        battery.currentMa?.let { "$it mA" } ?: "—"
                    )
                    InfoRow("健康状態", battery.healthLabel)
                }
            }
        }

        item {
            GlassCard(Modifier.fillMaxWidth()) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("権限", Modifier.weight(1f))
                        GlassChip("必要な分だけ", icon = Icons.Filled.Lock, accent = Glass.Amber)
                    }
                    Spacer(Modifier.height(10.dp))

                    PermissionRow(
                        title = "使用状況へのアクセス",
                        description = "アプリ別・今日の使用量の集計に使います。",
                        granted = net.usageAccess,
                        buttonText = "設定を開く",
                        onClick = onOpenUsageAccess,
                    )
                    PermissionRow(
                        title = "電話権限",
                        description = "4G / 5G（LTE / NR）の判定に使います。",
                        granted = net.phonePermission,
                        buttonText = "許可する",
                        onClick = onRequestPhonePermission,
                    )
                    PermissionRow(
                        title = "位置情報 / 近くのWi-Fi",
                        description = "Wi-FiのSSID表示にだけ使います（任意）。",
                        granted = net.locationPermission,
                        buttonText = "許可する",
                        onClick = onRequestLocationPermission,
                    )

                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Shizuku（任意）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                when {
                                    !shizukuRunning -> "起動していません。なくても全機能使えます。"
                                    shizukuGranted -> "接続済み・許可済み。権限をまとめて付与できます。"
                                    else -> "起動中です。Nettingへの許可が必要です。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        GlassChip(
                            when {
                                !shizukuRunning -> "未起動"
                                shizukuGranted -> "許可済み"
                                else -> "未許可"
                            },
                            icon = Icons.Filled.Shield,
                            accent = if (shizukuGranted) Glass.Mint else Glass.Amber,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (shizukuRunning && !shizukuGranted) {
                            Button(
                                onClick = {
                                    onRequestShizuku()
                                },
                                shape = RoundedCornerShape(50),
                            ) { Text("Shizukuに許可をリクエスト") }
                        }
                        if (shizukuGranted) {
                            Button(
                                onClick = {
                                    onGrantWithShizuku()
                                },
                                shape = RoundedCornerShape(50),
                            ) { Text("Shizukuで権限を付与") }
                        }
                        FilledTonalButton(
                            onClick = { ShizukuHelper.refreshState() },
                            shape = RoundedCornerShape(50),
                        ) { Text("状態を更新") }
                    }
                    if (shizukuMessage != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(shizukuMessage, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    buttonText: String,
    onClick: () -> Unit,
) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassChip(
                if (granted) "許可済み" else "未許可",
                accent = if (granted) Glass.Mint else Glass.Pink,
            )
        }
        if (!granted) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onClick, shape = RoundedCornerShape(50)) {
                Text(buttonText)
            }
        }
    }
}
