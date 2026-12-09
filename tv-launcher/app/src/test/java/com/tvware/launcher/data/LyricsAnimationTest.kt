package com.tvware.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsAnimationTest {
    @Test
    fun parsesKnownValuesAndFallsBackToKaraoke() {
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse("APPLE"))
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse("apple"))
        assertEquals(LyricsAnimation.KARAOKE, LyricsAnimation.parse("KARAOKE"))
        assertEquals(LyricsAnimation.KARAOKE, LyricsAnimation.parse(null))
        assertEquals(LyricsAnimation.KARAOKE, LyricsAnimation.parse(""))
        assertEquals(LyricsAnimation.KARAOKE, LyricsAnimation.parse("garbage"))
    }
}
