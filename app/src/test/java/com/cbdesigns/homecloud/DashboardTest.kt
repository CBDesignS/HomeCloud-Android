package com.cbdesigns.homecloud

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardTest {
    @Test fun pendingAndOfflineOverrideOldSuccess() {
        assertEquals("Waiting for Wi-Fi", backupHeadline(false, false, true, "ok", null, false))
        assertEquals("Media changes pending", backupHeadline(false, true, true, "ok", null, false))
        assertEquals("Up to date at last check", backupHeadline(false, true, false, "ok", null, false))
    }
    @Test fun failuresAndLimitsStayVisible() {
        assertEquals("Backup needs attention", backupHeadline(false, true, true, "attention", null, false))
        assertEquals("Waiting for charging", backupHeadline(false, true, true, "ok", "Waiting for charging", false))
        assertEquals("Waiting for your NAS", backupHeadline(false, true, true, "nas", null, false))
        assertEquals("Review saved conflicts", backupHeadline(false, true, false, "conflict", null, false))
    }
}
