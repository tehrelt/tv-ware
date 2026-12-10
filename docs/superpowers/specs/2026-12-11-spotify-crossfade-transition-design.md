# Spotify crossfade transition — design

Date: 2026-12-11. Status: approved.

## Intent

When Spotify automatically crossfades into the next track, the media screen
should transition with the audio instead of switching instantly. The user
sets the crossfade duration in the launcher settings to the same value as in
Spotify, so the timing is exact.

## Behaviour

- New web setting "Кроссфейд Spotify, с" (0–12, default 0). `0` keeps the
  current instant behaviour.
- A transition only happens for an automatic crossfade. The existing
  detection stays: the old track must still be playing and have 2–15 s left.
  Manual next/prev skips, pauses and non-Spotify sessions switch instantly.
- During the crossfade (`N` seconds):
  - the artwork card crossfades to the next track's artwork over `N`;
  - the fluid backdrop follows the next artwork with its normal palette blend;
  - title, progress and lyrics stay on the old track; the old lyrics clock
    keeps playing; the next lyrics load in the background.
- At the end of `N`, the title and lyrics switch to the new track with the
  existing short crossfades. If the new lyrics are still loading, the old
  lyrics stay visible for up to 2 s instead of flashing the loading panel.
- A second track change, a manual skip or a pause during the hold cancels it
  and switches immediately. The hold also ends immediately when the session
  disappears or the media screen is disabled.

## Implementation shape

- `MediaState.kt`: `crossfadeOverlapMs(previous, current, now)` returns the
  estimated overlap (2–15 s) or null; `crossfadeResyncDelayMs` reuses it.
- `MediaMonitor`: emits `CrossfadeEvent(previous, current, overlapMs)` when
  the existing crossfade detection fires, before publishing the new state.
- `LauncherPreferences`: `spotifyCrossfadeSeconds` with DataStore key,
  range 0–12; exposed in `WebSettingsSnapshot`/`WebSettingsPatch` and the web
  page next to the lyrics sync offset.
- `MediaDisplayController` (View layer, coroutine-scope based): consumes
  active media, lyrics and `CrossfadeEvent`; exposes
  `StateFlow<MediaDisplayState>` with display media, display lyrics, next
  artwork and transition duration. Holding uses a cancellable `delay`; it
  keeps the last ready lyrics per track to avoid the Loading race.
- `LauncherViewModel`: feeds the controller, uses its display state for
  `mediaState`/`lyricsState`, and exposes the next artwork and transition
  duration. `MediaScreen`/`HomeScreen` pass them through.
- `MediaArtworkCard`: accepts an artwork crossfade duration; the card uses
  the next artwork during a transition and the normal 450 ms otherwise.
- Tests: overlap detection, crossfade delay, display controller (hold,
  switch, manual skip, pause, zero, second transition, lyrics grace).

## Non-goals

- Reading Spotify's crossfade setting automatically (not exposed).
- Transitioning the home-screen media chip independently; it follows the
  same display state as the media screen.
- Changing the existing post-crossfade pause/play resync.
