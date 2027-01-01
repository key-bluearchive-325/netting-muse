package dev.netting.muse

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The one main screen: live speed, per-app usage, connection and
 * compact cumulative totals, all in a single scroll. Only settings
 * (permissions / device details) live on their own screen.
 */
@Composable
fun DashboardScreen(
    liveState: State<LiveState>,
    shizukuMessage: String?,
    onResetSession: () -> Unit,
    onRequestPhonePermission: () -> Unit,
    onOpenUsageAccess: () -> Unit,
    onRequestShizuku: () -> Unit,
    onGrantWithShizuku: () -> Unit,
) {
    val todayState = rememberTodayUsage(liveState)
    val appState = rememberAppUsageState(liveState)
    val usageAccess by remember {
        derivedStateOf { liveState.value.network.usageAccess }
    }

    AnimatedContent(
        targetState = appState.selected,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(350)) { it / 3 } + fadeIn(tween(350)))
                    .togetherWith(fadeOut(tween(250)))
            } else {
                fadeIn(tween(350)).togetherWith(
                    slideOutHorizontally(tween(350)) { it / 3 } + fadeOut(tween(250))
                )
            }
        },
        label = "app-detail",
    ) { selectedApp ->
        if (selectedApp != null) {
            AppDetailScreen(
                app = selectedApp,
                initialPeriod = appState.period,
                liveBps = appState.realtimeBps[selectedApp.uid] ?: 0.0,
                onBack = { appState.selected = null },
            )
            return@AnimatedContent
        }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        heroItems(
            state = liveState.value,
            onResetSession = onResetSession,
        )
        appUsageItems(
            state = appState,
            usageAccess = usageAccess,
            shizukuMessage = shizukuMessage,
            onOpenUsageAccess = onOpenUsageAccess,
            onRequestShizuku = onRequestShizuku,
            onGrantWithShizuku = onGrantWithShizuku,
        )
        connectionItems(
            state = liveState.value,
            onRequestPhonePermission = onRequestPhonePermission,
        )
        connectionChipsItem(liveState.value)
        cumulativeItems(
            state = liveState.value,
            todayState = todayState,
            onOpenUsageAccess = onOpenUsageAccess,
        )
    }

    }
}
