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
import kotlinx.coroutines.delay

@Stable
internal class LyricsPlaybackClock(
    val positionMs: LongState,
    val lineIndex: IntState,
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
        mutableIntStateOf(
            findActiveLyricLineIndex(lyrics.lines, position.longValue, lyrics.syncType),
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
            if (lyrics.syncType == LyricsSyncType.SYLLABLE) {
                withFrameNanos { }
            } else {
                delay(32L)
            }
        }
    }

    return LyricsPlaybackClock(position, lineIndex)
}
