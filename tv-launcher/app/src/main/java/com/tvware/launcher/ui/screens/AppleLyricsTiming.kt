package com.tvware.launcher.ui.screens

import com.tvware.launcher.data.LyricSyllable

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

internal fun appleSyllableProgress(syllable: LyricSyllable, positionMs: Long): Float {
    val duration = syllable.endMs - syllable.startMs
    if (duration <= 0L) return if (positionMs >= syllable.startMs) 1f else 0f
    // Linear: the wipe must track the sung audio; smoothstep's slow start reads as a lag.
    return ((positionMs - syllable.startMs).toFloat() / duration).coerceIn(0f, 1f)
}
