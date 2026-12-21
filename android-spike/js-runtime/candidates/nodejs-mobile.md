# Candidate: nodejs-mobile

Status: evaluated on paper. No device run.

## Snapshot

| Field | Value |
| --- | --- |
| Project | `nodejs-mobile/nodejs-mobile` |
| Engine | Full Node.js in a background thread, Java bridge |
| License | Node license plus project terms; GitHub API reports `NOASSERTION` **[documented]** |
| ABIs | arm64-v8a, armeabi-v7a, x86_64 **[documented]** |
| Latest release found | v18.20.4 (Node 18, EOL April 2025) **[documented]** |
| Repo activity | Last push 2026-04-30; a v24.23.0 workflow exists on main **[documented, release unverified]** |
| 16 KB pages | Fix merged to main 2025-11-13; capawesome fork ships an aligned 18.20.4 **[documented]** |
| Payload | `libnode.so` arm64 = 62,475,584 bytes in a published write-up **[documented]** |

## Why it is the only plausible path-1 host

It is the only candidate that gives the agent code the APIs it imports: `fetch`/undici with streaming bodies, `node:crypto`, `node:fs`, `node:path`, `process.env`, ESM and async iterators. QuickJS, Hermes, J2V8 and WebView would each require reimplementing a Node compatibility layer before pi-ai could import.

## Conflict with the project's gates

1. **Engine floor.** `@earendil-works/pi-ai@1.10.0` declares Node `>=22.19.0` **[documented]**. The published nodejs-mobile artifact is Node 18.20.4 **[documented]**. Running the pinned engine on it is unsupported whether or not it happens to work.
2. **Size.** The arm64 `libnode.so` alone is ~62.5 MB uncompressed **[documented]**. Android loads native libraries directly from the APK when `extractNativeLibs=false`, so the APK grows by roughly that amount, not by a compressed fraction **[inference]**. PR-1 fails an empty scaffold above 50 MB.
3. **Maintenance.** Node 18 has no security support. The project's release cadence is slow even though the repo is alive.

## What the device prototype must add

- A throwaway Android app that packages the arm64-v8a `libnode.so` and the Java bridge.
- An asset pipeline that extracts the bundled agent JS and provider catalog JSON to the app's files directory.
- A Kotlin `HostBridge` implementation over Room or SQLite, matching `harness/host-api.d.ts`.
- A version assertion that fails loudly below Node 22.19.0.
- The 16 KB-aligned build, installed on an Android 15+ device.

## Verdict

Prototype only if path 1 is pursued, and only with a Node 22+ build. It is the sole JS runtime that can plausibly run the existing agent stack; it is also the heaviest and the least version-current. See `docs/android-pr0-js-runtime.md` section 7.
