package dev.netting.muse

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private var telephonyCallback: TelephonyCallback? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("netting", MODE_PRIVATE)
        Glass.theme = runCatching {
            ThemeKind.valueOf(prefs.getString("theme", null) ?: "")
        }.getOrElse {
            if (prefs.getBoolean("pink_theme", false)) ThemeKind.PASTEL_PINK
            else ThemeKind.MONOCHROME
        }
        Glass.gradientsEnabled = prefs.getBoolean("gradients", false)
        Glass.allWhiteText = prefs.getBoolean("all_white_text", false)
        Glass.customFontPath = prefs.getString("custom_font_path", null)
        Glass.customFontName = prefs.getString("custom_font_name", null)
        Glass.fontKind = try {
            FontKind.valueOf(prefs.getString("font", FontKind.DEFAULT.name)!!)
        } catch (e: Exception) {
            FontKind.DEFAULT
        }
        Glass.reduceEffects = prefs.getBoolean("reduce_effects", false)
        enableEdgeToEdge()
        registerDisplayInfoListener()
        setContent {
            NettingTheme {
                NettingApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The display-info listener needs READ_PHONE_STATE; retry after the
        // user grants it (returning from the permission dialog resumes us).
        if (telephonyCallback == null) registerDisplayInfoListener()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            telephonyCallback?.let { callback ->
                try {
                    (getSystemService(TELEPHONY_SERVICE) as TelephonyManager)
                        .unregisterTelephonyCallback(callback)
                } catch (e: Exception) { /* already gone */ }
            }
        }
        super.onDestroy()
    }

    /** 5G NSA shows up as LTE in dataNetworkType; the display-info override
     *  is what the status bar uses to show "5G". */
    private fun registerDisplayInfoListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        try {
            val callback = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                    RadioState.overrideType = info.overrideNetworkType
                }
            }
            (getSystemService(TELEPHONY_SERVICE) as TelephonyManager)
                .registerTelephonyCallback(mainExecutor, callback)
            telephonyCallback = callback
        } catch (e: Exception) {
            // Without READ_PHONE_STATE this may fail; radio label falls back
            // to dataNetworkType once the permission is granted.
        }
    }
}

@Composable
private fun NettingTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = true // white text on dark glass by default
    val baseScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark ->
            dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    // Material 3 dynamic colour, tinted with the Liquid Glass palette.
    val monoDark = dark && Glass.theme == ThemeKind.MONOCHROME
    val scheme = baseScheme.copy(
        primary = if (monoDark) Glass.Cyan else Glass.primary,
        onPrimary = if (monoDark) Color(0xFF111111) else Color.White,
        secondary = Glass.Violet,
        tertiary = Glass.Pink,
        onSurface = Color.White,
        onSurfaceVariant = if (Glass.allWhiteText) Color.White
        else Color.White.copy(alpha = 0.92f),
        onBackground = Color.White,
        onPrimaryContainer = if (Glass.allWhiteText) Color.White
        else baseScheme.onPrimaryContainer,
        onSecondaryContainer = if (Glass.allWhiteText) Color.White
        else baseScheme.onSecondaryContainer,
    )
    val fontFamily = when (Glass.fontKind) {
        FontKind.DEFAULT -> androidx.compose.ui.text.font.FontFamily.Default
        FontKind.SANS -> androidx.compose.ui.text.font.FontFamily.SansSerif
        FontKind.SERIF -> androidx.compose.ui.text.font.FontFamily.Serif
        FontKind.MONO -> androidx.compose.ui.text.font.FontFamily.Monospace
        FontKind.CURSIVE -> androidx.compose.ui.text.font.FontFamily.Cursive
        FontKind.CUSTOM -> {
            // Reference the original file via its persisted URI; Compose
            // needs a File, so stream it into a temporary cache file only.
            val uriString = Glass.customFontPath
            try {
                val uri = android.net.Uri.parse(uriString)
                val tmp = java.io.File(context.cacheDir, "custom_font.tmp")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("cannot open font")
                androidx.compose.ui.text.font.FontFamily(
                    androidx.compose.ui.text.font.Font(tmp)
                )
            } catch (e: Exception) {
                androidx.compose.ui.text.font.FontFamily.Default
            }
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography(
            bodyLarge = Typography().bodyLarge.copy(
                fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium, fontFamily = fontFamily,
            ),
            bodyMedium = Typography().bodyMedium.copy(
                fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, fontFamily = fontFamily,
            ),
            bodySmall = Typography().bodySmall.copy(
                fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, fontFamily = fontFamily,
            ),
            labelLarge = Typography().labelLarge.copy(
                fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = fontFamily,
            ),
            labelMedium = Typography().labelMedium.copy(
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = fontFamily,
            ),
            labelSmall = Typography().labelSmall.copy(
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = fontFamily,
            ),
            headlineSmall = Typography().headlineSmall.copy(fontFamily = fontFamily),
            headlineMedium = Typography().headlineMedium.copy(fontFamily = fontFamily),
            titleLarge = Typography().titleLarge.copy(fontFamily = fontFamily),
            titleMedium = Typography().titleMedium.copy(fontFamily = fontFamily),
            titleSmall = Typography().titleSmall.copy(
                fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = fontFamily,
            ),
        ),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp),
        ),
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides Color.White,
                content = content,
            )
        },
    )
}

private enum class Tab(val label: String, val icon: ImageVector) {
    MAIN("メイン", Icons.Filled.Speed),
    SETTINGS("設定", Icons.Filled.Settings),
}

@Composable
private fun NettingApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(Tab.MAIN) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updating by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        updateInfo = try {
            checkForUpdate(context)
        } catch (e: Exception) {
            null
        }
    }
    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (!updating) updateInfo = null },
            title = { Text("アップデートがあります") },
            text = {
                Text(
                    "Netting ${info.version}" +
                        if (info.notes.isNotBlank()) "\n${info.notes}" else ""
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !updating,
                    onClick = {
                        updating = true
                        scope.launch {
                            try {
                                downloadAndInstall(context, info)
                            } catch (e: Exception) {
                                // Installer never opened; keep dialog for retry.
                            }
                            updating = false
                        }
                    },
                ) { Text(if (updating) "ダウンロード中…" else "更新する") }
            },
            dismissButton = {
                TextButton(
                    enabled = !updating,
                    onClick = { updateInfo = null },
                ) { Text("あとで") }
            },
        )
    }
    var shizukuMessage by remember { mutableStateOf<String?>(null) }

    val sampler = remember { LiveSampler(context.applicationContext) }
    val liveState = remember { mutableStateOf(LiveState()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(sampler, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                liveState.value = sampler.tick()
                delay(1_000) // 1 s update interval
            }
        }
    }

    val phoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* state refreshes on the next 1 s snapshot */ }
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    DisposableEffect(Unit) {
        ShizukuHelper.refreshState()
        val binderListener = Shizuku.OnBinderReceivedListener {
            ShizukuHelper.refreshState()
        }
        val binderDeadListener = Shizuku.OnBinderDeadListener {
            ShizukuHelper.refreshState()
        }
        try {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        } catch (e: Throwable) { /* Shizuku absent */ }
        val listener = object : Shizuku.OnRequestPermissionResultListener {
            override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
                if (requestCode == ShizukuHelper.REQUEST_CODE) {
                    ShizukuHelper.refreshState()
                    shizukuMessage = if (grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        "Shizukuの許可が得られました。「Shizukuで権限を付与」を押してください。"
                    } else {
                        "Shizukuの許可が拒否されました。設定から手動で許可することもできます。"
                    }
                }
            }
        }
        try {
            Shizuku.addRequestPermissionResultListener(listener)
        } catch (e: Throwable) { /* Shizuku absent */ }
        onDispose {
            try {
                Shizuku.removeRequestPermissionResultListener(listener)
                Shizuku.removeBinderReceivedListener(binderListener)
                Shizuku.removeBinderDeadListener(binderDeadListener)
            } catch (e: Throwable) { /* ignore */ }
        }
    }

    val requestPhone = { phoneLauncher.launch(Manifest.permission.READ_PHONE_STATE) }
    val requestLocation = {
        val permissions = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.NEARBY_WIFI_DEVICES,
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        locationLauncher.launch(permissions)
    }
    val openUsageAccess = {
        try {
            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (e2: Exception) { /* nothing else to do */ }
        }
    }
    val grantWithShizuku: () -> Unit = {
        shizukuMessage = "Shizuku経由で付与中…"
        scope.launch {
            shizukuMessage = withContext(Dispatchers.IO) {
                ShizukuHelper.grantSelfPermissions(context.applicationContext)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LiquidBackground()
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Header(liveState)
            Box(Modifier.weight(1f)) {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        (fadeIn() + slideInHorizontally { it / 6 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 6 })
                    },
                    label = "tab",
                ) { current ->
                    when (current) {
                        Tab.MAIN -> DashboardScreen(
                            liveState = liveState,
                            shizukuMessage = shizukuMessage,
                            onResetSession = { sampler.resetSession() },
                            onRequestPhonePermission = requestPhone,
                            onOpenUsageAccess = openUsageAccess,
                            onRequestShizuku = { ShizukuHelper.requestPermission() },
                            onGrantWithShizuku = grantWithShizuku,
                        )
                        Tab.SETTINGS -> InfoScreen(
                            liveState = liveState,
                            shizukuMessage = shizukuMessage,
                            onRequestPhonePermission = requestPhone,
                            onRequestLocationPermission = requestLocation,
                            onOpenUsageAccess = openUsageAccess,
                            onRequestShizuku = { ShizukuHelper.requestPermission() },
                            onGrantWithShizuku = grantWithShizuku,
                        )
                    }
                }
            }
            BottomNav(tab) { tab = it }
        }
    }
}

@Composable
private fun Header(liveState: androidx.compose.runtime.State<LiveState>) {
    val summary by remember {
        derivedStateOf {
            val s = liveState.value
            Pair(s.network.typeLabel, s.network.radioLabel)
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "Netting",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    brush = if (Glass.allWhiteText) {
                        glassBrush(listOf(Color.White, Color.White))
                    } else {
                        glassBrush(listOf(Glass.Cyan, Glass.Violet, Glass.Pink))
                    },
                ),
            )
        }
        GlassChip(
            if (summary.first == "モバイル") "${summary.first} ${summary.second}"
            else summary.first,
            icon = Icons.Filled.Wifi,
            accent = Glass.Wifi,
        )
    }
}

@Composable
private fun BottomNav(selected: Tab, onSelect: (Tab) -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 16.dp)
    ) {
        GlassCard(
            Modifier.fillMaxWidth(),
            radius = 50.dp,
            contentPadding = PaddingValues(7.dp),
        ) {
            Row(Modifier.fillMaxWidth()) {
                Tab.entries.forEach { item ->
                    val isSelected = item == selected
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isSelected) {
                                    glassBrush(
                                        listOf(
                                            Glass.Cyan.copy(alpha = 0.55f),
                                            Glass.Violet.copy(alpha = 0.55f),
                                            Glass.Pink.copy(alpha = 0.45f),
                                        )
                                    )
                                } else {
                                    glassBrush(
                                        listOf(Color.Transparent, Color.Transparent)
                                    )
                                }
                            )
                            .clickable { onSelect(item) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.weight(1f))
                        Icon(
                            item.icon,
                            contentDescription = item.label,
                            modifier = Modifier.size(21.dp),
                            tint = if (isSelected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            item.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.ExtraBold
                            else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
