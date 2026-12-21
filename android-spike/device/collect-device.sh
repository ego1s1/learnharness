#!/bin/sh
# Read-only PR-0 device checks for the attached Pixel 10a.
#
# Nothing here writes to the device: every command is getprop, getconf, cat of
# a /proc file, ls, pm/dumpsys query or getenforce.
#
# Usage, from the repository root:
#   sh android-spike/device/collect-device.sh > android-spike/device/pixel-10a-67291XEA32X1A7.log 2>&1
#
# The CR line endings adb emits are normalized to LF so the log can be quoted
# verbatim in Markdown. Nothing else is rewritten.
set -u

SERIAL="${1:-67291XEA32X1A7}"

# run: local command, output and real exit code recorded.
run() {
    printf '\n$ %s\n' "$*"
    out=$("$@" 2>&1)
    rc=$?
    printf '%s\n' "$out" | sed 's/\r$//'
    printf '[exit %s]\n' "$rc"
}

# sh_run: one remote shell command line, sent as a single argument so the
# remote shell does the parsing (pipes, loops and quoting behave as written).
sh_run() {
    printf '\n$ adb -s %s shell %s\n' "$SERIAL" "$1"
    out=$(adb -s "$SERIAL" shell "$1" 2>&1)
    rc=$?
    printf '%s\n' "$out" | sed 's/\r$//'
    printf '[exit %s]\n' "$rc"
}

printf '# PR-0 device evidence: Pixel 10a, serial %s\n' "$SERIAL"
printf '# captured: %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
printf '# host: %s\n' "$(uname -srm)"

printf '\n## A. adb and device list\n'
run adb version
run adb devices -l

printf '\n## B. Device identity and Android version\n'
for p in ro.product.model ro.product.device ro.build.fingerprint ro.build.display.id \
         ro.build.version.release ro.build.version.sdk ro.build.version.security_patch \
         ro.build.type ro.build.tags; do
    sh_run "getprop $p"
done
sh_run "uname -a"
sh_run "cat /proc/version"

printf '\n## C. CPU ABI\n'
for p in ro.product.cpu.abi ro.product.cpu.abilist ro.product.cpu.abilist32 ro.product.cpu.abilist64 \
         ro.system.product.cpu.abilist ro.vendor.product.cpu.abilist; do
    sh_run "getprop $p"
done
sh_run "grep -m1 -E 'CPU architecture|Features' /proc/cpuinfo"

printf '\n## D. Page size and 16 KB signals\n'
sh_run "getconf PAGE_SIZE"
sh_run "getconf -a | grep -iE '^PAGE_SIZE|^PAGESIZE'"
sh_run "getprop ro.boot.hardware.cpu.pagesize"
sh_run "getprop ro.product.cpu.pagesize.max"
sh_run "getprop ro.product.build.no_bionic_page_size_macro"
# AT_PAGESZ is auxv entry type 6; od prints it as the value after the 6.
sh_run "od -An -t d8 /proc/self/auxv | head -4"
sh_run "grep -m3 KernelPageSize /proc/self/smaps"
sh_run "grep -i huge /proc/meminfo"
sh_run "ls -l /proc/config.gz"
sh_run 'zcat /proc/config.gz | grep -iE "CONFIG_ARM64_(4K|16K|64K)_PAGES|CONFIG_ARM64_PAGE_SHIFT"'

printf '\n## E. Memory and storage\n'
sh_run "head -3 /proc/meminfo"
sh_run "free -h"
sh_run "df -h /data /storage/emulated/0"

printf '\n## F. WebView provider and version\n'
sh_run "dumpsys webviewupdate"
sh_run "pm list packages | grep -iE 'webview|chrome'"

printf '\n## G. Shell-invocable JavaScript engines\n'
sh_run 'for c in node nodejs deno bun qjs quickjs d8 js jsc hermes v8; do if command -v $c >/dev/null 2>&1; then echo "FOUND $c=$(command -v $c)"; else echo "absent $c"; fi; done'
sh_run 'ls /system/bin /system/xbin /vendor/bin 2>/dev/null | grep -iE "node|quickjs|hermes|d8|jsc|deno|bun|^js$|v8" || echo "no matching executables"'
sh_run "node -v"
sh_run "echo \$PATH"

printf '\n## H. SELinux and shell privilege\n'
sh_run "getenforce"
sh_run "id"

printf '\n## I. Installed LearnHarness build\n'
sh_run "pm path com.learnharness.android"
sh_run "dumpsys package com.learnharness.android | grep -E 'versionName|versionCode|primaryCpuAbi|secondaryCpuAbi|codePath|nativeLibraryDir|flags='"
