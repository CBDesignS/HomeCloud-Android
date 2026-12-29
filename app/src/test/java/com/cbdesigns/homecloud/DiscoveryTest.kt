package com.cbdesigns.homecloud

import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    @Test fun discoveryIsOnlyAnAddressHint() {
        val host = "192.168.4.5"
        assertEquals(Nearby("Kitchen", "https://$host:9443", false),
            nearby("Kitchen-9443", host, 9443, "1", "pair"))
        assertTrue(nearby("Setup", "172.16.1.9", 8443, "1", "setup")!!.setup)
        for (bad in listOf("127.0.0.1","192.168.01.4","172.32.1.2","10.0.0.999","8.8.8.8","host.local"))
            assertNull(nearby("Test", bad, 8443, "1", "pair"))
        assertNull(nearby("Test", host, 0, "1", "pair"))
        assertNull(nearby("Test", host, 8443, "2", "pair"))
        assertNull(nearby("Test", host, 8443, "1", null))
    }
}
