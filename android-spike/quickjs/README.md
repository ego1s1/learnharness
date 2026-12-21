# QuickJS-NG Android compile spike

Status: compile-only spike. No device or emulator is attached on this machine,
so nothing here is a runtime measurement. Date: 2026-12-22.
Scope: PR-9 option B (WebView frontend + QuickJS backend) from
`docs/android-plugins-spike.md`, gated on the PR-0 runtime decision in
`docs/android-pr0-js-runtime.md`. Nothing was committed, pushed or opened as a PR.

## 1. Source and license

| Field | Value |
| --- | --- |
| Engine | QuickJS-NG (quickjs-ng/quickjs) |
| Exact version | v0.18.0, released 2026-11-01 (`QJS_VERSION_MAJOR/MINOR/PATCH` = 0/18/0 in `vendor/quickjs.h:1500-1503`) |
| Artifact | `quickjs-amalgam.zip` from the v0.18.0 GitHub release |
| URL | https://github.com/quickjs-ng/quickjs/releases/download/v0.18.0/quickjs-amalgam.zip |
| Archive SHA-256 | `6c05066a6b62b483e2ba0f83d7a16688c6958182b214bfd693529434cef84a9e` |
| Contents | `quickjs-amalgam.c` (89,980 lines), `quickjs.h`, `quickjs-libc.h` |
| License | MIT, `vendor/LICENSE`, fetched from the v0.18.0 tag |
| License URL | https://raw.githubusercontent.com/quickjs-ng/quickjs/v0.18.0/LICENSE |
| License SHA-256 | `96f73f9d2a16c21a36b418f06073be26e7d6d5e7c1bc99756b21a4f2c74ef171` |

`vendor/LICENSE` begins:

```
The MIT License (MIT)

Copyright (c) 2017-2026 Fabrice Bellard
Copyright (c) 2017-2024 Charlie Gordon
Copyright (c) 2023-2026 Ben Noordhuis
Copyright (c) 2023-2026 Saúl Ibarra Corretgé
```

The PR-0 memo recorded QuickJS-NG 0.15.0 on 2026-12-21; 0.18.0 is the current
release and is what this spike builds. The archive does not ship a license file
of its own, so `vendor/LICENSE` is fetched separately from the same tag.

## 2. What is built

```
android-spike/quickjs/
  CMakeLists.txt        minimal Android shared-library target
  src/lh_eval.c         the C entry point
  vendor/               QuickJS-NG v0.18.0 amalgamation + LICENSE
  build/                CMake/Ninja output (libquickjs.so)
  configure.log         CMake configure output
  build.log             full verbose clean-build log (718 upstream warnings, exit 0)
  symbols.txt           llvm-nm -D --defined-only, demangled
  sha256.txt            hash of the built library
  libquickjs-stripped.so  llvm-strip --strip-unneeded copy of the library
```

`src/lh_eval.c` exposes three symbols:

```c
const char *lh_eval(const char *source);  // evaluate JS, return result as UTF-8
void        lh_free(const char *text);    // free a string returned by lh_eval
const char *lh_version(void);             // "0.18.0"
```

`lh_eval` evaluates one string in the global scope with `JS_EVAL_TYPE_GLOBAL`.
A value result is converted with `JS_ToCString`; an uncaught exception is
returned as its string form (for example `SyntaxError: ...`). The runtime and
context are created lazily once and are process-global, so calls must be
single-threaded. The returned string is heap-allocated and owned by the caller.

The CMake target links `m` and requests 16 KB LOAD alignment:

```cmake
target_link_options(quickjs PRIVATE -Wl,-z,max-page-size=16384)
```

That flag is required: NDK 27.2 defaults arm64 LOAD segments to 4 KB
(`Align 0x1000`), and Android 15+ needs 16 KB.

## 3. Exact build commands and status

Environment: NDK `27.2.12479018` at
`/Users/priyanshu/Library/Android/sdk/ndk/27.2.12479018`, CMake 4.5.1,
Ninja 1.13.2, host macOS arm64 (`darwin-x86_64` prebuilt NDK toolchain path).

Configure (exit 0; only NDK/CMake deprecation warnings):

```sh
NDK=/Users/priyanshu/Library/Android/sdk/ndk/27.2.12479018
cmake -S android-spike/quickjs -B android-spike/quickjs/build -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=$NDK/build/cmake/android.toolchain.cmake \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release
```

Build (exit status **0**):

```sh
cmake --build android-spike/quickjs/build --verbose
```

Compiler: NDK clang 18.0.3, target `aarch64-none-linux-android26`:

```
clang --target=aarch64-none-linux-android26 --sysroot=.../sysroot -fPIC -g -DANDROID \
  -fdata-sections -ffunction-sections -funwind-tables -fstack-protector-strong \
  -no-canonical-prefixes -D_FORTIFY_SOURCE=2 -Wformat -Werror=format-security \
  -O3 -DNDEBUG ...
```

The link line ends with:

```
-Wl,--build-id=sha1 -Wl,--no-rosegment -Wl,--no-undefined-version -Wl,--fatal-warnings \
-Wl,--no-undefined -Wl,--gc-sections -Wl,-z,max-page-size=16384 ... \
-Wl,-soname,libquickjs.so -o libquickjs.so ... -lm -latomic -lm
```

The build reports `718 warnings generated` from the upstream amalgamation
(mostly unused static functions under `-Wall -Wextra`). There are no errors.

## 4. Artifact

Path: `android-spike/quickjs/build/libquickjs.so`
SHA-256: `bec5d59a00bd33cfb82a6ce1c6383cfa71fd570c8b8b6702e815d69af38d56de`

```
$ file android-spike/quickjs/build/libquickjs.so
android-spike/quickjs/build/libquickjs.so: ELF 64-bit LSB shared object, ARM aarch64,
version 1 (SYSV), dynamically linked, BuildID[sha1]=71f1e618..., with debug_info, not stripped
```

`llvm-readelf -h`:

```
Class:                             ELF64
Data:                              2's complement, little endian
Type:                              DYN (Shared object file)
Machine:                           AArch64
```

`llvm-readelf -l` LOAD segments after the 16 KB flag:

```
Type           Offset   VirtAddr           PhysAddr           FileSiz  MemSiz   Flg Align
LOAD           0x000000 0x0000000000000000 0x0000000000000000 0x113e50 0x113e50 R E 0x4000
LOAD           0x113e50 0x0000000000117e50 0x0000000000117e50 0x006aa0 0x0071b0 RW  0x4000
LOAD           0x11a8f0 0x00000000001228f0 0x00000000001228f0 0x000010 0x000080 RW  0x4000
```

Size:

| Artifact | Bytes |
| --- | --- |
| `build/libquickjs.so` (unstripped, `-g`) | 6,899,896 |
| `libquickjs-stripped.so` (`llvm-strip --strip-unneeded`) | 1,159,688 |

The stripped figure is the realistic per-ABI APK payload; the PR-0 memo guessed
~1-2 MB per ABI, so the guess is confirmed for arm64-v8a.

## 5. Symbols and dependencies

`llvm-nm -D --defined-only` reports **325** exported dynamic symbols, of which
**255** are `JS_*`. Key entries (full list in `symbols.txt`):

```
000000000003bb64 T JS_NewRuntime
000000000004052c T JS_NewContext
0000000000049678 T JS_GetException
0000000000067c34 T JS_Eval
0000000000112558 T lh_eval
00000000001126c0 T lh_free
00000000001126c4 T lh_version
```

Undefined dynamic symbols resolve only against bionic `libc.so` (`malloc`,
`pthread_*`, `__system_property_get`, fortified `__*_chk`, math functions),
`libm.so` and `libdl.so`. `llvm-readelf -d`:

```
NEEDED  Shared library: [libm.so]
NEEDED  Shared library: [libdl.so]
NEEDED  Shared library: [libc.so]
```

There is no `libc++_shared`, no `liblog` and no other dependency. All `JS_*`
symbols are exported because the spike uses default visibility; a shipping
build would hide them with a version script or `-fvisibility=hidden`.

## 6. What still needs a device

This spike proves compilation, ABI, alignment and payload only. Still open:

1. Run a backend-shaped JS snippet (a module wrapper with `require`, a host
   `ctx.call` function, and an async function) and check the result round-trips.
2. Measure cold-start time: load `libquickjs.so`, create runtime/context, eval
   the first snippet.
3. Measure memory: RSS after loading the library and after N evaluations, plus
   the `JS_SetMemoryLimit` ceiling a sandbox would need.
4. Verify interruption/teardown: abort a running eval and free the context
   without leaking, since plugin activation can be cancelled.
5. Install an APK containing the 16 KB-aligned library on an Android 15+
   device and confirm it loads.
6. Measure the real APK size delta against the PR-1 scaffold, not just the `.so`.

## 7. Go/no-go lean

**GO at the compile gate for PR-9 option B; no change to PR-0's rejection of
QuickJS for the agent core.**

- Against the PR-0 memo's PR-1 budget (empty scaffold must stay under 50 MB),
  one 1.16 MB stripped arm64 library is cheap: it is roughly 2% of that budget,
  and even the multi-ABI case stays small.
- Against the PR-0 memo's ~1-2 MB per-ABI guess, 1.16 MB is measured and inside
  the guess.
- The memo's 2-second first-token budget ("fail if the chosen path is more than
  2 seconds slower" than the trunk web baseline) belongs to the agent core,
  which this spike does not address. QuickJS still lacks fetch, streams, crypto, timers and
  Node builtins, so the memo's "keep it for the PR-9 plugin sandbox" verdict is
  unchanged.
- What could still flip the PR-9 decision is runtime behavior, not size: eval
  startup, memory per plugin context, and whether a real `backend.cjs` runs under
  a CommonJS shim. Those are items 1-4 above and need a device.

Verdict on this task: **PASS** for the compile-only scope (build exit 0, `.so`
present, arm64-v8a, 16 KB aligned, no unexpected dependencies), with the device
proof list above still outstanding.
