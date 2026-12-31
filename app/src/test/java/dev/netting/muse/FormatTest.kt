package dev.netting.muse

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun bpsUnits() {
        assertEquals("0 bps", formatBps(0.0))
        assertEquals("999 bps", formatBps(999.0))
        assertEquals("1.0 Kbps", formatBps(1_000.0))
        assertEquals("12.34 Mbps", formatBps(12_340_000.0))
        assertEquals("1.50 Gbps", formatBps(1_500_000_000.0))
    }

    @Test fun byteUnits() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("1.5 KB", formatBytes(1_500))
        assertEquals("2.50 GB", formatBytes(2_500_000_000))
    }

    @Test fun elapsed() {
        assertEquals("0:05", formatElapsed(5_000))
        assertEquals("1:02:03", formatElapsed(3_723_000))
    }
}
