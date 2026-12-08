# Neon Breaker

**Neon Breaker** is an offline neon brick-breaker for Android built with **libGDX 1.14.2 (Kotlin)**. Drag the paddle, launch the ball, clear each wave of bricks, and chain hits for a growing combo multiplier.

*In development - not yet on Google Play.*

## Features

- Drag-to-move paddle with a docked-ball launch.
- Waves of a 7x5 brick grid; armored bricks take two hits and golden bricks spawn extra balls.
- Combo multiplier (up to x6) that resets when you miss; 3 lives per run.
- Starfield, particles, rings, score popups, screen shake, and wave banners at 60 FPS.

## Privacy

Offline only. No `INTERNET` permission, no ads, no analytics, no accounts.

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
app/src/main/java/com/happypuppy/neonbreaker/
├── AndroidLauncher.kt        # Android entry point
├── NeonBreakerEngine.kt      # Pure-Kotlin simulation (JVM-testable)
├── NeonBreakerGdxGame.kt     # libGDX rendering and input
└── StartupSplashController.kt # Pure-Kotlin startup splash logic
```

## License

[MIT](LICENSE)
