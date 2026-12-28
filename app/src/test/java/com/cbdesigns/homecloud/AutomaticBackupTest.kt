package com.cbdesigns.homecloud

import org.junit.Assert.*
import org.junit.Test

class AutomaticBackupTest {
    @Test fun watcherOnlyWhenScheduleLeavesAGap() {
        val settings = Options(enabled = true, arrival = true)
        assertFalse(settings.copy(minutes = 15).needsWatcher())
        assertFalse(settings.copy(enabled = false).needsWatcher())
        assertFalse(settings.copy(arrival = false).needsWatcher())
        for (minutes in listOf(30, 60, 240, 1440))
            assertTrue(settings.copy(minutes = minutes).needsWatcher())
    }

    @Test fun onlyMergeNearbySuccessfulChecksOnSameNetwork() {
        assertTrue(skipAutomaticCheck(false, false, true, 119999))
        assertFalse(skipAutomaticCheck(false, false, true, 120000))
        assertFalse(skipAutomaticCheck(false, false, true, -1))
        assertFalse(skipAutomaticCheck(false, false, false, 1))
        assertFalse(skipAutomaticCheck(false, true, true, 1))
        assertTrue(skipAutomaticCheck(true, false, true, 900000))
        assertFalse(skipAutomaticCheck(true, false, false, 1))
    }

    @Test fun mobileFilesKeepsCheckpointAndCutoffBoundaries() {
        val mobileFiles = listOf(999L, 1000L, 1001L, 1001L, 1999L, 2000L)
        assertEquals(listOf(1001L, 1001L, 1999L),
            mobileFiles.filter { eligibleTimestamp(it, 1000, 0, 1999) })
        assertEquals(listOf(1999L), mobileFiles.filter { eligibleTimestamp(it, 0, 1999, 1999) })
    }
}
