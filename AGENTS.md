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
- Gameplay: 7x5 brick grid per wave, armored 2-HP bricks (rivets + twin pips / zigzag crack when damaged), golden multiball bricks (chamfered notches + flanking ball dots + `+2`), 3 lives, combo multiplier capped at x6 for scoring.

## Build & Verify
- Run Gradle with `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`.
- `./gradlew testDebugUnitTest lintDebug assembleRelease`
- Target `-s emulator-5564` (`Pixel_10`) via `bash ../launch.sh neonbreaker --install -s emulator-5564`; never run bare `adb` or touch physical devices.

## Release
- CI/CD alias `neonbreaker` in `/Users/guy/dev/android/cicd/apps.json`; state in `/Users/guy/dev/android/cicd/app-state.md`.

## Known gaps (before Play)
- No upload keystore, Play Console app, or `play_app_id` yet (owner-gated).

## Agent Execution

- Use subagents (`invoke_subagent`, `run_workflow`, `/swarm`) and/or Rex panes running separate `agy` instances (`rex split` / `rex window new ... -- agy -i "..."` or `agy -p "..."`) as needed when parallelism, context isolation, or a live monitorable session makes sense. Skip delegation for trivial edits; isolate concurrent writers via `workspace: "share"` or `git worktree add`, and follow `/Users/guy/dev/android/AGENTS.md` (Section 4) and `android-orchestration`.
- Prompt the user **one decision or action at a time** (multiple choice via `ask_question` when available, with `(Recommended)` first and a brief reason; see `/Users/guy/dev/android/AGENTS.md` Section 5).
- **UI Controls:** Prefer clear, recognizable icons over text labels in buttons, toolbars, and compact controls whenever the meaning is obvious (pair icon-only controls with localized `contentDescription`, tooltips where helpful, and `>= 48.dp` touch targets; keep concise text only when an icon alone would be ambiguous).
