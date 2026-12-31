package dev.netting.muse

import java.util.Locale
import kotlin.math.abs

/** Speeds are always shown in bits per second (bps / Kbps / Mbps / Gbps). */
fun formatBps(bps: Double): String {
    val v = if (bps.isNaN() || bps < 0) 0.0 else bps
    return when {
        v < 1_000 -> String.format(Locale.US, "%.0f bps", v)
        v < 1_000_000 -> String.format(Locale.US, "%.1f Kbps", v / 1_000)
        v < 1_000_000_000 -> String.format(Locale.US, "%.2f Mbps", v / 1_000_000)
        else -> String.format(Locale.US, "%.2f Gbps", v / 1_000_000_000)
    }
}

/** Data volumes use the carrier convention: 1 GB = 1,000 MB. */
fun formatBytes(bytes: Long): String {
    val v = abs(bytes).toDouble()
    val sign = if (bytes < 0) "-" else ""
    return sign + when {
        v < 1_000 -> String.format(Locale.US, "%.0f B", v)
        v < 1_000_000 -> String.format(Locale.US, "%.1f KB", v / 1_000)
        v < 1_000_000_000 -> String.format(Locale.US, "%.1f MB", v / 1_000_000)
        v < 1_000_000_000_000 -> String.format(Locale.US, "%.2f GB", v / 1_000_000_000)
        else -> String.format(Locale.US, "%.2f TB", v / 1_000_000_000_000)
    }
}

fun formatElapsed(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatPercent(part: Long, total: Long): String {
    if (total <= 0) return "0%"
    val p = part.toDouble() * 100.0 / total.toDouble()
    return if (p < 0.1 && part > 0) "<0.1%" else String.format(Locale.US, "%.1f%%", p)
}
