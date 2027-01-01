package com.cbdesigns.homecloud

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import java.io.File

class OverviewTest {
    @Test fun quietHours() {
        assertTrue(muted(1320,1320,420))
        assertTrue(muted(0,1320,420))
        assertFalse(muted(420,1320,420))
        assertTrue(muted(750,720,780))
        assertFalse(muted(780,720,780))
        assertFalse(muted(100,50,50))
    }
    @Test fun status() {
        assertEquals(Health.ATTENTION, health(true,true,true))
        assertEquals(Health.REVIEW, health(false,false,false))
        assertEquals(Health.REVIEW, health(false,true,true))
        assertEquals(Health.CURRENT, health(false,false,true))
        val day = 86400000L
        assertFalse(overdue(0,0,true,40*day))
        assertTrue(overdue(day,0,true,8*day))
        assertFalse(overdue(day,0,false,8*day))
        assertTrue(overdue(0,day,false,31*day))
    }
    @Test fun storage() {
        assertNull(usedFraction(0,0))
        assertNull(usedFraction(null,10))
        assertNull(usedFraction(100,1))
        assertEquals(0.75f, usedFraction(25,100)!!, 0.001f)
    }
    @Test fun mobileFiles() {
        val fixture = System.getenv("HC_DASHBOARD_FIXTURE")
        org.junit.Assume.assumeTrue(fixture != null)
        val server = JSONObject(File(fixture!!).readText())
        require(server.getString("url").startsWith("https://127.0.0.1:"))
        val folder = destinations(server,true).single()
        assertEquals("Mobile Files",folder.label)
        assertEquals(BinTotal(0,0),folder.totals)
        assertTrue(folder.usage!!.total!! > 0)
        assertNull(destinations(server).single().totals)
    }
}
