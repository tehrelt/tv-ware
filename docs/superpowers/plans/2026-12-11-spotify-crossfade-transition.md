# Spotify Crossfade Transition Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the media screen transition follow Spotify's automatic crossfade using a user-configured duration, without flashing or switching early.

**Architecture:** Detect the automatic crossfade in `MediaMonitor` and emit an event with the estimated overlap. A `MediaDisplayController` holds the old media/lyrics for the configured duration, exposes the next artwork for an N-second cover crossfade, then switches the title/lyrics with short animations. A web setting stores the Spotify crossfade seconds.

**Tech Stack:** Kotlin, Jetpack Compose, DataStore, Kotlin coroutines/StateFlow, JUnit.

**Spec:** `docs/superpowers/specs/2026-12-11-spotify-crossfade-transition-design.md`

## Global Constraints

- Crossfade setting range: 0–12 seconds, default 0; 0 keeps the instant behaviour.
- Transition only for an automatic crossfade (old track playing, 2–15 s left); manual skips and pauses switch immediately.
- The new lyrics load during the hold; the old lyrics stay visible up to 2 s if the new lyrics are still loading.
- Do not change the existing post-crossfade pause/play resync.
- Android versionCode/versionName come from `-PlauncherBuildNumber`; commit `tv-launcher/version.txt` after a local build.

## Review Focus

- A manual skip while a crossfade hold is active must switch immediately, not after the remaining delay.
- Pausing the new track during the hold must not leave the old screen stuck.
- A second automatic crossfade during a hold must restart the hold for the newest pair.
- Lyrics arriving late must not flash the loading panel at the end of the hold.
- A changed artwork aspect during the hold must not resize the card before the switch.

---

### Task 1: Overlap detection and crossfade event

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/data/MediaState.kt`
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/data/MediaMonitor.kt`
- Test: `tv-launcher/app/src/test/java/com/tvware/launcher/data/MediaStateTest.kt`

**Interfaces:**
- Produces: `fun crossfadeOverlapMs(previous: MediaSessionInfo, current: MediaSessionInfo, nowElapsedMs: Long): Long?`
- Produces: `data class CrossfadeEvent(val previous: MediaSessionInfo, val current: MediaSessionInfo, val overlapMs: Long)`
- Produces: `val MediaMonitor.crossfades: SharedFlow<CrossfadeEvent>`

- [ ] Add `crossfadeOverlapMs` and make `crossfadeResyncDelayMs` use it.
- [ ] Emit `CrossfadeEvent` from `trackCrossfadeTransition` before scheduling the resync.
- [ ] Test overlap accepted in 2–15 s, rejected for manual skips/other sessions.

### Task 2: Crossfade seconds setting

**Files:**
- Modify: `LauncherPreferences.kt`, `WebSettingsServer.kt`, `WebSettingsHtml.kt`, `LauncherViewModel.kt`
- Test: `WebSettingsServerTest.kt`

**Interfaces:**
- Produces: `LauncherSettings.spotifyCrossfadeSeconds: Int` (0–12).
- Produces: `WebSettingsSnapshot.spotifyCrossfadeSeconds`, `WebSettingsPatch.spotifyCrossfadeSeconds`.

- [ ] Add the DataStore key and setter.
- [ ] Include the field in the snapshot/patch JSON and the web form.
- [ ] Update the settings tests.

### Task 3: Media display controller

**Files:**
- Create: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/MediaDisplayController.kt`
- Test: `tv-launcher/app/src/test/java/com/tvware/launcher/ui/MediaDisplayControllerTest.kt`

**Interfaces:**
- Produces: `MediaDisplayState(media, lyrics, nextArtwork, transitionMs)` and `MediaDisplayController(scope, crossfadeSeconds, onState)`.
- Consumes: `MediaSessionInfo`, `LyricsState`, `CrossfadeEvent`.

- [ ] Hold the old media/lyrics for N when an event arrives and N > 0.
- [ ] Expose the new artwork and duration for the card crossfade.
- [ ] Switch immediately on manual skip, pause, null session, N = 0, or a second event.
- [ ] Keep the old lyrics up to 2 s while the new lyrics are Loading.
- [ ] Unit-test all branches with a test dispatcher.

### Task 4: Wire the controller into the UI state

**Files:**
- Modify: `LauncherViewModel.kt`, `LauncherUiState` fields.

- [ ] Feed active media/lyrics and crossfade events into the controller.
- [ ] Use the display state for `mediaState`/`lyricsState`; expose `mediaTransitionArtwork`/`mediaTransitionMs`.
- [ ] Keep visibility checks on the active session.

### Task 5: Media screen transition

**Files:**
- Modify: `MediaScreen.kt`, `HomeScreen.kt`

- [ ] Pass the next artwork and duration to `MediaScreen`.
- [ ] Crossfade the card image over N while keeping the old layout aspect.
- [ ] Use the next artwork for the fluid backdrop.
- [ ] Keep title/progress/lyrics on the display media.

### Task 6: Verification

- [ ] Run `:app:testDebugUnitTest`.
- [ ] Build release with `-PlauncherBuildNumber=72`, install on the TV.
- [ ] Set the crossfade seconds via web settings and verify a real Spotify crossfade: old lyrics finish, cover dissolves over N, no loading flash, title/lyrics switch at the end.
- [ ] Verify a manual next switch is immediate.
