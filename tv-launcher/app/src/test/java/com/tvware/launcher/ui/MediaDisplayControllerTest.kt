package com.tvware.launcher.ui

import com.tvware.launcher.data.CrossfadeEvent
import com.tvware.launcher.data.LyricsState
import com.tvware.launcher.data.MediaSessionInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaDisplayControllerTest {

    @Test
    fun holdsPreviousTrackForTheConfiguredCrossfade() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay)
        val old = media("Old")
        val next = media("Next")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(old, next, 5_000))
        assertEquals("Old", controller.state.value.media?.title)
        assertEquals("Next", controller.state.value.nextMedia?.title)
        assertEquals(5_000L, controller.state.value.transitionMs)

        controller.onMedia(next, LyricsState.NotFound)
        assertEquals("Old", controller.state.value.media?.title)

        delay.release()
        assertEquals("Next", controller.state.value.media?.title)
        assertNull(controller.state.value.nextMedia)
        assertEquals(5_000L, controller.state.value.transitionMs)
        scope.cancel()
    }

    @Test
    fun manualSkipDuringHoldSwitchesImmediately() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay)
        val old = media("Old")
        val next = media("Next")
        val third = media("Third")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(old, next, 5_000))
        controller.onMedia(third, LyricsState.NotFound)

        assertEquals("Third", controller.state.value.media?.title)
        assertEquals(1_200L, controller.state.value.transitionMs)
        scope.cancel()
    }

    @Test
    fun zeroSecondsNeverHolds() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay, seconds = 0)
        val old = media("Old")
        val next = media("Next")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(old, next, 5_000))
        controller.onMedia(next, LyricsState.NotFound)

        assertEquals("Next", controller.state.value.media?.title)
        assertTrue(delay.requested.isEmpty())
        assertEquals(0L, controller.state.value.transitionMs)
        scope.cancel()
    }

    @Test
    fun manualTrackChangeDissolvesArtworkBriefly() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay)
        val old = media("Old")
        val next = media("Next")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onMedia(next, LyricsState.NotFound)

        assertEquals("Next", controller.state.value.media?.title)
        assertEquals(1_200L, controller.state.value.transitionMs)
        scope.cancel()
    }

    @Test
    fun pauseDuringHoldSwitchesImmediately() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay)
        val old = media("Old")
        val next = media("Next")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(old, next, 5_000))
        controller.onMedia(next.copy(isPlaying = false, isPaused = true), LyricsState.NotFound)

        assertEquals("Next", controller.state.value.media?.title)
        assertEquals(1_200L, controller.state.value.transitionMs)
        scope.cancel()
    }

    @Test
    fun secondCrossfadeRestartsTheHoldFromTheLatestTrack() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay)
        val old = media("Old")
        val next = media("Next")
        val afterNext = media("After")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(old, next, 5_000))
        controller.onMedia(next, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(next, afterNext, 4_000))
        controller.onMedia(afterNext, LyricsState.NotFound)

        assertEquals("Next", controller.state.value.media?.title)
        delay.release()
        assertEquals("After", controller.state.value.media?.title)
        scope.cancel()
    }

    @Test
    fun loadingLyricsDoNotFlashAtTheEndOfTheHold() {
        val delay = ManualDelay()
        val (controller, scope) = controller(delay)
        val old = media("Old")
        val next = media("Next")

        controller.onMedia(old, LyricsState.NotFound)
        controller.onCrossfade(CrossfadeEvent(old, next, 5_000))
        controller.onMedia(next, LyricsState.Loading)

        delay.release()
        assertEquals("Old", controller.state.value.media?.title)
        assertEquals(listOf(5_000L, 2_000L), delay.requested)

        controller.onMedia(next, LyricsState.NotFound)
        assertEquals("Next", controller.state.value.media?.title)
        assertEquals(LyricsState.NotFound, controller.state.value.lyrics)
        scope.cancel()
    }

    private fun controller(
        delay: ManualDelay,
        seconds: Int = 5,
    ): Pair<MediaDisplayController, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        return MediaDisplayController(scope, { seconds }, delay::await) to scope
    }

    private fun media(title: String, playing: Boolean = true): MediaSessionInfo =
        MediaSessionInfo(
            sessionKey = "session",
            packageName = "com.spotify.tv.android",
            appLabel = "Spotify",
            title = title,
            artist = "Artist",
            album = "Album",
            isPlaying = playing,
            isPaused = !playing,
            durationMs = 180_000L,
            positionMs = 0L,
            playbackSpeed = if (playing) 1f else 0f,
            positionUpdateTimeMs = 0L,
            canPlayPause = true,
            canSkipPrevious = true,
            canSkipNext = true,
        )

    private class ManualDelay {
        val requested = mutableListOf<Long>()
        private var gate = CompletableDeferred<Unit>()

        suspend fun await(ms: Long) {
            requested += ms
            gate.await()
        }

        fun release() {
            val current = gate
            gate = CompletableDeferred()
            current.complete(Unit)
        }
    }
}
