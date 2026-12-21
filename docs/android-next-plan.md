# Android next plan

Written when the working tree held uncommitted round-eight work on top of
PR #14. This replaces ad-hoc slicing with an ordered queue. Each unit lands
as its own fork PR, stacked, and no unit starts until the previous unit's
gate passes.

## Where things stand (measured)

- Fork stack PRs #1 to #14 carry scaffold, contracts, persistence, session
  layer, picker, question and practice loops, folders, graph list and
  canvas, ToolLoop in the send path, folder creation, and graph settings.
- Full unit suite measured at 239 green before the dictation and
  attachments slices merged into the tree, 186 before them.
- On device (Pixel 10a): create session works after the chrome callback
  fix (PR #14 commit `44a6b075`). The composer send reaches the provider
  layer. With no key it settles as Not configured. With the user's
  OpenCode key saved, the OpenCode Go endpoint answered HTTP 400
  MissingSessionID, proving the key resolves and the route is correct.
  The missing `x-opencode-session` header is now sent.
- The manifest lacked INTERNET, which surfaced as a provider error. Both
  INTERNET and RECORD_AUDIO are now declared in the working tree.

## Gate order for every unit

1. Unit gate: full `testDebugUnitTest` green, count measured from reports.
2. Build gate: `assembleDebug lintDebug` clean.
3. Device gate: install on the Pixel, run the unit's scenario by measured
   bounds, screenshot, and keep the screenshot path in the PR body.
4. Sync gate: `node scripts/check-android-contracts.mjs` clean, so the
   unit did not drift the contracts.

A unit that fails its gate stops the queue. Fixes land in the same PR.

## Queue

### Unit 1 — Route and settings overhaul (PR #15)

Files: `AndroidManifest.xml`, `SessionController.kt`, `ToolLoop.kt`,
`ChatCompletionRequest.kt`, `OkHttpTransport.kt`,
`TransportSessionHeaderTest.kt`, `SettingsScreen.kt`, `Glyphs.kt`,
`MainActivity.kt` (route and settings wiring hunks).

- OpenCode Go routing by saved key, OpenAI as fallback.
- `x-opencode-session` header from the chat id, tested at transport level.
- Settings rebuilt as category submenus with spring transitions.
- Device gate: send one message with the saved key and capture the reply
  or the provider error verbatim. Then open the model picker and capture
  the catalog state for the routed provider.

### Unit 2 — Dictation (PR #16)

Files: `DictationState.kt`, `DictationBar.kt`, `Composer.kt`,
`ChatScreen.kt`, `MainActivity.kt` (permission and finals wiring).

- Platform recognizer behind a testable seam, permission flow on first
  mic tap, finals appended into the composer draft.
- Device gate: grant RECORD_AUDIO, dictate one short phrase, capture the
  draft text landing in the composer. Deny path captured too if cheap.

### Unit 3 — Attachments (PR #17)

Files: `Attachments.kt`, `SubmittedImages.kt`, transcript models and
mapping hunks, `TranscriptRows.kt`, `MainActivity.kt` (picker wiring).

- System picker, typed refusals, snapshots persisted through ChatStore,
  thumbnails in transcript and composer chips.
- Device gate: attach one photo from the device gallery, send it with a
  caption, capture the persisted user row with thumbnail after relaunch.

### Unit 4 — Extra settings wiring (PR #18)

Files: `ExtraSettingsState.kt`, `ExtraSettingsSections.kt`, tests.

- Keyboard toggles and plugin roster sections under the new submenus.
- Device gate: open both submenus, toggle one shortcut, relaunch, capture
  the persisted state.

## Known risks

- `stopMidStreamSettlesThePartialReplyAsAborted` flakes under load. It
  passes on rerun. If it flakes twice in a row, stop and fix the race in
  the test instead of rerunning blindly.
- The fork stack is deep. Merge order is landing order. Upstream sync
  follows `docs/android-sync.md` before any rebase.
- No Android CI job exists yet. Adding one to the fork workflow is part
  of Unit 1's follow-up, not a silent extra.
- Device verification needs the phone attached, unlocked, and the app in
  the foreground. If it is in personal use, device gates wait. They are
  never claimed without screenshots.

## Definition of parity for this plan

Parity means every audit row in `docs/android-parity-gaps.md` that the
plan marks in scope is either SHIPPED with a device screenshot or moved
to an explicit wontfix list with a reason. Plugins runtime was reopened by the operator
(Tue Dec 22). The QuickJS compile spike passes its gate: 1.16 MB stripped
arm64, 16 KB aligned, reproducible. Runtime proof on device remains.
Graph canvas now uses the desktop-parameter force layout. Sherpa-onnx
dictation stays wontfix (platform recognizer instead).
