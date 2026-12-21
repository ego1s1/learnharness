# Android port plan

Status: plan only. No implementation starts until the operator gives an explicit go.

## What changes

Learnharness gains a fully on-device Android app. The phone holds the data, the keys, and the agent turns. There is no companion server and no loopback Next server on the device.

The current product cannot run on Android as-is. Measured evidence:

- The Next standalone server is a Node process. Electron spawns it as a child with `ELECTRON_RUN_AS_NODE=1` on a free loopback port (`electron/main.cjs:232-278`). Android has no equivalent host process in this codebase.
- Native server dependencies are pinned per desktop OS in `next.config.ts:73-131` (`@napi-rs/canvas`, `@resvg/resvg-js`, `photon-node`, `sherpa-onnx-node`, `pdfjs-dist` legacy build). None of this tracing produces an Android artifact.
- Child processes are load-bearing today. Local STT forks a sherpa-onnx worker, session evidence forks a `node:sqlite` worker, Claude Code and Antigravity spawn external CLIs, and headless demo rendering drives CDP through Puppeteer (`src/server/local-stt/worker.cjs`, `src/server/session-query/sqlite.cjs`, `src/agent/claude-code/launch.ts`, `src/agent/subagents/headless.ts`).
- All mutable state sits behind sync-fs adapters in `src/store/*` with atomic temp-file-plus-rename writes (`src/store/atomic-write.ts`). The single relocation seam is `LH_DATA_DIR` (`src/server/config.ts:20-35`).
- The web UI assumes a desktop. The Electron window floor is 640px, the right panel is a permanent second column, floating windows are draggable panels with resize grips, keyboard shortcuts are primary navigation, and hover and right-click carry meaning (`electron/main.cjs:387`, `components/right-panel.tsx`, `components/floating-window.tsx`, `src/core/keyboard.ts`).
- There is no mobile scaffolding to reuse. No Capacitor, Tauri, React Native, PWA manifest, or service worker exists in `package.json`. Measured.

Reusable assets, also measured:

- `src/core` is about 89 TypeScript files and claims browser-safe purity in its barrel (`src/core/index.ts:1-16`). Most domain logic has no platform calls. Known exceptions are `src/core/keyboard.ts` (localStorage and DOM events) and `src/core/coverage.ts:22` (`node:crypto`).
- Storage is already behind ports. `src/core/ports.ts` defines chat, graph, job, settings, theme, prompt-override, auth, and plugin-record stores as interfaces. Adapters live server-side. This is the port seam.
- `SessionModel` in `components/session-core.ts` is a renderer-free class with an injectable fetch. It is the most portable client logic in the repo.
- Turn streaming is already reattachable. `POST /api/chat` acknowledges and closes. The client reattaches to a streamed event log (`src/server/pi/ui-stream.ts:371-379`). Android process death needs exactly this property.
- The test suites are reusable as specifications. `npm test` runs about 521 files under the Node test runner, and golden fixtures under `tests/fixtures/golden-data/` exercise saved records through production paths.

## Decisions already made

- Architecture: fully on-device. No companion server.
- Scope: core loop MVP first. Plugins and dictation are parity items with their own gates, in that order of risk.
- UI parity means visual parity. The Android UI replicates the desktop app's own aesthetics and colorschemes, token for token from `app/globals.css` (`--background #141414`, `--foreground #e6e6e6`, `--muted #1c1c1c`, `--border #434343`, `--lh-accent #8d8d8d`), including user themes from `src/core/themes.ts`. Compose is the toolkit, Material UI components and the Material color scheme are not the design. Custom primitives over desktop tokens, one theme entry point, in PR-1.
- CLI providers are out of scope permanently for this port. Claude Code and Antigravity are local CLI subprocesses today (`src/agent/claude-code/launch.ts`, `src/agent/antigravity/acp-agent.ts`) and no Android binary exists for either. Only API-backed providers port. The same cut applies to the other subprocess surfaces with no on-device equivalent: the sherpa-onnx dictation worker, the `node:sqlite` session-evidence worker, and Puppeteer-driven headless demo rendering. Each of those is replaced by a platform equivalent where one exists (PR-8) or dropped where none does.

## Open decision that PR-0 must settle

The agent runtime question. Provider streaming and agent turns today run on `@earendil-works/pi-ai` and `pi-agent-core` as unbundled external Node code (`next.config.ts:104-110`). On-device there are two candidate paths.

1. Embed a JavaScript runtime on Android and run the existing TypeScript agent code, recompiled, inside the app process.
2. Rewrite the provider and agent layer natively in Kotlin against the `src/core` contracts.

PR-0 prototypes both paths against one fixed scenario and records the cost of each. Path 1 preserves the most code and carries runtime risk. Path 2 drops the pi-ai catalog, OAuth flows, and tool semantics to a rewrite. No later PR starts until this record exists. This is a measured decision, not a preference.

## PR landing order and dependency graph

Landing order is PR-0 through PR-10. PR-3 and PR-4 depend on PR-0, PR-1, and PR-2. PR-5 depends on PR-3 and PR-4. PR-6, PR-7 depend on PR-5. PR-8 through PR-10 depend on PR-7. Within that chain, PR-6 and PR-8 touch disjoint files and may branch from trunk independently once PR-5 lands. Everything from PR-5 onward that changes an interaction is review-gated before merge.

```text
PR-0 spike and decision record
  |
PR-1 Android scaffold
  |
PR-2 Core contracts port ------
  |                            |
PR-3 Local persistence <-------+
  |
PR-4 Providers and keys (needs PR-0 outcome)
  |
PR-5 Chat core loop (review-gated)
  |----------------\
PR-6 Settings      PR-7 Graph basics (review-gated)
  |                  |
  +--------+---------+
           |
PR-8 Dictation (review-gated)
PR-9 Plugins (review-gated, gate inside)
PR-10 Packaging and release
```

## PR-0 - Runtime spike and decision record

- Depends on: nothing. Branches from trunk.
- Files it may touch: a throwaway spike directory outside the app build, plus this plan's decision record section. Nothing under `app/`, `components/`, or `src/server/` merges.
- The one change: prototype both on-device runtime paths against one fixed scenario, which is one user message, one streamed provider reply, one tool call, and one persisted chat record.
- Result you see: a written record in this file naming the chosen path, the measured startup cost, the streamed-token latency, and what each path gives up.
- [ ] Unit: the fixed scenario runs against recorded provider fixtures on both paths.
- [ ] Live: on a physical Android device, send the fixed prompt through each prototype and confirm the reply streams, the tool call lands, and the record survives process death.
- [ ] Perf: cold start to first token on the device. Probe is the scenario timer. Baseline is measured on trunk web build first. Fail if the chosen path is more than 2 seconds slower to first token than the web baseline on the same network.

## PR-1 - Android project scaffold

- Depends on: PR-0.
- Files it may touch: new `android/` project, root CI workflow, `.gitignore`. No changes to `src/` or `components/`.
- The one change: a buildable Kotlin and Jetpack Compose app with one empty screen, pinned SDK levels, and CI that assembles a debug APK. The empty screen is styled from the desktop tokens in `app/globals.css` behind one theme entry point. No Material3 color scheme or Material components as the visual design.
- Result you see: the app installs and opens on an emulator and shows the empty screen. CI is green on the PR.
- [ ] Unit: `assembleDebug` and lint pass in CI. No Android tests exist yet, so this box is compile and lint only.
- [ ] Live: install the CI artifact on an emulator, launch it, confirm the empty screen is visible.
- [ ] Perf: debug APK size recorded in CI output. Probe is the CI artifact size. Baseline is recorded on this PR since no Android baseline exists. Fail if the empty app exceeds 50 MB, which would mean a runtime payload leaked into the scaffold.

## PR-2 - Core contracts port

- Depends on: PR-1.
- Files it may touch: Kotlin counterparts of `src/core/contracts/*`, `src/core/settings.ts`, `src/core/settings-resolution.ts`, `src/core/view.ts`, `src/core/pending.ts`, and the session projection logic. Web code is read-only reference.
- The one change: the shared data shapes and projection rules exist in Kotlin, proven against the existing golden fixtures.
- Result you see: Kotlin tests load `tests/fixtures/golden-data/` records and assert the same projections the web tests assert.
- [ ] Unit: golden fixture tests pass in Kotlin. Failing fixtures are listed in the PR, not silently skipped.
- [ ] Live: not applicable to a library PR. The live box is PR-5, which renders these projections on screen.
- [ ] Perf: fixture projection time on the JVM. Probe is the test suite timer. Baseline is `npm test` time for the same fixtures on trunk. Fail if projection is more than 5 times slower per record.

## PR-3 - Local persistence

- Depends on: PR-2.
- Files it may touch: Room or SQLite adapters implementing the `src/core/ports.ts` interfaces, a migration reader for the JSON and JSONL formats under `src/store/*`, and Keystore-backed secret storage replacing `auth.json`.
- The one change: chats, settings, graph ledgers, jobs, and keys persist on-device in a database, with a one-time import path from the existing file formats for users moving data over.
- Result you see: the app writes a chat, kills its process, relaunches, and reads the same chat back. Keys never appear in plaintext files or logs.
- [ ] Unit: port contract tests run against the adapters. Migration tests cover one chat record, one settings delta, and one graph ledger from the golden fixtures.
- [ ] Live: on a device, create a chat, force-stop the app, relaunch, and confirm the chat and settings are intact.
- [ ] Perf: time to load the 100 most recent chats. Probe is a repeatable loop over the fixture dataset in a test. Baseline is the equivalent JSON read on trunk, measured first. Fail if the on-device read is slower than the trunk file read on the same dataset.

## PR-4 - Providers and keys on-device

- Depends on: PR-0 outcome, PR-3.
- Files it may touch: the provider layer chosen in PR-0, model catalog handling, and the keys UI backed by Keystore. Subscription OAuth that today lives in Electron main (`electron/chatgpt.cjs`, `electron/subscriptions.cjs`) is out of scope for this PR.
- The one change: a user can paste a provider API key, pick a model, and get a streamed completion stored as a chat record.
- Result you see: one real provider call from the device streams tokens into a persisted chat.
- [ ] Unit: recorded-stream fixtures replay through the provider layer and produce the same event shapes as `src/core/events.ts`.
- [ ] Live: on a device with a real key, run one conversation of at least five turns and confirm reattachment after backgrounding the app mid-stream.
- [ ] Perf: time to first token. Probe is the live scenario timer. Baseline is the trunk web client time to first token on the same network, measured first. Fail if on-device first token is more than 1 second slower.

## PR-5 - Chat screen and session list

- Depends on: PR-3, PR-4. Review-gated.
- Files it may touch: Android chat UI, session list, composer, and the equivalent of `SessionModel` behavior over the on-device store. Desktop-only surfaces (right panel column, floating windows, hover toolbars, keyboard registry) are explicitly not ported in this PR. Side threads and the selection toolbar are deferred unless the prototype shows they fit a single-column layout cleanly.
- The one change: the core loop works on a phone, visually a sibling of the desktop app. List sessions, open one, send a message, watch it stream, ask a question dock item, get the answer. Same colorschemes, same prose typography (lh-cmu at 16px, 1.5 leading, 900-weight headings), same transcript and composer proportions, adapted to one column. A side-by-side screenshot against desktop is part of this PR's evidence.
- Result you see: a single-column chat that a phone user can complete one full study exchange in, with no hover, no right-click, and no keyboard shortcuts required.
- [ ] Unit: session state tests cover send, stream, error, and reattach without a UI.
- [ ] Live: on a device, complete the five-turn scenario from PR-4 through the UI, rotate the device mid-stream, background the app mid-stream, and confirm the transcript is intact in all three cases.
- [ ] Perf: scroll frame time during streaming. Probe is Android Studio GPU profiling on the test device. Baseline is the trunk web transcript frame time in Chrome on the same device class, measured first. Fail if sustained frame time exceeds 32 ms while tokens stream.

## PR-6 - Settings, themes, and appearance

- Depends on: PR-5. May branch independently of PR-7 after PR-5.
- Files it may touch: Android settings screens mapped to the per-section replace-whole writes the web client uses (`components/settings/settings-dialog.tsx:301-327`), theme import, and the `localStorage` keys enumerated in the client map (sidebar state, keymap, graph camera) moved to DataStore.
- The one change: every setting the web app exposes is reachable and persists on-device.
- Result you see: change a setting on the phone, restart the app, and the setting holds.
- [ ] Unit: settings shape and resolution tests mirror `src/core/settings-resolution.ts` expectations.
- [ ] Live: on a device, change one setting in each section, force-stop, relaunch, and confirm all values.
- [ ] Perf: settings screen open time. Probe is the scenario timer. Baseline measured on trunk web first. Fail if cold open exceeds the web baseline by more than 500 ms.

## PR-7 - Graph basics

- Depends on: PR-5. Review-gated.
- Files it may touch: Android graph list and chain views first. The canvas (`components/graph-canvas.ts`, force layout via `d3-force`) ports only after the list view ships, since touch gestures replace wheel zoom and right-click menus.
- The one change: a user can see their chains and nodes on the phone and navigate them by touch.
- Result you see: the chain table renders on a phone-width screen and every row opens its target.
- [ ] Unit: chain projection tests against golden fixtures.
- [ ] Live: on a narrow device, open home, open a chain, follow it to a session, and back. No horizontal scroll at 360dp width.
- [ ] Perf: home screen time to first render with the fixture dataset. Probe is the scenario timer. Baseline is trunk web home render on the same dataset, measured first. Fail if more than 2 times slower.

## PR-8 - Dictation

- Depends on: PR-7. Review-gated.
- Files it may touch: Android speech recognition integration replacing both the Deepgram browser client (`components/dictation-engines.ts`) and the on-device sherpa-onnx worker (`src/server/local-stt/`). The sherpa model download path has no Android equivalent in the lockfile and is not ported.
- The one change: the composer dictation button works with the platform recognizer.
- Result you see: speak a sentence in the composer on a device and the words land in the draft.
- [ ] Unit: recognizer result mapping tests with recorded inputs.
- [ ] Live: on a device, dictate a 20-word sentence and confirm it lands in the draft with no desktop audio worklet involved.
- [ ] Perf: time from button press to first interim result. Probe is the scenario timer. Baseline is trunk web dictation first-result time, measured first. Fail if more than 1 second slower.

## PR-9 - Plugins

- Depends on: PR-7. Review-gated. Contains its own gate.
- Files it may touch: a WebView-hosted plugin frontend runtime, since every plugin mounts into a raw `HTMLElement` (`src/core/plugins.ts:212` and siblings) and the host UI kit in `components/plugin-ui-host.tsx` is DOM-shaped. Plugin backends are Node `.cjs` modules that run server-side today. On-device they cannot run as-is.
- The gate: before building, decide whether plugin backends run in the embedded runtime from PR-0, are rewritten per plugin in Kotlin, or are dropped on Android. The frontend WebView host proceeds either way. Until the gate closes, this PR ships the host with core plugins only.
- The one change: at least one core plugin renders and responds inside the Android app through the WebView host.
- Result you see: install a core plugin on the phone, open its view, and interact with it.
- [ ] Unit: plugin manifest and registration contract tests against `src/core/plugins.ts` shapes.
- [ ] Live: on a device, enable the chosen core plugin, open its surface, complete its primary action, and confirm the result reaches the transcript or view.
- [ ] Perf: plugin view first render time. Probe is the scenario timer. Baseline is trunk web plugin view render, measured first. Fail if more than 3 times slower.

## Out of scope - CLI and subprocess providers

Claude Code and Antigravity do not port. Both are spawned local binaries, and Android cannot run them. The Android model picker lists API-backed providers only, so no broken entry is ever selectable. This matches the availability logic already in `src/server/claude-code-config.ts`, which reports unavailable cleanly when the binary is absent. Revisit only if the operator reopens the fully on-device decision in favour of a companion server.

## PR-10 - Packaging and release

- Depends on: PR-8, PR-9.
- Files it may touch: Android signing config, release build in CI, store or sideload distribution docs. The desktop pipeline in `docs/desktop-release.md` is the template. Android releases also build on the machine that owns the signing key, same constraint as desktop.
- The one change: a signed release build installs as an upgrade over the debug build without losing data.
- Result you see: install the release APK over the PR-5 build on a device with existing chats. Data survives.
- [ ] Unit: release build assembles in CI with no debug flags.
- [ ] Live: upgrade install on a device holding PR-5 data, then complete one chat turn.
- [ ] Perf: release APK size. Probe is the CI artifact size. Baseline is the PR-1 scaffold size plus recorded growth per PR. Fail if any single PR after PR-5 added more than 10 MB without a recorded reason.

## What stays unproven until execution

- The PR-0 runtime decision. Nothing in the repo proves either path works on a phone yet.
- Whether plugin backends have any on-device future. PR-9 owns that gate.
- Whether a single-column layout keeps the chat experience intact without the right panel, floating windows, and selection toolbar. PR-5 is where that gets proven or fails.
- True on-device performance numbers. Every perf box above measures its trunk baseline first, because no Android baseline exists today.
