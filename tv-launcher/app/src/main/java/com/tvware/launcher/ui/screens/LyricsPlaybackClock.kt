package com.tvware.launcher.ui.screens

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import com.tvware.launcher.data.LyricsData
import com.tvware.launcher.data.LyricsSyncType
import com.tvware.launcher.data.MediaSessionInfo
import com.tvware.launcher.data.computePlaybackPositionMs
import com.tvware.launcher.data.findActiveLyricLineIndex
import com.tvware.launcher.data.findParallelLyricLineIndex
import kotlinx.coroutines.delay

@Stable
internal class LyricsPlaybackClock(
    val positionMs: LongState,
    val lineIndex: IntState,
    val parallelLineIndex: IntState,
)

@Composable
internal fun rememberLyricsPlaybackClock(
    lyrics: LyricsData,
    media: MediaSessionInfo,
    isVisible: Boolean,
    syncOffsetMs: Int,
): LyricsPlaybackClock {
    val position = remember(
        lyrics.trackId,
        media.sessionKey,
        media.positionMs,
        media.positionUpdateTimeMs,
        media.playbackSpeed,
        media.durationMs,
        media.isPlaying,
        syncOffsetMs,
    ) {
        mutableLongStateOf(
            computePlaybackPositionMs(
                positionMs = media.positionMs,
                durationMs = media.durationMs,
                playbackSpeed = media.playbackSpeed,
                lastUpdateElapsedMs = media.positionUpdateTimeMs,
                nowElapsedMs = SystemClock.elapsedRealtime(),
                isPlaying = media.isPlaying,
                offsetMs = syncOffsetMs.toLong(),
            ),
        )
    }
    val initialPrimary = findActiveLyricLineIndex(lyrics.lines, position.longValue, lyrics.syncType)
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
        mutableIntStateOf(initialPrimary)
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
        mutableIntStateOf(
            findParallelLyricLineIndex(lyrics.lines, position.longValue, initialPrimary, lyrics.syncType),
        )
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
            val nextIndex = findActiveLyricLineIndex(lyrics.lines, position.longValue, lyrics.syncType)
            if (nextIndex != lineIndex.intValue) lineIndex.intValue = nextIndex
            val nextParallel = findParallelLyricLineIndex(lyrics.lines, position.longValue, nextIndex, lyrics.syncType)
            if (nextParallel != parallelLineIndex.intValue) parallelLineIndex.intValue = nextParallel
            if (lyrics.syncType == LyricsSyncType.SYLLABLE) {
                withFrameNanos { }
            } else {
                delay(32L)
            }
        }
    }

    return LyricsPlaybackClock(position, lineIndex, parallelLineIndex)
}
