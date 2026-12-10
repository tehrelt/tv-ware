package com.tvware.launcher.ui.screens

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import com.tvware.launcher.data.LyricsData
import com.tvware.launcher.data.LyricsIdleGap
import com.tvware.launcher.data.LyricsSyncType
import com.tvware.launcher.data.MediaSessionInfo
import com.tvware.launcher.data.computePlaybackPositionMs
import com.tvware.launcher.data.findActiveLyricGroup
import com.tvware.launcher.data.findLyricsIdleGap
import kotlinx.coroutines.delay

@Stable
internal class LyricsPlaybackClock(
    val positionMs: LongState,
    val lineIndex: IntState,
    val backgroundLines: State<List<Int>>,
    val parallelLineIndex: IntState,
    val nextLineIndex: IntState,
    val idleGap: State<LyricsIdleGap?>,
)

@Composable
internal fun rememberLyricsPlaybackClock(
    lyrics: LyricsData,
    media: MediaSessionInfo,
    isVisible: Boolean,
    syncOffsetMs: Int,
): LyricsPlaybackClock {
    val positionKeys = listOf(
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    )
    val initialPositionMs = remember(lyrics.trackId, positionKeys) {
        computePlaybackPositionMs(
            positionMs = media.positionMs,
            durationMs = media.durationMs,
            playbackSpeed = media.playbackSpeed,
            lastUpdateElapsedMs = media.positionUpdateTimeMs,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            isPlaying = media.isPlaying,
            offsetMs = syncOffsetMs.toLong(),
        )
    }
    val position = remember(lyrics.trackId, positionKeys) {
        mutableLongStateOf(initialPositionMs)
    }
    val initialGroup = remember(lyrics.trackId, lyrics.syncType, lyrics.lines, initialPositionMs) {
        findActiveLyricGroup(lyrics.lines, initialPositionMs, lyrics.syncType)
    }
    val lineIndex = remember(
        lyrics.trackId,
        lyrics.syncType,
        lyrics.lines,
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    ) {
        mutableIntStateOf(initialGroup.primaryIndex)
    }
    val backgroundLines = remember(
        lyrics.trackId,
        lyrics.syncType,
        lyrics.lines,
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    ) {
        mutableStateOf(initialGroup.backgroundIndices)
    }
    val parallelLineIndex = remember(
        lyrics.trackId,
        lyrics.syncType,
        lyrics.lines,
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    ) {
        mutableIntStateOf(initialGroup.parallelIndex)
    }
    val nextLineIndex = remember(
        lyrics.trackId,
        lyrics.syncType,
        lyrics.lines,
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    ) {
        mutableIntStateOf(initialGroup.nextIndex)
    }
    val idleGap = remember(
        lyrics.trackId,
        lyrics.syncType,
        lyrics.lines,
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    ) {
        mutableStateOf(findLyricsIdleGap(lyrics.lines, position.longValue, lyrics.syncType))
    }

    LaunchedEffect(
        lyrics.trackId,
        lyrics.syncType,
        lyrics.lines,
        isVisible,
        media.sessionKey,
        media.isPlaying,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        syncOffsetMs,
    ) {
        while (isVisible && media.isPlaying) {
            position.longValue = computePlaybackPositionMs(
                positionMs = media.positionMs,
                durationMs = media.durationMs,
                playbackSpeed = media.playbackSpeed,
                lastUpdateElapsedMs = media.positionUpdateTimeMs,
                nowElapsedMs = SystemClock.elapsedRealtime(),
                isPlaying = true,
                offsetMs = syncOffsetMs.toLong(),
            )
            val group = findActiveLyricGroup(lyrics.lines, position.longValue, lyrics.syncType)
            if (group.primaryIndex != lineIndex.intValue) lineIndex.intValue = group.primaryIndex
            if (group.backgroundIndices != backgroundLines.value) {
                backgroundLines.value = group.backgroundIndices
            }
            if (group.parallelIndex != parallelLineIndex.intValue) {
                parallelLineIndex.intValue = group.parallelIndex
            }
            if (group.nextIndex != nextLineIndex.intValue) nextLineIndex.intValue = group.nextIndex
            val gap = findLyricsIdleGap(lyrics.lines, position.longValue, lyrics.syncType)
            if (gap != idleGap.value) idleGap.value = gap
            if (lyrics.syncType == LyricsSyncType.SYLLABLE) {
                withFrameNanos { }
            } else {
                delay(32L)
            }
        }
    }

    return LyricsPlaybackClock(
        position,
        lineIndex,
        backgroundLines,
        parallelLineIndex,
        nextLineIndex,
        idleGap,
    )
}
