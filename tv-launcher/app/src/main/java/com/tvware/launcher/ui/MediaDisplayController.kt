package com.tvware.launcher.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.tvware.launcher.data.CrossfadeEvent
import com.tvware.launcher.data.LyricsState
import com.tvware.launcher.data.MediaSessionInfo
import com.tvware.launcher.data.isSameMediaTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
data class MediaDisplayState(
    val media: MediaSessionInfo? = null,
    val lyrics: LyricsState = LyricsState.Idle,
    val nextArtwork: ImageBitmap? = null,
    val nextMedia: MediaSessionInfo? = null,
    val transitionMs: Long = 0L,
)

internal fun mediaContentKey(media: MediaSessionInfo): String =
    media.mediaId?.takeIf { it.isNotBlank() }
        ?: "${media.title}|${media.artist}|${media.album}"

/**
 * Keeps the old track on screen while Spotify's automatic crossfade plays, then
 * switches to the new track. The next artwork is exposed during the hold so the
 * cover can dissolve over the configured crossfade duration.
 */
internal class MediaDisplayController(
    private val scope: CoroutineScope,
    private val crossfadeSeconds: () -> Int,
    private val delayMs: suspend (Long) -> Unit = { delay(it) },
) {
    private val _state = MutableStateFlow(MediaDisplayState())
    val state: StateFlow<MediaDisplayState> = _state.asStateFlow()

    private var activeMedia: MediaSessionInfo? = null
    private var activeLyrics: LyricsState = LyricsState.Idle
    private var lastDisplayedKey: String? = null
    private val settledLyrics = object : LinkedHashMap<String, LyricsState>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsState>?): Boolean =
            size > READY_LYRICS_CACHE
    }
    private var hold: Hold? = null
    private var holdJob: Job? = null
    private var graceJob: Job? = null
    private var holdExpired = false

    private data class Hold(
        val previousKey: String,
        val targetKey: String,
        val nextMedia: MediaSessionInfo,
        val nextArtwork: ImageBitmap?,
    )

    fun onMedia(media: MediaSessionInfo?, lyrics: LyricsState) {
        activeMedia = media
        activeLyrics = lyrics
        if (media != null && lyrics !is LyricsState.Loading) {
            settledLyrics[mediaContentKey(media)] = lyrics
        }

        val currentHold = hold
        if (currentHold == null) {
            val key = media?.let(::mediaContentKey)
            val sameTrack = key != null && key == lastDisplayedKey
            val keepTransition = sameTrack && _state.value.transitionMs > 0L
            val trackChanged = lastDisplayedKey != null && key != null && key != lastDisplayedKey
            val transitionMs = when {
                keepTransition -> _state.value.transitionMs
                trackChanged -> manualArtworkTransitionMs()
                else -> 0L
            }
            val fallbackArtwork = if (keepTransition) {
                _state.value.nextArtwork ?: _state.value.media?.artwork
            } else {
                _state.value.media?.artwork
            }
            _state.value = MediaDisplayState(
                media = media,
                lyrics = lyrics,
                nextArtwork = media?.artwork ?: fallbackArtwork,
                transitionMs = transitionMs,
            )
            lastDisplayedKey = key
            return
        }
        if (media == null || !media.isPlaying) {
            finishHold(force = true)
            return
        }
        val key = mediaContentKey(media)
        if (key == currentHold.targetKey) {
            if (holdExpired) {
                if (lyrics !is LyricsState.Loading) {
                    finishHold(force = true, keepArtworkTransition = true)
                }
            } else {
                val artwork = media.artwork ?: currentHold.nextArtwork
                val displayed = _state.value.nextMedia
                if (artwork !== _state.value.nextArtwork || displayed == null || !isSameMediaTrack(displayed, media)) {
                    _state.value = _state.value.copy(nextArtwork = artwork, nextMedia = media)
                }
            }
            return
        }
        if (key != currentHold.previousKey) {
            // A third track means a manual skip (or a new session): stop holding.
            finishHold(force = true)
        } else if (media.positionMs <= PREVIOUS_RESTART_TOLERANCE_MS) {
            // Skipping back to the old track restarts it; do not keep holding the
            // track the user left.
            finishHold(force = true)
        }
    }

    fun onCrossfade(event: CrossfadeEvent) {
        val seconds = crossfadeSeconds().coerceIn(0, MAX_CROSSFADE_SECONDS)
        if (seconds <= 0) return

        val previousKey = mediaContentKey(event.previous)
        val target = activeMedia?.takeIf { mediaContentKey(it) == mediaContentKey(event.current) }
            ?: event.current
        val previous = _state.value.media?.takeIf { mediaContentKey(it) == previousKey }
            ?: event.previous
        val previousLyrics = settledLyrics[previousKey] ?: _state.value.lyrics
        val previousArtwork = _state.value.media?.artwork ?: _state.value.nextArtwork
        val nextArtwork = target.artwork ?: previousArtwork

        clearHold()
        hold = Hold(
            previousKey = previousKey,
            targetKey = mediaContentKey(event.current),
            nextMedia = target,
            nextArtwork = nextArtwork,
        )
        holdExpired = false
        lastDisplayedKey = null
        _state.value = MediaDisplayState(
            media = previous,
            lyrics = previousLyrics,
            nextArtwork = nextArtwork,
            nextMedia = target,
            transitionMs = seconds * 1_000L,
        )
        holdJob = scope.launch {
            delayMs(seconds * 1_000L)
            holdJob = null
            finishHold(force = false, keepArtworkTransition = true)
        }
    }

    private fun finishHold(force: Boolean, keepArtworkTransition: Boolean = false) {
        if (hold == null) return
        if (!force && activeLyrics is LyricsState.Loading) {
            holdExpired = true
            if (graceJob == null) {
                graceJob = scope.launch {
                    delayMs(LYRICS_GRACE_MS)
                    graceJob = null
                    finishHold(force = true, keepArtworkTransition = true)
                }
            }
            return
        }

        clearHold()
        val media = activeMedia
        lastDisplayedKey = media?.let(::mediaContentKey)
        val artwork = media?.artwork ?: _state.value.nextArtwork ?: _state.value.media?.artwork
        val transitionMs = when {
            media == null -> 0L
            keepArtworkTransition -> configuredTransitionMs()
            else -> manualArtworkTransitionMs()
        }
        _state.value = MediaDisplayState(
            media = media,
            lyrics = if (media == null) LyricsState.Idle else activeLyrics,
            nextArtwork = artwork,
            transitionMs = transitionMs,
        )
    }

    private fun configuredTransitionMs(): Long =
        crossfadeSeconds().coerceIn(0, MAX_CROSSFADE_SECONDS) * 1_000L

    private fun manualArtworkTransitionMs(): Long =
        if (configuredTransitionMs() > 0L) MANUAL_ARTWORK_TRANSITION_MS else 0L

    private fun clearHold() {
        holdJob?.cancel()
        holdJob = null
        graceJob?.cancel()
        graceJob = null
        hold = null
        holdExpired = false
    }

    private companion object {
        const val READY_LYRICS_CACHE = 3
        const val MAX_CROSSFADE_SECONDS = 12
        const val LYRICS_GRACE_MS = 2_000L
        const val PREVIOUS_RESTART_TOLERANCE_MS = 3_000L
        const val MANUAL_ARTWORK_TRANSITION_MS = 1_200L
    }
}
