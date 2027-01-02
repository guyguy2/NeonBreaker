# Neon Breaker - AGENTS.md

Repo-specific contract for **Neon Breaker**. Workspace rules in [../AGENTS.md](../AGENTS.md) and [../common_ui/STANDARDS.md](../common_ui/STANDARDS.md) also apply.

## Identity
- **Package ID:** `com.happypuppy.neonbreaker`
- **Stack:** libGDX `1.14.2` (Kotlin, JVM `17` target, AGP `9.5.2`); `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`; portrait, edge-to-edge full-screen `OrthographicCamera` over a 540x960 logical world (`ScreenLayoutCalculator`); no `INTERNET` permission.
- **Origin:** Promoted on 2026-12-07 from the libGDX entry of the three-engine Orbital Break benchmark (Godot and Flame ports were deleted; see [../README.md](../README.md)) and renamed to **Neon Breaker** to stay distinct from **Orbit Duel**. Winning metrics: 2.9 MiB APK, ~700 ms cold start, JVM unit tests.

## Architecture & Invariants
- `NeonBreakerEngine.kt`, `StartupSplashController.kt`, `MenuUiController.kt`, `ScreenLayout.kt`, and `NeonBreakerPalette.kt` MUST keep zero `android.*` or `com.badlogic.gdx.*` imports so `./gradlew :app:testDebugUnitTest` runs on the JVM.
- `NeonBreakerGdxGame.kt` owns rendering and input only; keep `render()` allocation-free and dispose all GPU/audio resources in `dispose()`.
- Re-enable `GL_BLEND` after `SpriteBatch.end()` before blended `ShapeRenderer` draws.
- **System bars & `useImmersiveMode` decision:** Keep `useImmersiveMode = true` paired with `WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` (API 30+) / `SHORT_EDGES` (API 28-29), live `WindowInsets` (`displayCutout` + `mandatorySystemGestures` + `navigationBars`) to keep HUD/buttons/paddle inside the safe area while the starfield and modal scrims render edge-to-edge, and <=200dp edge `systemGestureExclusionRects` during active `PLAYING` for uninterrupted edge paddle drags.
- Gameplay: 10 distinct 7-column wave formations (7x5: Classic Wall, Twin Towers, Citadel Gate, Pyramid; 7x6: Checkerboard Matrix, Neon Vault, Arcade Invader; 7x7: Diamond Core, Hourglass, Citadel Finale; `BRICK_COLS = 7`, `BRICK_ROWS = 5`, `MAX_BRICK_ROWS = 7`, `UNIQUE_WAVE_COUNT = 10`; cycling past Wave 10 with +35 ball speed/wave and extra-life drops every 3rd wave), armored 2-HP bricks (rivets + twin pips / zigzag crack when damaged), golden multiball bricks (chamfered notches + flanking ball dots + `+2`), 3 lives, combo multiplier capped at x6 for scoring.

## Build & Verify
- Run Gradle with `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`.
- `./gradlew testDebugUnitTest lintDebug assembleRelease`
- Target `-s emulator-5564` (`Pixel_10`) via `bash ../launch.sh neonbreaker --install -s emulator-5564`; never run bare `adb` or touch physical devices.

## Release
- CI/CD alias `neonbreaker` in `/Users/guy/dev/android/cicd/apps.json`; state in `/Users/guy/dev/android/cicd/app-state.md`.

## Play & Signing Status
- Play Console app ID `4973566837450043136` is registered in `cicd/apps.json`; upload signing is wired via local gitignored `keystore.properties` and macOS Keychain (never log or commit secret values). See `/Users/guy/dev/android/cicd/app-state.md` for live track state.

## Agent Execution & Workflow
- Follow [../AGENTS.md](../AGENTS.md) (`games/AGENTS.md`) and `/Users/guy/dev/android/AGENTS.md` for orchestration, model floors, one-at-a-time prompting, icons-over-text controls, and feature/bug/release workflows.
