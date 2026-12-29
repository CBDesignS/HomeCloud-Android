package com.cbdesigns.homecloud

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaMonitorTest {
    @Test fun completedScanOnlyConsumesTheChangeItSaw() {
        assertEquals(0L, pendingAfterCheck(4L, 4L))
        assertEquals(5L, pendingAfterCheck(5L, 4L))
        assertEquals(0L, pendingAfterCheck(0L, 4L))
    }
    @Test fun onlyAutomaticVisualRulesCanRunOnGalleryChanges() {
        for (type in listOf("Photos", "Videos", "Photos and videos", "Audio", "All accessible files")) {
            val rule = Rule(filter = type)
            assertEquals(false, rule.mediaTriggerRule())
            assertEquals(type != "Audio" && type != "All accessible files", rule.copy(automatic = true).mediaTriggerRule())
        }
    }
}
