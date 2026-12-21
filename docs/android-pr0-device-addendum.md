# Android PR-0 device addendum: Pixel 10a

Status: evidence record. Date: 2026-12-21.
Device: Pixel 10a (`stallion`), serial `67291XEA32X1A7`, attached over USB.
Memo annotated: `docs/android-pr0-js-runtime.md` on `android/pr0-js-runtime-spike`, read with `git show` (no branch switch).
Working tree: `android/pr1-scaffold` at `9396801f`. No commit, push or PR was made.
Scope: read-only device checks only. Files written: this document, `android-spike/device/collect-device.sh`, `android-spike/device/check-installed-apk-16kb.sh`, `android-spike/device/pixel-10a-67291XEA32X1A7.log`, `android-spike/device/pixel-10a-67291XEA32X1A7-apk.log`.

Every device claim below is backed by a command output quoted in this file. adb's CR line endings were normalized to LF by the collector; nothing else was rewritten.

Evidence labels used throughout:

- **[measured]** observed in this session by a command or inspection recorded here.
- **[documented]** taken from an upstream source or the repository itself.
- **[inference]** follows from measured or documented facts, but was not directly observed.
- **[guess]** an estimate that a device prototype must replace with a measurement.

Reproduce (from the repository root, with the device attached):

```
sh android-spike/device/collect-device.sh > android-spike/device/pixel-10a-67291XEA32X1A7.log 2>&1
sh android-spike/device/check-installed-apk-16kb.sh > android-spike/device/pixel-10a-67291XEA32X1A7-apk.log 2>&1
```

## 1. Session and device

```
$ adb version
Android Debug Bridge version 1.0.41
Version 37.0.3-16887417
Installed as /Users/priyanshu/Library/Android/sdk/platform-tools/adb
Running on Darwin 27.4.0 (arm64)
[exit 0]

$ adb devices -l
List of devices attached
67291XEA32X1A7         device usb:17825792X product:stallion model:Pixel_10a device:stallion transport_id:1
[exit 0]
```

**[measured]** One physical Pixel 10a is attached and authorized.

## 2. CPU ABI

```
$ adb -s 67291XEA32X1A7 shell getprop ro.product.cpu.abi
arm64-v8a
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.product.cpu.abilist
arm64-v8a
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.product.cpu.abilist32

[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.product.cpu.abilist64
arm64-v8a
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.system.product.cpu.abilist
arm64-v8a
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.vendor.product.cpu.abilist
arm64-v8a
[exit 0]

$ adb -s 67291XEA32X1A7 shell grep -m1 -E 'CPU architecture|Features' /proc/cpuinfo
Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm jscvt fcma lrcpc dcpop sha3 sm3 sm4 asimddp sha512 sve asimdfhm dit uscat ilrcpc flagm sb paca pacg dcpodp sve2 sveaes svepmull svebitperm svesha3 svesm4 flagm2 frint svei8mm svebf16 i8mm bf16 dgh bti ecv afp wfxt
[exit 0]
```

**[measured]** The device is 64-bit only: `abilist32` is empty and every ABI list is `arm64-v8a`. **[inference]** An arm64-v8a-only build is the correct target, and only the arm64 nodejs-mobile artifact is relevant. The CPU features include the crypto extensions (`aes`, `sha1`, `sha2`, `sha512`) that Node and BoringSSL expect.

## 3. Kernel and page size

Kernel:

```
$ adb -s 67291XEA32X1A7 shell uname -a
Linux localhost 6.1.172-android14-11-g7275f8d02a81-ab16585500 #1 SMP PREEMPT Tue Oct 13 03:22:15 UTC 2026 aarch64 Toybox
[exit 0]

$ adb -s 67291XEA32X1A7 shell cat /proc/version
Linux version 6.1.172-android14-11-g7275f8d02a81-ab16585500 (build-user@build-host) (Android (10087095, +pgo, +bolt, +lto, -mlgo, based on r487747c) clang version 17.0.2 (https://android.googlesource.com/toolchain/llvm-project d9f89f4d16663d5012e5c09495f3b30ece3d2362), LLD 17.0.2) #1 SMP PREEMPT Tue Oct 13 03:22:15 UTC 2026
[exit 0]
```

**[measured]** Linux 6.1.172, aarch64, GKI build. **[inference]** `android14-11` is the GKI branch name, not the OS version; the device itself runs Android 17 (section 6).

Page size, four independent ways plus the kernel config:

```
$ adb -s 67291XEA32X1A7 shell getconf PAGE_SIZE
4096
[exit 0]

$ adb -s 67291XEA32X1A7 shell getconf -a | grep -iE '^PAGE_SIZE|^PAGESIZE'
PAGE_SIZE                          4096
PAGESIZE                           4096
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.boot.hardware.cpu.pagesize
4096
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.product.cpu.pagesize.max
16384
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.product.build.no_bionic_page_size_macro
true
[exit 0]

$ adb -s 67291XEA32X1A7 shell od -An -t d8 /proc/self/auxv | head -4
                      33            516608688128
                      51                    4720
                      16              4026531839
                       6                    4096
[exit 0]

$ adb -s 67291XEA32X1A7 shell grep -m3 KernelPageSize /proc/self/smaps
KernelPageSize:        4 kB
KernelPageSize:        4 kB
KernelPageSize:        4 kB
[exit 0]

$ adb -s 67291XEA32X1A7 shell grep -i huge /proc/meminfo
AnonHugePages:         0 kB
ShmemHugePages:        0 kB
FileHugePages:         0 kB
[exit 0]

$ adb -s 67291XEA32X1A7 shell ls -l /proc/config.gz
-r--r--r-- 1 root root 44488 2026-12-21 22:03 /proc/config.gz
[exit 0]

$ adb -s 67291XEA32X1A7 shell zcat /proc/config.gz | grep -iE "CONFIG_ARM64_(4K|16K|64K)_PAGES|CONFIG_ARM64_PAGE_SHIFT"
CONFIG_ARM64_PAGE_SHIFT=12
CONFIG_ARM64_4K_PAGES=y
# CONFIG_ARM64_16K_PAGES is not set
# CONFIG_ARM64_64K_PAGES is not set
[exit 0]
```

(The `6 4096` line is auxv entry `AT_PAGESZ`.)

**[measured]** On this boot the page size is 4 KB: `getconf`, `AT_PAGESZ`, `KernelPageSize`, `ro.boot.hardware.cpu.pagesize` and the kernel config (`CONFIG_ARM64_4K_PAGES=y`, `PAGE_SHIFT=12`, 16K not set) all agree.

**[measured]** `ro.product.cpu.pagesize.max` reports `16384`, and `ro.product.build.no_bionic_page_size_macro` is `true`.

**[inference]** The product advertises a 16 KB maximum, but the running kernel is a 4 KB kernel, so this device cannot verify 16 KB runtime behavior in this session. A 4 KB-aligned `.so` would load here without any error and hide the Play 16 KB blocker. 16 KB correctness must therefore be checked at packaging level (section 4), not by running the app on this boot.

## 4. 16 KB packaging check of the installed build

The installed build is ours and was left in place:

```
$ adb -s 67291XEA32X1A7 shell pm path com.learnharness.android
package:/data/app/~~vJKKAkxZSe94aupUck9htQ==/com.learnharness.android-e8Fcgx4eEqAuzGHhASqsqg==/base.apk
[exit 0]

$ adb -s 67291XEA32X1A7 shell dumpsys package com.learnharness.android | grep -E 'versionName|versionCode|primaryCpuAbi|secondaryCpuAbi|codePath|nativeLibraryDir|flags='
    flags=0x0
    codePath=/data/app/~~vJKKAkxZSe94aupUck9htQ==/com.learnharness.android-e8Fcgx4eEqAuzGHhASqsqg==
    primaryCpuAbi=arm64-v8a
    secondaryCpuAbi=null
    versionCode=1 minSdk=26 targetSdk=36
    versionName=0.1.0
    flags=[ DEBUGGABLE HAS_CODE ALLOW_CLEAR_USER_DATA ALLOW_BACKUP KILL_AFTER_RESTORE ]
[exit 0]
```

The APK was pulled to a temporary directory (read-only on the device) and checked with the SDK's `zipalign` and NDK `llvm-readelf`:

```
$ adb -s 67291XEA32X1A7 pull /data/app/~~vJKKAkxZSe94aupUck9htQ==/com.learnharness.android-e8Fcgx4eEqAuzGHhASqsqg==/base.apk /var/folders/sv/mh_q66hj6ln5cr4k3f_xhb580000gn/T//pr0-apk-check-56448/base.apk
/data/app/~~vJKKAkxZSe94aupUck9htQ==/com.learnharness.android-e8Fcgx4eEqAuzGHhASqsqg==/base.apk: 1 file pulled, 0 skipped. 29.8 MB/s (13105648 bytes in 0.419s)
[exit 0]

$ /Users/priyanshu/Library/Android/sdk/build-tools/36.0.0/zipalign -c -P 16 4 /var/folders/sv/mh_q66hj6ln5cr4k3f_xhb580000gn/T//pr0-apk-check-56448/base.apk

[exit 0]

$ /Users/priyanshu/Library/Android/sdk/build-tools/36.0.0/zipalign -c -P 16 -v 4 /var/folders/sv/mh_q66hj6ln5cr4k3f_xhb580000gn/T//pr0-apk-check-56448/base.apk | grep -E "lib/|Verification"
12353536 lib/arm64-v8a/libandroidx.graphics.path.so (OK)
12369920 lib/armeabi-v7a/libandroidx.graphics.path.so (OK)
12386304 lib/x86/libandroidx.graphics.path.so (OK)
12402688 lib/x86_64/libandroidx.graphics.path.so (OK)
Verification successful
[exit 0]

$ unzip -l /var/folders/sv/mh_q66hj6ln5cr4k3f_xhb580000gn/T//pr0-apk-check-56448/base.apk | grep -E "lib/|Archive|Length"
Archive:  /var/folders/sv/mh_q66hj6ln5cr4k3f_xhb580000gn/T//pr0-apk-check-56448/base.apk
  Length      Date    Time    Name
     9952  01-01-1981 01:01   lib/arm64-v8a/libandroidx.graphics.path.so
     7224  01-01-1981 01:01   lib/armeabi-v7a/libandroidx.graphics.path.so
     8312  01-01-1981 01:01   lib/x86/libandroidx.graphics.path.so
    10104  01-01-1981 01:01   lib/x86_64/libandroidx.graphics.path.so

$ /Users/priyanshu/Library/Android/sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-readelf -l /var/folders/sv/mh_q66hj6ln5cr4k3f_xhb580000gn/T//pr0-apk-check-56448/lib/lib/arm64-v8a/libandroidx.graphics.path.so
Elf file type is DYN (Shared object file)
Entry point 0x0
There are 9 program headers, starting at offset 64

Program Headers:
  Type           Offset   VirtAddr           PhysAddr           FileSiz  MemSiz   Flg Align
  PHDR           0x000040 0x0000000000000040 0x0000000000000040 0x0001f8 0x0001f8 R   0x8
  LOAD           0x000000 0x0000000000000000 0x0000000000000000 0x001b40 0x001b40 R E 0x4000
  LOAD           0x001b40 0x0000000000005b40 0x0000000000005b40 0x000398 0x0004c0 RW  0x4000
  LOAD           0x001ed8 0x0000000000009ed8 0x0000000000009ed8 0x000000 0x000010 RW  0x4000
  DYNAMIC        0x001cc0 0x0000000000005cc0 0x0000000000005cc0 0x0001c0 0x0001c0 RW  0x8
  GNU_RELRO      0x001b40 0x0000000000005b40 0x0000000000005b40 0x000398 0x0004c0 R   0x1
  GNU_EH_FRAME   0x000c90 0x0000000000000c90 0x0000000000000c90 0x00003c 0x00003c R   0x4
  GNU_STACK      0x000000 0x0000000000000000 0x0000000000000000 0x000000 0x000000 RW  0x0
  NOTE           0x000238 0x0000000000000238 0x0000000000000238 0x0000bc 0x0000bc R   0x4

 Section to Segment mapping:
  Segment Sections...
   00
   01     .note.android.ident .note.gnu.build-id .dynsym .gnu.version .gnu.version_d .gnu.version_r .gnu.hash .hash .dynstr .rela.dyn .rela.plt .rodata .eh_frame_hdr .eh_frame .text .plt
   02     .data.rel.ro .fini_array .dynamic .got.plt .relro_padding
   03     .bss
   04     .dynamic
   05     .data.rel.ro .fini_array .dynamic .got.plt .relro_padding
   06     .eh_frame_hdr
   07
   08     .note.android.ident .note.gnu.build-id
   None   .comment .shstrtab
[exit 0]
```

The APK is `com.learnharness.android` 0.1.0, `versionCode` 1, `minSdk` 26, `targetSdk` 36, debuggable, installed for arm64-v8a.

**[measured]** `zipalign -c -P 16 4` exits 0 (the verbose run prints `Verification successful`); every `.so` entry is OK; the arm64 ELF `LOAD` segments are aligned to `0x4000` (16 KB). The arm64 native payload is a single 9,952-byte `libandroidx.graphics.path.so`.

**[inference]** The PR-1 scaffold APK is already 16 KB-packaging-compliant. This says nothing about `libnode.so`; it establishes the baseline that a nodejs-mobile prototype's native library must match.

## 5. Memory and storage

```
$ adb -s 67291XEA32X1A7 shell head -3 /proc/meminfo
MemTotal:        7752908 kB
MemFree:          250880 kB
MemAvailable:    1332976 kB
[exit 0]

$ adb -s 67291XEA32X1A7 shell free -h
		total        used        free      shared     buffers
Mem:             7.3G        7.1G        244M         69M        936K
-/+ buffers/cache:           7.1G        244M
Swap:            3.6G        3.1G        509M
[exit 0]

$ adb -s 67291XEA32X1A7 shell df -h /data /storage/emulated/0
Filesystem       Size Used Avail Use% Mounted on
/dev/block/dm-66 228G 211G   18G  93% /data/user/0
/dev/fuse        228G 211G   18G  93% /storage/emulated
[exit 0]
```

**[measured]** `MemTotal` is 7,752,908 kB (about 7.4 GiB), with 3.6 GiB swap. At capture time `MemAvailable` was about 1.3 GiB. `/data` is 228 GB with 18 GB available (93% used).

**[inference]** RAM and free storage are not constraints for a nodejs-mobile prototype: a ~60 MB `libnode.so` plus its runtime fits easily. The 50 MB APK budget from the memo is a distribution/product gate, not a limit imposed by this device. The device is heavily used (93% of storage, high memory pressure), so a perf run should be done on a quiet device.

## 6. Android version and security patch

```
$ adb -s 67291XEA32X1A7 shell getprop ro.build.fingerprint
google/stallion/stallion:17/CP4A.261205.008.B4/16951543:user/release-keys
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.build.display.id
CP4A.261205.008.B4
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.build.version.release
17
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.build.version.sdk
37
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.build.version.security_patch
2026-12-05
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.build.type
user
[exit 0]

$ adb -s 67291XEA32X1A7 shell getprop ro.build.tags
release-keys
[exit 0]
```

**[measured]** Android 17, SDK 37, security patch 2026-12-05, build `CP4A.261205.008.B4`, `user`/`release-keys`. **[inference]** The installed app targets SDK 36 while the device runs SDK 37; that is worth a compatibility check later but is not a PR-0 blocker.

## 7. WebView provider and version

```
$ adb -s 67291XEA32X1A7 shell dumpsys webviewupdate
Current WebView Update Service state
  Current WebView package (name, version): (com.google.android.webview, 161.0.8219.7)
  Minimum targetSdkVersion: 33
  Minimum WebView version code: 782700504
  Number of relros started: 1
  Number of relros finished: 1
  WebView package dirty: false
  Any WebView package installed: true
  Preferred WebView package (name, version): (com.google.android.webview, 161.0.8219.7)
  WebView packages:
    Valid package com.google.android.webview (versionName: 161.0.8219.7, versionCode: 821900713, targetSdkVersion: 37) is  installed/enabled for all users
    com.google.android.webview.beta is NOT installed.
    com.google.android.webview.dev is NOT installed.
    com.google.android.webview.canary is NOT installed.
    com.google.android.webview.debug is NOT installed.
    com.android.webview is NOT installed.
[exit 0]

$ adb -s 67291XEA32X1A7 shell pm list packages | grep -iE 'webview|chrome'
package:com.google.android.overlay.googlewebview
package:com.google.android.webview
package:com.android.chrome
[exit 0]
```

**[measured]** The current and preferred provider is `com.google.android.webview` 161.0.8219.7 (targetSdk 37); Chrome is also installed. **[inference]** This is a current Chromium WebView, so the memo's WebView facts hold and the PR-9 plugin frontend has a modern engine. It does not make WebView a host for the agent core.

## 8. Shell-invocable JavaScript engines

```
$ adb -s 67291XEA32X1A7 shell for c in node nodejs deno bun qjs quickjs d8 js jsc hermes v8; do if command -v $c >/dev/null 2>&1; then echo "FOUND $c=$(command -v $c)"; else echo "absent $c"; fi; done
absent node
absent nodejs
absent deno
absent bun
absent qjs
absent quickjs
absent d8
absent js
absent jsc
absent hermes
absent v8
[exit 0]

$ adb -s 67291XEA32X1A7 shell ls /system/bin /system/xbin /vendor/bin 2>/dev/null | grep -iE "node|quickjs|hermes|d8|jsc|deno|bun|^js$|v8" || echo "no matching executables"
no matching executables
[exit 0]

$ adb -s 67291XEA32X1A7 shell node -v
/system/bin/sh: node: inaccessible or not found
[exit 127]

$ adb -s 67291XEA32X1A7 shell echo $PATH
/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/apex/com.android.virt/bin:/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin
[exit 0]
```

**[measured]** No shell-invocable JS engine exists: none of the eleven names resolves on the full `PATH`, no matching executable is in the binary directories, and `node -v` exits 127.

**[inference]** Path 1 (embed JS) must ship its own runtime in the APK; there is nothing on the device to reuse. WebView's V8 exists only inside the WebView provider, not as a standalone or shell engine. This proves the absence of a shell engine, not the absence of JS inside app processes.

## 9. SELinux and shell privilege

```
$ adb -s 67291XEA32X1A7 shell getenforce
Enforcing
[exit 0]

$ adb -s 67291XEA32X1A7 shell id
uid=2000(shell) gid=2000(shell) groups=2000(shell),1004(input),1007(log),1011(adb),1015(sdcard_rw),1028(sdcard_r),1078(ext_data_rw),1079(ext_obb_rw),3001(net_bt_admin),3002(net_bt),3003(inet),3006(net_bw_stats),3009(readproc),3011(uhid),3012(readtracefs) context=u:r:shell:s0
[exit 0]
```

**[measured]** SELinux is `Enforcing` and the adb shell runs as uid 2000 (`shell`), not root. **[inference]** A prototype must be an installed app or otherwise work within shell's SELinux domain; no root-level runtime tricks are available.

## 10. What this settles, and what it does not

Settled by the outputs above:

| PR-0 unknown | Evidence | Result |
| --- | --- | --- |
| CPU ABI | Section 2 | arm64-v8a only, no 32-bit ABI |
| Kernel | Section 3 | Linux 6.1.172 GKI, aarch64 |
| Page size (getconf, /proc, config) | Section 3 | 4 KB on this boot; product advertises a 16 KB max |
| 16 KB compatibility of the installed build | Section 4 | `zipalign -P 16` passes, ELF `LOAD` align 0x4000 |
| RAM and storage | Section 5 | 7.4 GiB RAM (+3.6 GiB swap), 18 GB free on /data |
| Android version and patch | Section 6 | Android 17 / SDK 37 / patch 2026-12-05 |
| WebView provider and version | Section 7 | com.google.android.webview 161.0.8219.7 |
| JS engine on device | Section 8 | none shell-invocable |
| SELinux mode | Section 9 | Enforcing, shell non-root |

Not settled here (unchanged from the memo, section 9):

- Whether a Node 22+ nodejs-mobile artifact exists, how large it is, and whether its `libnode.so` is 16 KB aligned.
- The real APK size delta of each runtime.
- First-token latency on the device for either path.
- Whether pi-ai 1.10.0 works on Node 18 despite its declared floor.
- Whether the Kotlin rewrite of the tool loop is cheaper than the runtime maintenance burden.
- 16 KB runtime behavior: this boot is a 4 KB kernel, so it cannot exercise a 16 KB page size.

## 11. PR-0 recommendation, updated

The memo's provisional lean (section 7, item 2) was path 2, the Kotlin rewrite, for the core loop. **The Pixel 10a evidence does not change that lean.**

Why not:

- **[measured]** The device is arm64-v8a-only, with 7.4 GiB RAM and 18 GB free storage. That removes a resource objection to embedding Node, but it supports the Kotlin path equally, so it does not discriminate between them.
- **[measured]** No JS engine exists on the device. Path 1 still has to ship the whole runtime; nothing is gained from the platform.
- **[measured]** The device boots a 4 KB kernel, so it cannot even validate the 16 KB runtime requirement. The 16 KB question stays a packaging gate (`zipalign -P 16`, ELF alignment), which the current scaffold already passes.
- **[measured]** WebView is a modern Chromium 161, which helps the PR-9 plugin frontend and says nothing about hosting the agent core.
- **[documented in the memo]** The nodejs-mobile engine floor (published Node 18.20.4, pi-ai requires >= 22.19.0) and the ~60 MB payload are unchanged by anything measured here (memo sections 3, 5.1 and 7). They remain the reasons the memo leaned Kotlin.

The recommendation stands: prototype nodejs-mobile only if it can be built on Node >= 22.19.0, and keep QuickJS for the PR-9 plugin sandbox. Revisit the lean only if the prototype passes both the size budget and the first-token budget (memo section 7, item 4).

## 12. The single device prototype that remains

**One prototype: the nodejs-mobile host on Node >= 22.19.0, arm64-v8a only, 16 KB aligned, running the memo's fixed scenario.**

It must:

1. Ship an arm64-v8a-only, 16 KB-aligned (verified with `zipalign -P 16` and `llvm-readelf`) nodejs-mobile build at Node >= 22.19.0, not the published 18.20.4 artifact.
2. Run the fixed scenario defined in the memo (`android-spike/js-runtime/scenario/` on `android/pr0-js-runtime-spike`): one user message, one streamed fixture reply, one tool call, and one persisted `ChatRecord` version 2 read back after a force-stop and relaunch.
3. Measure the APK size delta against the PR-1 scaffold and cold-start-to-first-token against the trunk web baseline on the same network.

That is the only device test that can flip the lean, because it is the only one that produces the two numbers the memo makes the lean conditional on. **[inference]** The Kotlin side has no equivalent single make-or-break device test; its cost is an effort estimate, not a measurement.

Preconditions not met in this session: no JS engine exists on the device (section 8), and the Node 22+ nodejs-mobile artifact itself is still unbuilt and unverified (section 10). The device itself is ready for the prototype: arm64-v8a, enough RAM and storage, and a current WebView for the PR-9 side.
