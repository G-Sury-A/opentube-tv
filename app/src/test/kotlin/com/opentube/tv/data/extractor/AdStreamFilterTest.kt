package com.opentube.tv.data.extractor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdStreamFilterTest {

    @Test
    fun `blocks ad URLs and accepts clean media URLs`() {
        assertFalse(AdStreamFilter.isCleanStreamUrl("https://googleads.g.doubleclick.net/pagead/id"))
        assertFalse(AdStreamFilter.isCleanStreamUrl("https://example.com/videoplayback?adformat=15_2_1"))
        assertFalse(AdStreamFilter.isCleanStreamUrl("https://example.com/videoplayback?ctier=A"))
        assertFalse(AdStreamFilter.isCleanStreamUrl("", isDirectUrl = true))
        assertFalse(AdStreamFilter.isCleanStreamUrl("https://example.com/ok", isDirectUrl = false))
        assertTrue(AdStreamFilter.isCleanStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=248"))
    }

    @Test
    fun `extracts 11-char video ids across YouTube URL formats`() {
        assertEquals("dQw4w9WgXcQ", AdStreamFilter.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", AdStreamFilter.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=42"))
        assertEquals("dQw4w9WgXcQ", AdStreamFilter.extractVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", AdStreamFilter.extractVideoId("dQw4w9WgXcQ"))
    }
}
