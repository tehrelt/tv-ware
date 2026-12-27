package com.tvware.launcher.ui.screens

import com.tvware.launcher.data.LyricLine
import com.tvware.launcher.data.LyricSyllable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AppleLyricsSpringTest {
    private fun line(
        text: String,
        start: Long,
        end: Long,
        background: Boolean = false,
        opposite: Boolean = false,
    ) = LyricLine(
        text = text,
        startMs = start,
        endMs = end,
        isOppositeAligned = opposite,
        isBackground = background,
    )

    @Test
    fun rowsAttachBackgroundsToThePreviousLead() {
        val rows = buildAppleLyricRows(
            listOf(
                line("lead", 0, 1_000),
                line("bg one", 1_000, 2_000, background = true),
                line("bg two", 2_000, 3_000, background = true),
                line("reply", 3_000, 4_000, opposite = true),
            ),
        )

        assertEquals(listOf(0, 3), rows.map { it.id })
        assertEquals(2, rows[0].backgrounds.size)
        assertEquals("bg two", rows[0].backgrounds[1].text)
        assertEquals(0, rows[1].backgrounds.size)
    }

    @Test
    fun leadingBackgroundWithoutLeadIsIgnored() {
        val rows = buildAppleLyricRows(
            listOf(
                line("orphan bg", 0, 1_000, background = true),
                line("lead", 1_000, 2_000),
            ),
        )

        assertEquals(listOf(1), rows.map { it.id })
        assertEquals(0, rows[0].backgrounds.size)
    }

    @Test
    fun visualsFadeAndBlurWithDistance() {
        val active = appleLineVisuals(0)
        val near = appleLineVisuals(1)
        val far = appleLineVisuals(3)

        assertEquals(1f, active.alpha, 0.0001f)
        assertEquals(1f, active.scale, 0.0001f)
        assertEquals(0f, active.blurDp, 0.0001f)
        assertTrue(near.alpha < active.alpha)
        assertTrue(far.alpha < near.alpha)
        assertTrue(near.scale < active.scale)
        assertTrue(far.blurDp > near.blurDp)
        assertEquals(appleLineVisuals(4), appleLineVisuals(10))
    }

    @Test
    fun staggerGrowsAndIsCapped() {
        assertEquals(0, appleStaggerDelayMs(0))
        assertEquals(35, appleStaggerDelayMs(1))
        assertEquals(105, appleStaggerDelayMs(3))
        assertEquals(140, appleStaggerDelayMs(4))
        assertEquals(140, appleStaggerDelayMs(50))
    }

    @Test
    fun glowGrowsWhileSyllableIsHeld() {
        assertEquals(0f, appleSustainFraction(0), 0.0001f)
        assertEquals(0f, appleSustainFraction(-500), 0.0001f)
        assertTrue(appleSustainFraction(300) > appleSustainFraction(100))
        assertEquals(1f, appleSustainFraction(600), 0.0001f)
        assertEquals(1f, appleSustainFraction(5_000), 0.0001f)
    }

    @Test
    fun previousLineKeepsAnimatingThroughItsTail() {
        val line = LyricLine(
            text = "hello",
            startMs = 1_000,
            endMs = 4_000,
            syllables = listOf(LyricSyllable("hello", false, 3_900, 4_800)),
        )

        val tailEnd = appleLineTailEndMs(line)
        assertEquals(5_300L, tailEnd)
        assertTrue(appleLineTailActive(tailEnd, 4_900))
        assertTrue(appleLineTailActive(tailEnd, 5_300))
        assertTrue(!appleLineTailActive(tailEnd, 5_301))
    }

    @Test
    fun plainLineHasNoTailAnimation() {
        val line = LyricLine(text = "plain", startMs = 0, endMs = 2_000)

        assertEquals(2_000L, appleLineTailEndMs(line))
    }

    @Test
    fun futureLineAnimatesOnceItsTimingStarts() {
        assertEquals(AppleLineRender.STATIC_DIM, appleEffectiveRender(AppleLineRender.STATIC_DIM, false))
        assertEquals(AppleLineRender.ANIMATED, appleEffectiveRender(AppleLineRender.STATIC_DIM, true))
        assertEquals(AppleLineRender.STATIC_BRIGHT, appleEffectiveRender(AppleLineRender.STATIC_BRIGHT, false))
        assertEquals(AppleLineRender.ANIMATED, appleEffectiveRender(AppleLineRender.ANIMATED, false))
        assertTrue(!appleLineStarted(5_000, 4_999))
        assertTrue(appleLineStarted(5_000, 5_000))
        assertTrue(appleLineStarted(5_000, 5_500))
    }

    @Test
    fun lineStartUsesEarliestSyllableTiming() {
        val earlySyllable = LyricLine(
            text = "hi",
            startMs = 2_000,
            endMs = 4_000,
            syllables = listOf(LyricSyllable("hi", false, 1_500, 2_000)),
        )
        val plain = LyricLine(text = "plain", startMs = 500, endMs = 1_000)

        assertEquals(1_500L, appleLineStartMs(earlySyllable))
        assertEquals(500L, appleLineStartMs(plain))
    }

    @Test
    fun springIsFasterForShortPhraseIntervals() {
        val fast = appleSpringStiffness(800)
        val slow = appleSpringStiffness(3_500)

        assertTrue(fast > slow)
        assertTrue(fast in 120f..180f)
        assertTrue(slow in 120f..180f)
    }

    @Test
    fun springConvergesWithoutVisibleBounce() {
        var position = 0f
        var velocity = 0f
        var maxPosition = 0f
        val dt = 1f / 60f
        repeat(600) {
            val (nextPosition, nextVelocity) = appleSpringStep(
                position = position,
                velocity = velocity,
                target = 100f,
                stiffness = 150f,
                dtSec = dt,
            )
            position = nextPosition
            velocity = nextVelocity
            maxPosition = maxOf(maxPosition, position)
        }

        assertEquals(100f, position, 0.5f)
        assertTrue(abs(velocity) < 1f)
        assertTrue("overshoot should stay subtle, was $maxPosition", maxPosition <= 100.5f)
    }
}
