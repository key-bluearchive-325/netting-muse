package dev.netting.muse

import java.util.Locale
import kotlin.math.abs

/** Speeds are shown in bytes per second (B/s / KB/s / MB/s / GB/s).
 *  The input is bits per second, as measured. */
fun formatBps(bps: Double): String {
    val bytesPerSec = (if (bps.isNaN() || bps < 0) 0.0 else bps) / 8.0
    return when {
        bytesPerSec < 0.5 -> "0"
        bytesPerSec < 1_000 -> String.format(Locale.US, "%.0f B/s", bytesPerSec)
        bytesPerSec < 1_000_000 -> String.format(Locale.US, "%.1f KB/s", bytesPerSec / 1_000)
        bytesPerSec < 1_000_000_000 -> String.format(Locale.US, "%.2f MB/s", bytesPerSec / 1_000_000)
        else -> String.format(Locale.US, "%.2f GB/s", bytesPerSec / 1_000_000_000)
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
