package com.tvware.launcher.ui.screens

import com.tvware.launcher.data.LyricSyllable
import kotlin.math.max

internal data class AppleCharRange(val start: Int, val end: Int)

internal fun appleSyllableCharRanges(
    syllables: List<LyricSyllable>,
    text: String,
): List<AppleCharRange> {
    if (syllables.isEmpty()) return emptyList()
    val builder = StringBuilder()
    val ranges = ArrayList<AppleCharRange>(syllables.size)
    syllables.forEachIndexed { index, syllable ->
        val start = builder.length
        builder.append(syllable.text)
        ranges += AppleCharRange(start, builder.length)
        if (!syllable.isPartOfWord && index < syllables.lastIndex) builder.append(' ')
    }
    if (builder.toString().trim() != text) return emptyList()
    val leading = builder.length - builder.trimStart().length
    return if (leading == 0) ranges else ranges.map { AppleCharRange(it.start - leading, it.end - leading) }
}

internal fun appleActiveSyllableIndex(syllables: List<LyricSyllable>, positionMs: Long): Int {
    var active = -1
    for (i in syllables.indices) {
        if (syllables[i].startMs <= positionMs) active = i else break
    }
    return active
}

/**
 * The contiguous word that contains [activeIndex]. A syllable with
 * `isPartOfWord = false` starts a new word; following `true` syllables attach to it.
 */
internal fun appleWordSyllableRange(syllables: List<LyricSyllable>, activeIndex: Int): IntRange {
    if (activeIndex !in syllables.indices) return IntRange.EMPTY
    var start = activeIndex
    while (start > 0 && syllables[start].isPartOfWord) start--
    var end = activeIndex
    while (end + 1 < syllables.size && syllables[end + 1].isPartOfWord) end++
    return start..end
}

internal fun appleSyllableProgress(syllable: LyricSyllable, positionMs: Long): Float {
    val duration = syllable.endMs - syllable.startMs
    if (duration <= 0L) return if (positionMs >= syllable.startMs) 1f else 0f
    // Linear: the wipe must track the sung audio; smoothstep's slow start reads as a lag.
    return ((positionMs - syllable.startMs).toFloat() / duration).coerceIn(0f, 1f)
}

internal fun appleGlowIntensity(syllable: LyricSyllable, positionMs: Long, tailMs: Long): Float {
    val duration = syllable.endMs - syllable.startMs
    if (duration <= 0L) return 0f
    val start = syllable.startMs
    val end = syllable.endMs
    val riseMs = max(1L, (duration * 0.2f).toLong())
    val fallStart = max(start + riseMs, end - (duration * 0.25f).toLong())
    val tailEnd = end + tailMs
    val envelope = when {
        positionMs < start || positionMs > tailEnd -> 0f
        positionMs < start + riseMs -> (positionMs - start).toFloat() / riseMs
        positionMs <= fallStart -> 1f
        else -> 1f - (positionMs - fallStart).toFloat() / (tailEnd - fallStart)
    }
    val shortScale = (duration / 200f).coerceIn(0.35f, 1f)
    return (envelope.coerceIn(0f, 1f)) * shortScale
}
