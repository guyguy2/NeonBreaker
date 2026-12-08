# Orbital Break - AGENTS.md

Repo-specific contract for **Orbital Break**. Workspace rules in [../AGENTS.md](../AGENTS.md) and [../common_ui/STANDARDS.md](../common_ui/STANDARDS.md) also apply.

## Identity
- **Package ID:** `com.happypuppy.orbitalbreak`
- **Stack:** libGDX `1.14.2` (Kotlin, JVM `17` target, AGP `9.5.2`); `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`; portrait, `FitViewport(540f, 960f)`; no `INTERNET` permission.
- **Origin:** Promoted on 2026-12-07 from the libGDX entry of the three-engine Orbital Break benchmark (Godot and Flame ports were deleted; see [../README.md](../README.md)). Winning metrics: 2.9 MiB APK, ~700 ms cold start, JVM unit tests.

## Architecture & Invariants
- `OrbitalBreakEngine.kt` MUST keep zero `android.*` or `com.badlogic.gdx.*` imports so `./gradlew :app:testDebugUnitTest` runs on the JVM.
- `OrbitalBreakGdxGame.kt` owns rendering and input only; keep `render()` allocation-free and dispose all GPU/audio resources in `dispose()`.
- Re-enable `GL_BLEND` after `SpriteBatch.end()` before blended `ShapeRenderer` draws.
- Gameplay: 7x5 brick grid per wave, armored 2-HP bricks, golden multiball bricks, 3 lives, combo multiplier capped at x6 for scoring.

## Build & Verify
- Run Gradle with `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`.
- `./gradlew testDebugUnitTest lintDebug assembleRelease`
- Target `-s emulator-5564` (`Pixel_10`) via `bash ../launch.sh orbitalbreak --install -s emulator-5564`; never run bare `adb` or touch physical devices.

## Release
- CI/CD alias `orbitalbreak` in `/Users/guy/dev/android/cicd/apps.json`; state in `/Users/guy/dev/android/cicd/app-state.md`.

## Known gaps (before Play)
- Benchmark debug UI still visible in `OrbitalBreakGdxGame.kt`: red `LIBGDX KOTLIN` badge, `FPS | BALLS | FX` readout, `+3 BALLS` stress button, and the `libGDX 1.14.2 (Kotlin) POC` title subtitle. Remove or hide before release.
- No custom launcher icon or splash yet (default Android icon).
- No audio or haptics.
- No `docs/store-assets/` (listing text, 512 icon, feature graphic, menu and gameplay screenshots).
- No upload keystore, Play Console app, or `play_app_id` yet (owner-gated).
- No data-extraction/backup rules (`allowBackup=true` with defaults).
