# Android PR-0 slice A: JavaScript runtime for the pi agent core

Status: research record. No device run was possible on this machine. Date: 2026-12-21.
Base: `0f4252e283bce5b37b1f91fe8e6f505287e307d5`.
Scope: API-backed providers only. CLI providers (Claude Code, Antigravity) are out of scope permanently for this port, per `docs/android-port-plan.md`.
Companion structure: `android-spike/js-runtime/`.

This record answers one slice of the PR-0 question: **can an embedded JavaScript runtime on Android run the existing pi-ai / pi-agent-core agent code, and if so which one?** It does not settle path 1 (embed JS) versus path 2 (rewrite in Kotlin) on its own; that needs the device prototype described in section 8.

Evidence labels used throughout:

- **[measured]** observed in this session by a command or inspection recorded here.
- **[documented]** taken from an upstream source read today: package metadata, GitHub API, project docs, or the repository itself.
- **[inference]** follows from measured or documented facts, but was not directly observed.
- **[guess]** an estimate or expectation that a device prototype must replace with a measurement.

## 1. Environment check

The machine has Android SDK pieces but no Java runtime, no emulator and no device. Exact outputs:

```
$ java -version
The operation couldn’t be completed. Unable to locate a Java Runtime.
Please visit http://www.java.com for information on installing Java.
```

```
$ adb devices
* daemon not running; starting now at tcp:5037
* daemon started successfully
List of devices attached

```

The device list is empty. `adb version` reports `Android Debug Bridge version 1.0.41`, `Version 37.0.3-16887417`.

```
$ ls ~/Library/Android/sdk
build-tools
cmake
licenses
ndk
platform-tools
platforms
```

Contents of each directory: `build-tools` = 34.0.0, 35.0.0; `cmake` = 3.22.1; `ndk` = 27.2.12479018; `platforms` = android-35, android-36; `platform-tools` holds adb and fastboot; `licenses` holds the SDK license. There is no `emulator/` directory and no AVD (`~/.android/avd` does not exist). `ANDROID_HOME` and `ANDROID_SDK_ROOT` are unset. `gradle` exists at `/opt/homebrew/bin/gradle`, but it cannot start without a JDK. Node is v26.15.0 with npm 11.21.3.

Consequence **[measured]**: no APK can be assembled, no emulator can be launched and no on-device measurement can be taken here. This slice is therefore paper plus structure (fixtures, host contract, measurement protocol, results template), exactly as the brief allows.

## 2. The fixed scenario

PR-0 in the plan fixes the scenario: one user message, one streamed provider reply, one tool call, one persisted chat record. The spike encodes it in `android-spike/js-runtime/scenario/`:

1. Send one user message.
2. Stream one assistant reply from a recorded provider fixture.
3. Emit one tool call (`list_sessions`, a real tool name from `src/agent/tools/graph.ts:47`) and resolve it with a fixture result.
4. Persist the resulting `ChatRecord` (version 2, `src/core/contracts/chat.ts:24-57`), force-stop, relaunch and read it back.

Out of scope for the scenario: real network as a requirement (allowed as an optional live variant), OAuth, CLI providers, plugins, images.

## 3. What the repository asks of a JS runtime

| Requirement | Evidence in this repo | Why it matters |
| --- | --- | --- |
| ESM modules and JSON import attributes | `src/agent/models.ts:19` uses `import ... with { type: "json" }` | Older runtimes reject `with` syntax at parse time |
| `node:fs`, `node:path`, `process.env` | `src/agent/provider-events.ts:28-29,93` | A bare ECMAScript engine must shim or bridge these |
| `node:crypto` | `src/core/coverage.ts:22`, `src/core/graph.ts:52`, `src/server/custom-provider-http.ts:3` (HMAC) | Randomness, hashes and HMAC are used outside the server layer too |
| Streaming HTTP with async iterables | `next.config.ts:122-126` keeps pi-ai external because its providers are "runtime-loaded Node code (undici streams, catalog data)" | SSE token streaming is the core loop |
| Long-lived, reattachable event streams | `src/server/pi/ui-stream.ts:371-379` (per the plan) | Android process death must not lose a turn |
| Node `>=22.19.0` (published metadata) | npm registry metadata for `@earendil-works/pi-ai@1.10.0` and `pi-agent-core@1.10.0`, read 2026-12-21 **[documented]** | Any host below this version is unsupported by the pinned engine |
| arm64-v8a, 16 KB page alignment | Android 15+ requirement for native libraries **[documented]** | Play rejects 4 KB-aligned `.so` files |

The pi packages are MIT licensed **[documented]**: `@earendil-works/pi-ai` and `@earendil-works/pi-agent-core` both declare `license: MIT`, `type: module`, `engines.node: ">=22.19.0"` at version 1.10.0. pi-ai's dependencies include `openai`, `@anthropic-ai/sdk`, `@google/genai`, AWS Bedrock SDK packages and `http-proxy-agent` **[documented from the registry metadata]**. That is the real weight of the provider layer, not just the pi code.

## 4. Candidate matrix

| Candidate | Engine | License | ARM64 | Maintenance snapshot (2026-12-21) | APK payload | APIs it brings | Verdict for the agent core |
| --- | --- | --- | --- | --- | --- | --- | --- |
| QuickJS-NG + Android binding | QuickJS-NG 0.15.0 | MIT **[documented]** | Yes, bindings ship arm64-v8a **[documented]** | Active: GitHub push same day, 4.3k stars **[documented]** | ~1-2 MB per ABI **[guess]** | ECMAScript only: no fetch, crypto, streams, timers, fs **[documented from project docs]** | Not viable without a large host shim. Keep for the PR-9 plugin sandbox |
| J2V8 | V8 (embedded version unverified) | Eclipse project, license metadata not detected by GitHub API **[documented]** | arm64-v8a added in 6.3.4 **[documented]** | Revived Nov 2025, last push 2025-11-14 **[documented]** | Multi-MB per ABI **[guess]** | Bare V8 plus a thin Java binding: no Node APIs | Not viable; same gaps as QuickJS with a bigger payload |
| Hermes | Hermes bytecode VM | MIT **[documented]** | Yes | Maintained by Meta for React Native | ~3-5 MB per ABI **[guess]** | ECMAScript; `Intl` only through the platform, when enabled **[documented]** | Not a general Node host; no standalone shipping story reported |
| nodejs-mobile | Node.js 18.20.4 published; main branch has a v24.23.0 workflow **[documented, unverified release]** | Node license plus project terms; GitHub reports NOASSERTION **[documented]** | Yes: arm64-v8a, armeabi-v7a, x86_64 **[documented]** | Last repo push 2026-04-30; published release found is 18.20.4 **[documented]** | `libnode.so` = 62,475,584 bytes for arm64 **[documented]** | Full Node: fetch/undici, crypto, streams, fs, ESM | The only plausible path-1 host, but the engine floor and payload conflict with the project's gates |
| WebView (V8) | Chromium V8 inside Android System WebView | System component | Yes | Updated with the OS/Play | ~0 MB | Browser APIs: fetch, streams, `crypto.subtle` in secure contexts; no Node | Not for the agent core. It is already the natural PR-9 plugin frontend host |

Also considered and rejected: GraalJS (JVM-hosted, needs GraalVM/Truffle, not a supported Android target, large payload) and JavaScriptCore (no standard Android embedding).

## 5. Candidate findings

### 5.1 nodejs-mobile

**Facts.**

- It embeds a full Node.js in a background thread, with a Java bridge. Android ABIs are arm64-v8a, armeabi-v7a and x86_64. **[documented]**
- The published core library release found today is v18.20.4. Node 18 reached end of life in April 2025. **[documented]**
- The repository's main branch shows a "v24.23.0" update workflow, and its last push was 2026-04-30. Whether a Node 24 release artifact exists is unverified. **[documented; release itself unverified]**
- `libnode.so` for arm64 measures 62,475,584 bytes in a published write-up; older React Native plugin binaries were 25.4 MB and 27.4 MB. **[documented, size varies by build]**
- The 16 KB page-alignment fix was merged to main on 2025-11-13; a capawesome fork published an 18.20.4 build with 16 KB alignment. Shipping the upstream 4 KB-aligned binary to Play is blocked. **[documented]**
- pi-ai 1.10.0 declares Node `>=22.19.0`. **[documented]**

**Read.**

- It is the only candidate that supplies fetch/undici, crypto, streams, fs and ESM without reimplementing Node. **[inference]**
- Its published Node version is below pi-ai's engine floor, so even this candidate is unsupported until a newer build ships or is built. **[inference]**
- Native libraries are stored uncompressed in APKs when they are loaded directly, so the arm64 APK grows by roughly the `.so` size, not its compressed size. That alone exceeds the PR-1 50 MB empty-app budget. **[inference from the documented size]**
- Running a full Node event loop inside the app process is a substantial security and maintenance surface: Node 18 is EOL and receives no security fixes. **[inference]**

### 5.2 QuickJS / QuickJS-NG

**Facts.** MIT licensed, actively developed (push on 2026-12-21), small C library, no JIT, ECMAScript-only with host-provided event loop. Android AAR bindings exist (`OpenQuickJS/quickjs-android`); one popular binding has a filed 16 KB page-alignment issue. ES modules are supported through the module loader. No `fetch`, WebCrypto, streams, timers or fs exist in the engine; hosts add them (for example nginx's njs adds WebCrypto, and quickjs-wasi exposes an optional fetch adapter). **[documented]**

**Read.** A QuickJS host would need to implement fetch with streaming bodies, `AbortController`, `TextDecoder`, timers, `crypto` (randomUUID, SHA-256, HMAC) and Node builtin shims before pi-ai could even import. That is a Node compatibility layer, not a binding. It is an excellent fit for untrusted plugin backends at PR-9, where a small sandbox is the point. **[inference]**

### 5.3 J2V8 / V8

**Facts.** Java bindings over V8. Version 6.3.4 reached Maven Central in November 2025 after a build modernization that added arm64-v8a and 16 KB page support. GitHub reports no license metadata and the last push was 2025-11-14. The embedded V8 version was not verified here. **[documented]**

**Read.** V8 gives fast ECMAScript but J2V8 gives no Web/Node APIs. The same host shims as QuickJS are required, on a larger payload, with an older API surface and an unverified JS feature level. Not worth prototyping for the agent core. **[inference]**

### 5.4 Hermes

**Facts.** MIT licensed, bytecode-oriented engine built by Meta for React Native. Android `Intl` support exists only when enabled and only on Apple/Android platforms. It has no Node APIs. A third-party engineering note describes it as having no standalone shipping story. **[documented for license/Intl; the shipping opinion is a source's opinion]**

**Read.** Hermes is optimized for React Native app startup, not for hosting a Node-shaped agent. Embedding it standalone means building it from source and writing the same host layer. Not recommended. **[inference]**

### 5.5 WebView

**Facts.** Android System WebView is a Chromium/V8 browser component updated with the OS. It already exists on every device, so the payload cost is zero. It provides browser `fetch`, streams, `crypto.subtle` (secure contexts) and workers. It does not provide Node builtins. **[documented for the platform; API availability varies by WebView version]**

**Read.** It is the right host for plugin *frontends* (PR-9), which are DOM-shaped already. It is the wrong host for the agent core: no `node:fs`/`process`, JS on the UI thread unless a worker is used, and a browser security model that does not match a long-running background agent. **[inference]**

## 6. Could this repo's compiled JS bundle plausibly run?

**Measured here:** there is no `node_modules`, no compiled bundle and no build output for the agent in this checkout (`node_modules` is absent; the only `build/` content is desktop icons). Nothing can be compiled or executed on this machine without installing dependencies.

**Documented:** pi-ai is ESM, declares Node `>=22.19.0`, pulls provider SDKs and proxy-agent packages, and the repo deliberately keeps it external because it is runtime-loaded Node code with undici streams and JSON catalogs (`next.config.ts:104-126`). The app's agent path also imports `node:fs`, `node:path`, `process.env` and `node:crypto`.

**Verdict per host:**

- **nodejs-mobile:** plausible for pi-agent-core and most of pi-ai, unproven. Risks: the published Node 18.20.4 is below the engine floor; `with { type: "json" }` attributes; provider catalog JSON files loaded at runtime; the AWS/OpenAI/Anthropic SDK dependency weight; native addons (none needed for API-key providers, expected).
- **QuickJS, Hermes, J2V8, WebView:** not plausible without a Node compatibility layer. The bundle would fail at import time on `node:fs`, `node:crypto` or undici, before any agent logic runs.

## 7. Recommendation

1. **Runtime level: nodejs-mobile is the only JS runtime worth prototyping for the agent core.** QuickJS, Hermes, J2V8 and WebView are rejected for this role by the API-surface requirement. If a prototype is run, it must use an arm64-v8a-only Node build at or above 22.19.0 (built from main or a verified release), not the published 18.20.4 artifact.
2. **Path level (provisional, pending the PR-0 device prototype): lean path 2, the Kotlin rewrite, for the core loop.** The only viable embedded-JS host is a ~60 MB, Node-version-behind library with an EOL Node 18 release, while the app's storage layer is being replaced by Room/SQLite anyway (PR-3). Kotlin plus OkHttp/Ktor covers the provider streaming part without shipping a second runtime.
3. **Keep QuickJS for the PR-9 plugin-backend gate.** It is the one place a small sandboxable ECMAScript engine is the right shape. Do not conflate that with running the agent.
4. Revisit 2 only if the nodejs-mobile prototype passes both the size budget and the PR-0 first-token budget.

This recommendation changes if a maintained nodejs-mobile release on Node 22+ appears with a materially smaller payload, or if the Kotlin rewrite of the tool loop turns out to be larger than the plan assumes.

## 8. What a real device prototype must prove

No box below can be checked on this machine. Each maps to a PR-0 checkbox in `docs/android-port-plan.md:73-75`.

**Build and packaging**

1. `assembleDebug` succeeds with arm64-v8a only; record the exact runtime artifact and Node/engine version. **[unit]**
2. APK size delta versus the PR-1 scaffold, measured, not estimated. Fail if the empty scaffold exceeds 50 MB (PR-1) or the runtime adds more than the recorded budget.
3. Native libraries are 16 KB aligned and the APK installs on an Android 15+ device.

**Unit (recorded fixtures)**

4. The fixed scenario runs against the recorded provider fixture on each prototype: one user message, a streamed reply (at least N text deltas), one tool call, one persisted record.
5. `with { type: "json" }` parses; provider catalog JSON loads from assets.
6. `crypto`: randomUUID, SHA-256 and HMAC produce the same vectors as Node on the desktop.
7. The bundle imports with no `node:*` module left unsatisfied other than those the harness intentionally bridges.

**Live (physical device)**

8. One real API-key provider streams a reply; the tool call lands; the record survives a force-stop and relaunch (read back as `ChatRecord` version 2).
9. Background the app mid-stream and reattach; the transcript is complete.

**Perf**

10. Cold start to first token on the device, against the trunk web baseline on the same network. Fail if the chosen path is more than 2 seconds slower.
11. Memory and CPU: RSS after five turns, no ANR, no thermal throttle that stalls streaming.

**Security and operations**

12. API keys live in Android Keystore and are not persisted by the JS runtime or written to logs.
13. The runtime has no child-process, shell or unrestricted filesystem capability in the shipped build.

## 9. What remains unknown

- Whether a Node 22+ nodejs-mobile artifact exists and how large it is.
- The real APK delta of each runtime (all size numbers besides the documented `libnode.so` are guesses).
- Actual first-token latency on a phone for either path.
- Whether pi-ai 1.10.0 works at all on Node 18 despite its declared floor.
- Whether the Kotlin rewrite of the tool loop is cheaper than the runtime maintenance burden. That is the other half of PR-0.
