# Neon Breaker

**Neon Breaker** is an offline neon brick-breaker for Android built with **libGDX 1.14.2 (Kotlin)**. Drag the paddle, launch the ball, clear each wave of bricks, and chain hits for a growing combo multiplier.

*In development - not yet on Google Play.*

## Screenshots

| Title | Gameplay | Multi-Ball Frenzy |
|---|---|---|
| ![Title](screenshots/title.png) | ![Gameplay](screenshots/gameplay.png) | ![Multi-Ball Frenzy](screenshots/multiball.png) |

| Paused | Settings | About |
|---|---|---|
| ![Paused](screenshots/paused.png) | ![Settings](screenshots/settings.png) | ![About](screenshots/about.png) |

## Features

- Drag-to-move paddle with a docked-ball launch.
- 10 distinct 7-column wave formations (7x5 to 7x7 grids, cycling past Wave 10 with faster ball speed); armored bricks take two hits and golden bricks spawn extra balls.
- Combo multiplier (up to x6) that resets when you miss; 3 lives per run.
- Starfield, particles, rings, score popups, screen shake, and wave banners at 60 FPS.
- Arcade synthwave audio (9 normalized SFX + seamless looping background track) and light haptics on brick break and life lost, gated by Settings toggles and paused on pause / app background.

## Privacy

Offline only. No `INTERNET` permission, no ads, no analytics, no accounts. See [docs/privacy.html](docs/privacy.html) (GitHub Pages: `https://guyguy2.github.io/NeonBreaker/privacy.html`).

## Requirements

- Android 8.0 (API 26) or newer; targets API 36.

## Tech Stack

libGDX 1.14.2, Kotlin, Gradle with AGP 9.5.2, JUnit 4.

## Building & Testing

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew testDebugUnitTest lintDebug assembleRelease
bash ../launch.sh neonbreaker --install -s emulator-5564
```

## Architecture

```text
app/src/main/
├── assets/
│   ├── images/                     # Happy Puppy Apps brand logo
│   ├── music/neon_pulse.wav        # 8-bar looping synthwave BGM (22050 Hz mono PCM, -6.0 dB peak)
│   └── sfx/                        # 9 normalized arcade SFX WAVs (22050 Hz mono PCM, -0.7 dB peak)
└── java/com/happypuppy/neonbreaker/
    ├── AndroidLauncher.kt          # Android entry point, splash hold, edge-to-edge bars & insets
    ├── AppBuildInfo.kt             # Build metadata and store/privacy URI helpers
    ├── GdxAudioBackend.kt          # Thin libGDX Sound/Music/vibrate adapter with dispose()
    ├── MenuUiController.kt         # Pure-Kotlin menu/modal layout & navigation (JVM-testable)
    ├── NeonBreakerAudioController.kt # Pure-Kotlin audio/haptics controller (JVM-testable)
    ├── NeonBreakerEngine.kt        # Pure-Kotlin simulation & events (JVM-testable)
    ├── NeonBreakerGdxGame.kt       # libGDX rendering, input, audio & lifecycle wiring
    ├── NeonBreakerPalette.kt       # Pure-Kotlin Option A palette tokens & WCAG contrast math
    ├── NeonBreakerRepository.kt    # Corruption-safe Preferences persistence wrapper
    ├── NeonBreakerSaveCodec.kt     # Pure-Kotlin save/settings codec (JVM-testable)
    ├── ScreenLayout.kt             # Pure-Kotlin edge-to-edge viewport, cutouts & gesture zones
    └── StartupSplashController.kt  # Pure-Kotlin startup splash logic (JVM-testable)
```

## Audio Assets, Sources & Licensing

All audio assets in `app/src/main/assets/sfx/` and `app/src/main/assets/music/` are **100% clean-room original procedural DSP synthesis** authored for Neon Breaker and licensed under the repository's **[MIT License](LICENSE)** (zero third-party or copyright-encumbered samples).

- **Generator:** [`scripts/generate_audio.py`](scripts/generate_audio.py) (deterministic seed `20261208`; regenerate with `uv run --no-project --with numpy --with scipy python3 scripts/generate_audio.py`).
- **Format:** 22,050 Hz, 16-bit signed mono PCM `.wav` (instant `SoundPool` load, verified with `ffmpeg -af volumedetect`).
- **SFX (`-0.7 dB` peak):** `paddle_hit.wav`, `brick_hit.wav`, `armored_brick_hit.wav`, `brick_break.wav`, `multiball.wav`, `life_lost.wav`, `wave_clear.wav`, `game_over.wav`, `ui_tap.wav`.
- **Music (`-6.0 dB` peak, seamless loop):** `music/neon_pulse.wav` (8 bars at 144 BPM, 13.33 s, A-minor neon synthwave loop).

## License

[MIT](LICENSE)
