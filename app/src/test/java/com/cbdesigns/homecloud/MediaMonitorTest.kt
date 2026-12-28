package com.cbdesigns.homecloud

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaMonitorTest {
    @Test fun completedScanOnlyConsumesTheChangeItSaw() {
        assertEquals(0L, pendingAfterCheck(4L, 4L))
        assertEquals(5L, pendingAfterCheck(5L, 4L))
        assertEquals(0L, pendingAfterCheck(0L, 4L))
    }
}
