package dev.netting.muse

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun bpsUnits() {
        assertEquals("0 B/s", formatBps(0.0))
        assertEquals("125 B/s", formatBps(1_000.0))
        assertEquals("1.0 KB/s", formatBps(8_000.0))
        assertEquals("1.54 MB/s", formatBps(12_340_000.0))
        assertEquals("187.50 MB/s", formatBps(1_500_000_000.0))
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
