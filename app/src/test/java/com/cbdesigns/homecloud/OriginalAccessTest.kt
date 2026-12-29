package com.cbdesigns.homecloud

import android.Manifest.permission.*
import org.junit.Assert.*
import org.junit.Test

class OriginalAccessTest {
    @Test fun selectReadPermissionsForOriginals() {
        assertTrue(originalPermissions(28, listOf("Photos")).isEmpty())
        assertTrue(originalPermissions(35, listOf("Audio")).isEmpty())
        assertEquals(listOf(READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION),
            originalPermissions(31, listOf("Photos")))
        assertEquals(listOf(READ_MEDIA_IMAGES, ACCESS_MEDIA_LOCATION),
            originalPermissions(33, listOf("Photos", "Audio")))
        assertEquals(listOf(READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION),
            originalPermissions(35, listOf("Videos")))
        assertEquals(listOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED, ACCESS_MEDIA_LOCATION),
            originalPermissions(35, listOf("Photos and videos")))
    }
}
