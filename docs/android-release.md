# Android release builds

Maintainer reference for producing signed Android release artifacts locally.
It follows the same discipline as [Desktop builds and releases](desktop-release.md):
build on the machine that owns the signing material, never commit keys or
passwords, and treat publication as a separate, manual step.

No keystore or signing properties exist in this repository, and none may be
committed. `android/app/build.gradle.kts` reads them from an untracked
`android/keystore.properties` when it is present; otherwise the release build
is unsigned and Gradle warns.

## What stays manual

- **applicationId confirmation.** `com.learnharness.android` is a placeholder.
  Confirm the final ID before the first Play upload: it is the app identity and
  cannot change later without shipping a different app.
- **Keystore creation, custody, and backup.** Losing the key means existing
  installs can never be updated.
- **versionCode / versionName bumps** in `android/app/build.gradle.kts` before
  every Play upload.
- **Play Console upload**, listing text, and review.
- **Device install/upgrade checks** on a real arm64 device.

## Prerequisites

- JDK 21 (`JAVA_HOME`), Android SDK (`ANDROID_HOME` or `android/local.properties`
  with `sdk.dir`), platform `android-37.2`, and NDK `27.2.12479018` (pinned in
  `android/app/build.gradle.kts`).
- Only `arm64-v8a` is packaged (`libquickjs.so` is built for it), so test on an
  arm64 device or emulator.

## 1. Create the release keystore (once, on the signing machine)

```sh
mkdir -p ~/keystores
keytool -genkeypair -v \
  -keystore ~/keystores/learnharness-release.jks \
  -alias learnharness \
  -keyalg RSA -keysize 4096 -validity 10000
```

Keep the `.jks` outside the repository (or anywhere `android/.gitignore`
covers: `*.jks`, `*.keystore`) and back it up securely.

## 2. keystore.properties (untracked)

Create `android/keystore.properties` from this template, replacing every
placeholder with a real value:

```properties
# Never commit this file.
storeFile=/absolute/path/to/learnharness-release.jks
storePassword=REPLACE_WITH_STORE_PASSWORD
keyAlias=learnharness
keyPassword=REPLACE_WITH_KEY_PASSWORD
```

- Prefer an absolute `storeFile`; a relative path resolves against `android/app/`.
- `android/.gitignore` covers the keystore but not `keystore.properties`. Keep it
  untracked, for example with a local `printf 'keystore.properties\n' >> .git/info/exclude`,
  and confirm `git status --short` never lists it.
- All four keys are required when the file exists; the build fails with a clear
  message if one is missing.
- Without the file the release build is unsigned and a Gradle warning is
  printed for release tasks.

## 3. Build

```sh
cd android
./gradlew :app:assembleRelease   # APK
./gradlew :app:bundleRelease     # AAB for Play
```

The release build type intentionally keeps `isMinifyEnabled = false` and
`isShrinkResources = false` (native-heavy app, reflection-heavy libraries, no
maintained R8 rules). Do not turn them on casually; see the comment in
`android/app/build.gradle.kts`.

Artifacts land under:

- `android/app/build/outputs/apk/release/` (`app-release.apk` when signed,
  `app-release-unsigned.apk` otherwise)
- `android/app/build/outputs/bundle/release/` (`app-release.aab` when signed)

An unsigned artifact is not installable over an existing install and is not
accepted by Play.

## 4. Verify 16 KB page alignment

Android 15+ requires 16 KB-aligned `LOAD` segments. The build passes
`-Wl,-z,max-page-size=16384` through `CMAKE_SHARED_LINKER_FLAGS`, and
`android/app/src/main/cpp/CMakeLists.txt` repeats it for direct CMake builds.

```sh
APK=android/app/build/outputs/apk/release/app-release.apk
rm -rf /tmp/lh-apk-check && mkdir -p /tmp/lh-apk-check
unzip -o -q "$APK" lib/arm64-v8a/libquickjs.so -d /tmp/lh-apk-check
"$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-readelf" \
  -l /tmp/lh-apk-check/lib/arm64-v8a/libquickjs.so | grep LOAD
```

Every `LOAD` line must show `Align 0x4000` (16384). `0x1000` means 4 KB and is
rejected on 16 KB devices. Adjust the `prebuilt/` host directory
(`darwin-x86_64`, `linux-x86_64`, ...) for the machine. For an AAB, locate the
library first with `unzip -l .../app-release.aab | grep libquickjs.so`.

## 5. Install upgrade check (preserves data)

```sh
adb install -r android/app/build/outputs/apk/release/app-release.apk
```

`-r` replaces the app and keeps its data, but only when the installed build has
the same signature (a debug build or a differently signed release cannot
upgrade in place; uninstalling erases data). The new `versionCode` must be at
least the installed one. After installing, open the app and confirm settings
and history are intact.

## 6. Publish (manual)

Upload the signed `.aab` in Play Console. If Play App Signing is enabled, the
local key is the upload key, not the final app-signing key; keep both safe.
