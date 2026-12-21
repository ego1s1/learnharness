#!/bin/sh
# 16 KB packaging check of the LearnHarness build installed on the Pixel 10a.
#
# This pulls the installed APK from the device (read-only on the device) into a
# temporary directory, then verifies zip alignment for uncompressed .so files
# and the ELF LOAD-segment alignment of every arm64-v8a library.
#
# Usage, from the repository root:
#   sh android-spike/device/check-installed-apk-16kb.sh > android-spike/device/pixel-10a-67291XEA32X1A7-apk.log 2>&1
set -u

SERIAL="${1:-67291XEA32X1A7}"
SDK="${ANDROID_SDK:-$HOME/Library/Android/sdk}"
ZIPALIGN="$SDK/build-tools/36.0.0/zipalign"
READELF="$SDK/ndk/27.2.12479018/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-readelf"
TMP="${TMPDIR:-/tmp}/pr0-apk-check-$$"

run() {
    printf '\n$ %s\n' "$*"
    out=$("$@" 2>&1)
    rc=$?
    printf '%s\n' "$out" | sed 's/\r$//'
    printf '[exit %s]\n' "$rc"
}

mkdir -p "$TMP"
trap 'rm -rf "$TMP"' EXIT

APK_PATH=$(adb -s "$SERIAL" shell pm path com.learnharness.android | tr -d '\r' | sed 's/^package://')
printf '# PR-0 installed-APK 16 KB evidence: Pixel 10a, serial %s\n' "$SERIAL"
printf '# captured: %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
printf '# device APK: %s\n' "$APK_PATH"

run adb -s "$SERIAL" pull "$APK_PATH" "$TMP/base.apk"

# Compact alignment verdict, then the per-entry lines that matter (.so files).
run "$ZIPALIGN" -c -P 16 4 "$TMP/base.apk"
printf '\n$ %s -c -P 16 -v 4 %s | grep -E "lib/|Verification"\n' "$ZIPALIGN" "$TMP/base.apk"
out=$("$ZIPALIGN" -c -P 16 -v 4 "$TMP/base.apk" 2>&1)
rc=$?
printf '%s\n' "$out" | grep -E 'lib/|Verification'
printf '[exit %s]\n' "$rc"

printf '\n$ unzip -l %s | grep -E "lib/|Archive|Length"\n' "$TMP/base.apk"
unzip -l "$TMP/base.apk" | grep -E 'lib/|Archive|Length'

mkdir -p "$TMP/lib"
unzip -o -q "$TMP/base.apk" 'lib/arm64-v8a/*' -d "$TMP/lib"
for so in "$TMP"/lib/lib/arm64-v8a/*.so; do
    run "$READELF" -l "$so"
done
