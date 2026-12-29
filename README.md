# LyricsGlow

Animated, word-by-word synced lyrics for Android — on your lock screen / always-on
display, in a floating bubble over any app, in a notification, and as a home-screen
widget. Works with Spotify, YouTube Music and any player that shows media controls.
**Everything is free: no account, no ads, no premium tier.**

LyricsGlow is an original, clean-room app built with the plain Android platform API
(Java, zero third-party libraries), so the APK stays tiny (~1–2 MB).

## Features

- **Lock-screen / AOD lyrics** — full-screen animated lyrics appear when the screen
  turns off while music plays (full-screen alert), tap a line to seek, tap the current
  line to close. Media controls + seek bar, digital clock, weather glance, your photo,
  blurred album-art background, adjustable AOD brightness, OLED pixel-shift.
- **Floating bubble** — draggable lyric card over any app; tap to shrink to a bubble,
  long-press to open the full-screen view; ✕ to dismiss.
- **Lyric notification** — current + next line in the shade, with prev/play/next actions.
- **Home-screen widget** — artwork + live lines (3 background styles), tap to open full-screen.
- **Quick-settings tiles** — “Floating lyrics” toggle and “Lock-screen lyrics” opener.
- **Lyrics sources, in priority order**
  1. Your own folder of `.lrc` / `.elrc` (word-timed) / `.srt` / `.txt` files
  2. On-device cache
  3. [LRCLIB](https://lrclib.net) (free community database), matched by title/artist/duration
- **Theme engine (all free)**
  - 14 gradient presets, custom RGB gradient, or album-art colors
  - 7 fonts, text-size slider
  - Word animations: Bounce, Karaoke sweep, Wave, Pulse, Glow, Fade, Basic
  - Line animations: Fade rise, Slide up, Pop in, None
  - Visualizers: Bars, Mirror, Wave, Dots, Radial, Spectrum (real FFT when mic permission
    is granted, otherwise beat-synthesized from playback position)
  - Backgrounds: blurred artwork, gradient, pure black (OLED)
- **Extras** — sync offset (±3 s), restrict-to-apps picker, lyric cache management,
  boot restore, in-app live demo preview.

## Setup (in-app checklist)

1. **Notification access** — lets LyricsGlow see what’s playing via Android media sessions.
2. **Display over other apps** — powers the floating bubble.
3. **Notifications** — the lyric notification.
4. **Full-screen alerts** (Android 14+) — lets lock-screen lyrics appear on screen-off.
5. **Battery optimization off** (recommended) — keeps lyrics running in the background.
6. Optional: microphone (real-audio visualizer), coarse location (weather glance).

Then press play in any music app and lock your phone.

> Lock-screen auto-launch uses a full-screen-intent alert, which is the standard
> mechanism on modern Android; behavior can vary by OEM/Android version. The floating
> bubble and notification always work once permissions are granted.

## Build

Pure platform Java — no AndroidX/Compose dependencies.

```bash
# Requirements: JDK 17, Android SDK platform 34 + build-tools 34
gradle assembleDebug   # app/build/outputs/apk/debug/app-debug.apk
gradle assembleRelease # signed with the debug key (personal sideload build)
```

CI builds on every push via GitHub Actions (`.github/workflows/build.yml`) and
publishes `LyricsGlow.apk` to the `apk-latest` GitHub Release.

## Project layout

| Path | What |
|---|---|
| `ui/LyricView.java` | The glowing lyric renderer (word timing, gradients, visualizers) |
| `ui/AodActivity.java` | Full-screen lock-screen lyric view |
| `ui/MainActivity.java` | Setup checklist + settings home |
| `ui/ThemingActivity.java` | Theme engine with live preview |
| `ui/OnboardingActivity.java` | 3-step first-run wizard |
| `player/MediaListenerService.java` | Reads playing media via media sessions |
| `service/LyricsService.java` | Foreground service: overlay, notification, screen-off AOD launch |
| `lyrics/` | LRC/ELRC/SRT/TXT parser + LRCLIB client + cache + local-folder matching |
| `widget/`, `tile/` | Home-screen widget + quick-settings tiles |

## Privacy

No analytics, no ads, no tracking, no account. Lyrics lookups send only the song
title, artist and duration to LRCLIB. Settings and cached lyrics stay on your phone.

## What's new in 1.1

- **Smarter online lyrics** — metadata cleaning (feat./remastered/live/...), several
  LRCLIB query variants, and scored candidate matching (title + artist + duration,
  synced lyrics preferred) so the right song's lyrics are picked more reliably
- **Deeper local detection** — your lyric folder is scanned recursively (2 levels)
  and files are also matched by their internal `[ti:]`/`[ar:]` tags when filenames
  are messy
- **Lyrics source badge** — Now Playing shows where lyrics came from
  (your files / cache / LRCLIB online / not found)
- **Lock-screen extras** — analog clock, album-art card, lyric alignment
  (center/left) and vertical position controls in the theme engine
- **10 fonts** (families + weights/styles), home widget visualizer bars and a
  fourth "my theme gradient" widget background

## What's new in 1.8 — the "downloaded but no lyrics" fix

Honest bug-fix release after on-phone testing found real defects:

- **Lyrics you downloaded now actually show.** The on-disk cache key included the track duration to the exact second, but bulk downloads read duration from MediaStore while playback reads it from the media session — routinely 1–2s apart, so the cache lookup missed and the app claimed "no lyrics" for songs it had already downloaded. Cache lookup is now tolerant (index search: same normalised title/artist, durations within 3s, bracketed suffixes like "(Official Audio)" ignored), with unit tests pinning the matcher.
- **Sync offsets no longer contaminate other songs.** Switching tracks used to copy the previous song's remembered offset into the global offset, so every following song inherited it. Per-song offsets are now layered properly, and the offset slider / tap-to-sync measure against the offset actually being applied.
- **Floating lyrics are smooth again.** The overlay was fed its playback position by a 120ms service tick (steppy sweep). It now reads the interpolated playback position directly each frame, like the lock screen.
- **Less lag + battery drain.** The ambient background no longer redraws the whole screen at 60fps forever when idle/frozen, and the expensive `setShadowLayer` text glow was removed from the per-word draw path.
- **Truthful empty states.** "Finding lyrics…" while searching, "No lyrics found — tap to pick a match" (opens the manual picker) when there really are none, instead of the same hint for every state.

## What's new in 1.7 — the watcher fix

- **Fixed a real bug**: Android forbids combining `setPersisted(true)` with a media-library content trigger, so the "new song" watcher job in 1.6 could never schedule (the error was swallowed). The watcher is now a separate, un-persisted job re-armed on boot, app start, service start and after every run; manual downloads use their own job ID so they never replace the watcher. Scheduling errors are logged, and a unit test now pins these scheduling rules in CI so the illegal combination cannot creep back.
- Fresh signing key rotated in; the build prints the signing-cert fingerprint when it restores the key from GitHub Secrets.

## What's new in 1.6 — Background downloads

- **Automatic lyrics now run as a persisted background job** (JobScheduler): new songs added to the device library are picked up automatically via a media-library content trigger, the job re-arms itself after every run and after reboot, respects Wi-Fi-only (rescheduling with backoff until Wi-Fi appears), and shows live progress in a notification.
- **Leaving the download screen no longer stops anything** — the job owns the work; the screen merely observes shared progress.
- Signing: fresh key rotated in; the build now prefers a key restored from **GitHub Secrets** (`SIGNING_KEYSTORE_B64` etc.) whenever those secrets exist, so the committed key copy can be deleted once secrets are set and the repo made private.

## What's new in 1.5 — Production hardening

- **Browsing**: drag scrolls the whole song with momentum, continues where the last drag ended, and glides home after 3 seconds. A long-press now only shares — it can never seek or close the screen.
- **Background freezes** while music is paused (colours flow again on play). Depth blur reworked to a downscale pass that shows on every device.
- **`[offset:]` tag fixed**: a positive offset now correctly shows lyrics earlier (both line and word tags).
- **Automatic lyrics**: scans your music library and downloads missing lyrics one song at a time (local files → saved → LRCLIB), with an optional Wi-Fi-only mode, live progress, cancel, a persistent **"Needs your pick"** list with later retries, and **export/import** of saved lyrics + chosen matches + sync offsets.
- **Loophole closures**: wrong-version (remix/live) matches are penalised by runtime; plain (unsynced) lyrics scroll steadily without fake word highlighting; no-internet is detected and retried automatically when the connection returns; fast skips can never show the previous song's lyrics; ads/jingles/podcasts are never searched; sync offset can be remembered **per Bluetooth device**; if your phone kills the background service, the app says so and deep-links the battery setting.
- **Opening/finale**: the album cover glides into the corner as the first line rises; the last line fades as colours flow into the next song.
- **Automated tests** for lyric-file reading (offset, word timing, SRT, plain) and song matching (Unicode titles) run in CI on every build.
- Fresh signing key rotated again (1.5 needs one clean install; updates install over forever after).

## What's new in 1.4 — Calm

A full redesign around one idea: the words are the star.

- **Calm palette**: pure black stage, warm white `#F5F3EE` sung words, 30% white unsung. No preset gradients in the text anymore — colour lives only in the background, sampled from your album art.
- **Living background**: large soft colour blobs from the artwork drift over 20–30s and crossfade over 800ms between songs. Or pure black.
- **Type**: Manrope (bundled), 32sp bold, left-aligned; Noto Nastaliq Urdu with right alignment for Arabic-script lyrics.
- **Motion**: spring scroll settling in ~500ms with a 40ms-per-line cascade; the soft light sweep rides one letter wide; sung words lift 2dp and stay; long held notes swell faintly; distant lines fade and blur slightly (Android 12+).
- **Gestures**: tap a line to jump, drag to browse (glides back after 3s), swipe sideways for prev/next song, long-press a line to share it as a clean card. Tap empty space to flash the controls (auto-hide 3s). Buttons shrink to 96% with a whisper of haptics.
- **Mini header**: album thumb + title shrink into the top corner once lyrics start.
- **Lock-screen care**: drifts the whole screen (burn-in), dims after 30s untouched, closes itself if music stays paused for 90s, and stops all animation when not visible.
- **Memory**: your chosen lyrics are cached per song (work offline), and your sync offset is remembered per song. Tap-to-sync and the manual match picker remain.
- **Bubble**: round album art that snaps to the screen edge; widget is art + current + next line only.
- **Setup**: one permission per screen, saying why it's needed, ticked once granted.
- Removed: visualizers, Bounce/Wave/Pulse effects, gradient presets and the font picker (the calm look is the signature now).
- Fresh signing key (the 1.3 key lived in public repo history; the new one replaces it — 1.4 needs one clean install, then updates install over forever).

## What's new in 1.3 — the motion & reliability pass

- **Frame-synced animation everywhere**: the lock screen, floating overlay and previews now render on `Choreographer` at your screen's real refresh rate (60/120Hz), and stop completely when paused/settled — no more 8–10fps polling loops.
- **One spring-driven lyric column**: lines slide as a single column with size + opacity easing by distance from the active line, instead of snapping between slots.
- **"Sweep" signature word effect**: a soft-edged band of light travels through each word as it's sung, leaving a fading glow. Bounce/Wave/Pulse were re-tuned to gentle amplitudes.
- **Breathing-dot instrumentals**: three dots breathe and fill with progress during instrumental gaps (no more ♪ glyphs).
- **Fixed the real-audio visualizer**: capture rate clamped to the device maximum with status checks, and FFT bytes handled as signed values (silence no longer looks like full volume).
- **Smarter matching**: Unicode-aware title/artist normalization (Urdu, Hindi, Korean, Japanese…), no more silently showing a wrong song's lyrics, and a **"Wrong lyrics? Pick another match"** list in the Now playing card.
- **Tap-to-sync**: tap along with the beat (4 taps) and LyricsGlow averages it into your sync offset automatically.
- **Lock-screen care**: OLED pixel shift now drifts the ENTIRE lock screen (clock, controls, lyrics), and the frame loop fully stops when paused.
- **Fixed signing key**: every build is signed with the same release key (`signing/`), so updates always install over the previous APK.
- **Translations**: optional translated line under the current lyric (10 target languages).
- Android 14+ full-screen-alert permission explained in plain language with a one-tap deep link.

## What's new in 1.2

- **±5 second sync nudge**
- **Lyrics script preference** — Auto, Romanised, Hindi, Japanese, Korean,
  Chinese, Russian or Arabic; online candidates are scored toward your script
- **Google Fonts** — 12 downloadable fonts (Poppins, Montserrat, Bebas Neue, ...)
  joining the 10 built-in families (22 total)
- **Smooth scroll** line animation; Wipe / Colour Fade word effects renamed to match
- **Resizable floating overlay** via its corner grip (size remembered)
- **Auto-match brightness** and a battery-saver mode for the lock screen
- **Layout editor** — drag lyrics in a live preview, toggle clock / weather /
  photo / album card / media controls / visualizer for the lock screen
- **Home widget idle quotes** when nothing is playing



Personal-use project. Lyrics sources belong to their respective owners; LRCLIB is a
free community database. Not affiliated with Spotify, YouTube Music or any player.
