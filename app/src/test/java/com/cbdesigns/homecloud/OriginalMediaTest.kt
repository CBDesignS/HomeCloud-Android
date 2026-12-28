package com.cbdesigns.homecloud

import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class OriginalMediaTest {
    @Test fun protectVisualMediaEvenInMixedFolders() {
        fun visual(name: String, mime: String) = Source("", name, 1L, 1L, mime).isVisualMedia()
        assertTrue(visual("sample.bin", "image/jpeg"))
        assertTrue(visual("clip.bin", "video/mp4"))
        assertTrue(visual("sample.JPG", "application/octet-stream"))
        assertTrue(visual("clip.MP4", ""))
        assertFalse(visual("note.txt", "text/plain"))
        assertFalse(visual("ring.mp3", "audio/mpeg"))
    }

    @Test fun locationChangeMustChangeDigestEvenAtSameLength() {
        val original = "Exif\u0000\u0000GPS+00.0100-000.0200".toByteArray()
        val masked = original.clone().apply { fill(0, 9, size) }
        val file = Source("", "synthetic.jpg", original.size.toLong(), 1L, "image/jpeg")
        fun hash(data: ByteArray) = checksum(file, data.inputStream(), Job(), ByteArray(7))
        assertNotEquals(hash(original), hash(masked))
        assertThrows(PairProblem::class.java) { hash(original.copyOf(original.size - 1)) }
    }
}
