package com.tvware.launcher.ui.screens

import com.tvware.launcher.data.LyricSyllable
import org.junit.Assert.assertEquals
import org.junit.Test

class AppleLyricsTimingTest {
    private fun syl(start: Long, end: Long) = LyricSyllable("la", false, start, end)
    private fun sylText(text: String) = LyricSyllable(text, false, 0, 1_000)

    @Test
    fun activeSyllableIndexHandlesBeforeBetweenAndAfter() {
        val syllables = listOf(syl(1_000, 2_000), syl(3_000, 4_000))
        assertEquals(-1, appleActiveSyllableIndex(syllables, 999))
        assertEquals(0, appleActiveSyllableIndex(syllables, 1_000))
        assertEquals(0, appleActiveSyllableIndex(syllables, 1_500))
        assertEquals(0, appleActiveSyllableIndex(syllables, 2_500))
        assertEquals(1, appleActiveSyllableIndex(syllables, 3_000))
        assertEquals(1, appleActiveSyllableIndex(syllables, 9_999))
    }

    @Test
    fun syllableProgressIsLinear() {
        val syllable = syl(1_000, 2_000)
        assertEquals(0f, appleSyllableProgress(syllable, 500), 0.001f)
        assertEquals(0.25f, appleSyllableProgress(syllable, 1_250), 0.001f)
        assertEquals(0.5f, appleSyllableProgress(syllable, 1_500), 0.001f)
        assertEquals(0.75f, appleSyllableProgress(syllable, 1_750), 0.001f)
        assertEquals(1f, appleSyllableProgress(syllable, 2_000), 0.001f)
        assertEquals(1f, appleSyllableProgress(syllable, 2_500), 0.001f)
    }

    @Test
    fun zeroDurationSyllableIsInstant() {
        val syllable = syl(1_000, 1_000)
        assertEquals(0f, appleSyllableProgress(syllable, 999), 0.001f)
        assertEquals(1f, appleSyllableProgress(syllable, 1_000), 0.001f)
    }

    @Test
    fun syllableCharRangesMatchSpaceSeparatedWords() {
        val syllables = listOf(sylText("la"), sylText("la"))
        assertEquals(
            listOf(AppleCharRange(0, 2), AppleCharRange(3, 5)),
            appleSyllableCharRanges(syllables, "la la"),
        )
    }

    @Test
    fun syllableCharRangesShiftForLeadingSpace() {
        val syllables = listOf(sylText(" la"))
        assertEquals(
            listOf(AppleCharRange(-1, 2)),
            appleSyllableCharRanges(syllables, "la"),
        )
    }

    @Test
    fun syllableCharRangesRejectMismatchedText() {
        val syllables = listOf(sylText("la"), sylText("la"))
        assertEquals(emptyList<AppleCharRange>(), appleSyllableCharRanges(syllables, "different"))
    }
}
