# Learnharness for Android

Scaffold for the fully on-device Android app. Plan: `../docs/android-port-plan.md` (PR-1).

## Project facts

| Item | Value |
| --- | --- |
| applicationId / namespace | `com.learnharness.android` (placeholder, **needs operator confirmation**) |
| minSdk | 26 |
| compileSdk | 37 (minor 2) |
| targetSdk | 36 |
| AGP | 9.5.3 |
| Gradle | 9.9.4 (wrapper) |
| Kotlin | 2.2.10, built into AGP 9 (`kotlin-android` is not applied) |
| Compose | BOM 2026.12.00, compiler plugin 2.2.10 |
| JDK | 21 for builds (AGP requires 17+) |

`local.properties` (Android SDK path) and signing files are gitignored.

## Build

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew assembleDebug
./gradlew lintDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

The local SDK needs platform 37.2 installed (`platforms;android-37.2`). On a
machine without it, install it with `sdkmanager` or let AGP provision it.

## UI and theme

The app must look like the desktop app, not stock Material. Compose is only
the toolkit here:

- `ui/theme/Theme.kt` mirrors the desktop tokens in `app/globals.css`
  (`background`, `foreground`, `muted`, `muted-foreground`, `accent`, `border`,
  `lh-accent`, `lh-error`, `lh-success`, `lh-warning`) plus prose size 16sp,
  1.5 leading and heading weight 900.
- It is the single theme entry point. User JSON themes
  (`src/core/themes.ts`, appearance settings delta) map onto
  `LearnharnessColors` in a later PR.
- No `MaterialTheme` color scheme is the source of truth, and the scaffold
  screen uses no Material button/card components.
- `lh-cmu` is the desktop CMU Serif bold cut, bundled from
  `public/fonts/cmunbx.ttf` as `res/font/lh_cmu.ttf`.

## CI

`.github/workflows/ci.yml` does not yet build Android. It needs a job that sets
up JDK 21 and Android SDK platform 37.2, runs
`./gradlew -p android assembleDebug lintDebug`, uploads the debug APK, and
records its size (PR-1 perf box: fail above 50 MB).
