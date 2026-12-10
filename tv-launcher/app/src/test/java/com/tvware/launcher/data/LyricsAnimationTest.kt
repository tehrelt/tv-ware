package com.tvware.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsAnimationTest {
    @Test
    fun parsesKnownValuesAndFallsBackToApple() {
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse("APPLE"))
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse("apple"))
        assertEquals(LyricsAnimation.KARAOKE, LyricsAnimation.parse("KARAOKE"))
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse(null))
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse(""))
        assertEquals(LyricsAnimation.APPLE, LyricsAnimation.parse("garbage"))
    }
}
