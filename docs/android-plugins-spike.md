# Android plugins spike (PR-9)

Written on branch `android/tooloop-canvas-folders` against the working tree, which
also holds uncommitted round-eight Android changes. Nothing here was executed:
no Gradle task, no plugin build, no device run. This document only creates a plan;
it changes no code.

Question: can the desktop plugin system be hosted on Android, and if so, with
which shape?

## How to read this

- **[F]** measured fact. It names a file in this repository.
- **[G]** guess or estimate. It names what it is based on and what would settle it.
  A [G] item is not a repository measurement; when a file informs it, that file
  is cited, otherwise it says what would settle it.
- Effort scale [G]: **S** up to a week, **M** one to three weeks, **L** three to
  eight weeks, **XL** more than two months. These are planning guesses, not
  measurements.
- A brace path such as `plugins/{a,b}/manifest.json` is shorthand for each
  listed real file.
- "Parity" means the Android app can run the plugin packages this repository
  ships, not merely show a plugin list.

## What Android has today

- A Compose app with `minSdk 26`, `compileSdk 37` (minor 2), `targetSdk 36`
  [F: `android/README.md:10-13`, `android/app/build.gradle.kts:9-16`].
- Dependencies are Compose, Room, kotlinx serialization/coroutines and OkHttp
  [F: `android/app/build.gradle.kts:63-84`, `android/gradle/libs.versions.toml:1-42`].
  There is no JS engine, WebView wrapper or `androidx.webkit` artifact in that
  list [F: `android/app/build.gradle.kts:63-84`].
- The module is described as "the fully on-device Android app"
  [F: `android/README.md:3`]. There is no Node process inside it; its networking
  dependency is OkHttp [F: `android/app/build.gradle.kts:78`].
- WebView is the component the parity audit already assumes for PR-9
  [F: `docs/android-parity-gaps.md:48`]. This tree has no WebView code yet:
  grep for `WebView|AndroidView|android.webkit` across `android/app/src` returns
  nothing, and no webkit artifact is declared
  [F: `android/gradle/libs.versions.toml:1-42`,
  `android/app/src/main/java/com/learnharness/android/MainActivity.kt`].
- The plugin settings roster exists as a seam: `PluginRecordSource`,
  `PluginRecord`, and enable flags stored as `plugins.enabled.<id>`
  [F: `android/app/src/main/java/dev/learnharness/android/session/ExtraSettingsState.kt:149-163,258-266,313-331`].
  The roster is currently empty [F: `android/app/src/main/java/com/learnharness/android/MainActivity.kt:128-133`]
  and the settings section is a read-only list with toggles
  [F: `android/app/src/main/java/com/learnharness/android/ui/screens/ExtraSettingsSections.kt:78-112`].
- Room already has `PluginAgentDao` and `PluginTaskDao` matching the desktop
  plugin agent/task records [F: `android/app/src/main/java/dev/learnharness/android/persistence/Daos.kt:366-392`,
  `android/app/src/main/java/dev/learnharness/android/persistence/Entities.kt:369-400`].
- There is no plugin host, package install, asset route, JS runtime or backend
  service on Android [F: `docs/android-parity-gaps.md:74-75`,
  `android/app/build.gradle.kts:63-84`].
- The current Android plan treats the plugin runtime as wontfix unless the
  operator reopens it [F: `docs/android-next-plan.md:96-98`].
- The "PR-0 runtime decision" named in the kickoff is not in this tree: grep for
  `PR-0|QuickJS|javascriptengine` across tracked sources returns nothing, and
  `docs/android-port-plan.md`, which `android/README.md:3` references, is absent
  [F: `android/README.md:3`, `android/gradle/libs.versions.toml:1-42`]. That
  missing decision is the main gate for option B.

## The plugin contract this tree implements

### Package shape

- A plugin is a folder with `manifest.json`: `main` is a browser ES module,
  `backend` is a Node CommonJS module, `styles` is CSS
  [F: `src/core/plugins.ts:31-46`].
- Validation requires `.js`/`.cjs`/`.css` suffixes and at least one of `main` or
  `backend` [F: `src/core/plugins.ts:602-605`].
- Frontends are imported by the browser itself, not bundled by the host
  [F: `public/plugin-loader.js:1-3`, `components/plugins.tsx:63-82`].
- Backends are loaded with Node's `createRequire`
  [F: `scripts/plugin-loader.cjs:1-11`, `src/server/plugin-host.ts:459-468`].

### Frontend

- A frontend exports `activate(context)`; views are `mount(container: HTMLElement,
  signal)` [F: `src/core/plugins.ts:206-213,561-566`].
- `PluginUi` declares 35 methods (32 unique names; three overload pairs), all
  DOM-based [F: `src/core/plugin-ui.ts:328-440`]. Content is an `HTMLElement` or a
  signal-scoped mount callback [F: `src/core/plugin-ui.ts:223`].
- The frontend context also exposes registrations for views, side panels, page
  windows, actions, placements, top-bar items, selection actions, transcript
  entry actions, submission interceptors, settings, code blocks, tool renderers,
  question/problem renderers, `call`, documents, notifications, app events,
  resync and navigation [F: `src/core/plugins.ts:450-560`].
- The desktop host implementation is React rendering portals into the app tree
  [F: `components/plugin-ui-host.tsx:137-138,496-504`], and its widgets reuse
  application providers and components such as dictation, model picker,
  knowledge picker, interaction layers, right panel and host Markdown
  [F: `components/plugin-ui-host.tsx:5-36`].
- A frontend reaches its own backend with `POST /api/plugins/:id/call`
  [F: `components/plugin-manager.ts:727-735`,
  `app/api/plugins/[id]/call/route.ts:1-7`].

### Backend

- `PluginBackendContext` supplies `learning`, `inference`, `agents`, `workers`,
  `handle`, `events`, tool/question/problem registrations, and a data directory
  [F: `src/core/plugins.ts:142-205`].
- `learning` methods are synchronous and return values
  [F: `src/core/plugins.ts:83-92`]; `inference.stream` returns an
  `AsyncIterable` [F: `src/core/plugins.ts:110-123`]; workers are asynchronous
  and can incur model cost [F: `src/core/plugins.ts:161-163`].
- Android's `ChatStore.getChat` is `suspend` [F: `android/app/src/main/java/dev/learnharness/core/ports/Ports.kt:70-73`,
  `android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:83`],
  while the plugin contract's `getSession` is synchronous
  [F: `src/core/plugins.ts:86`]. That mismatch has to be resolved by any Android
  backend bridge.
- Backend files are deliberately never served as plugin assets
  [F: `src/server/plugin-host.ts:1425`].

### Trust model

- Plugins are trusted local code, not sandboxed. Backends run in the Node server
  with filesystem/network access; frontends run in the application page, not an
  untrusted iframe [F: `docs/plugin-architecture.md:9-12`,
  `docs/plugin-authoring.md:3-4`, `public/plugin-loader.js:1-2`].
- The API is explicitly not a filesystem/network sandbox or resource-isolation
  guarantee [F: `docs/plugin-architecture.md:9-12`].
- No sandbox or per-plugin process is a declared non-goal
  [F: `docs/plugin-architecture.md:469`].

### Core plugin inventory

All five core plugins are listed in `core-plugins.json`
[F: `core-plugins.json`] and every one ships both a frontend and a backend
[F: `plugins/flashcards/manifest.json`, `plugins/coding-questions/manifest.json`,
`plugins/drawing-pad/manifest.json`, `plugins/rich-code-blocks/manifest.json`,
`plugins/session-notes/manifest.json`].

| Plugin | Manifest entries | Backend needs measured in source | Notes |
| --- | --- | --- | --- |
| `flashcards` | `main`, `backend`, `styles` | `node:crypto`, `node:path`, `node:fs` via `store.cjs` [F: `plugins/flashcards/src/backend.cjs:2-9`, `plugins/flashcards/src/store.cjs:2-4`]; workers and inference [F: `plugins/flashcards/src/backend.cjs:223-239,460`] | Heaviest backend: 570 lines in `backend.cjs` plus an 87-line store [F: `plugins/flashcards/src/backend.cjs`, `plugins/flashcards/src/store.cjs`]. |
| `coding-questions` | `main`, `backend`, `styles` | `node:child_process`, `node:fs/promises`, `node:path` [F: `plugins/coding-questions/src/runner.ts:1-3`]; registers question and problem types [F: `plugins/coding-questions/src/backend.ts:6-33`] | Manifest says it runs local code with user permissions and is not sandboxed [F: `plugins/coding-questions/manifest.json`]. |
| `drawing-pad` | `main`, `backend`, `styles` | `node:fs`, `node:path`, `node:crypto` [F: `plugins/drawing-pad/src/backend.ts:1-3`] | Canvas frontend [F: `plugins/drawing-pad/src/sheet.ts`, `plugins/drawing-pad/src/capture.ts`]. |
| `rich-code-blocks` | `main`, `backend`, `styles` | `node:fs`, `node:path`, `node:crypto` [F: `plugins/rich-code-blocks/src/backend.ts:1-3`] | No `ctx.ui` call appears in the frontend [F: `plugins/rich-code-blocks/src/main.ts`]; the build emits split ESM chunks and a TeX worker [F: `plugins/rich-code-blocks/scripts/build.mjs:20,37`]. |
| `session-notes` | `main`, `backend`, `styles` [F: `plugins/session-notes/manifest.json:9-11`] | `node:crypto`, `node:fs`, `node:fs/promises`, `node:path`, `Buffer` [F: `plugins/session-notes/src/backend.ts:1-4,78`] | Single-file frontend and backend builds [F: `plugins/session-notes/scripts/build.mjs:16-17`]. |

## Option A: WebView-hosted frontend, backends dropped or stubbed

Shape: a WebView loads an unmodified `main.js`; the host page supplies a JS shim
for the frontend context; `ctx.call` is a stub and `backend.cjs` never runs.

### What breaks

- Every core plugin ships a backend [F: `core-plugins.json`,
  `plugins/{flashcards,coding-questions,drawing-pad,rich-code-blocks,session-notes}/manifest.json`],
  so the loss applies to all of them, not an edge case.
- `session-notes` reads and saves through `ctx.call`
  [F: `plugins/session-notes/src/main.ts:144-145`]. A stub that returns success
  lies about persistence; a stub that rejects leaves the editor without data.
  There is no honest stub that is also useful.
- Its editor embeds host-rendered Markdown widgets
  [F: `plugins/session-notes/src/editor.ts:33-37`], which the desktop host renders
  through `mountMarkdown` [F: `components/plugin-ui-host.tsx:385`]. A WebView shim
  needs its own Markdown renderer, with its own fidelity gap.
- The side panel, top-bar action and selection action registrations
  [F: `plugins/session-notes/src/main.ts:155-182`] have no native chrome to attach
  to. The prototype can only mount the panel directly, so it does not exercise
  the real entry path.
- The same applies to `rich-code-blocks` settings (`ctx.call` at
  `plugins/rich-code-blocks/src/main.ts:16,42`), `flashcards` state and
  generation [F: `plugins/flashcards/src/main.js:55,84,109`], coding question
  grading [F: `plugins/coding-questions/src/backend.ts:6-33`] and drawing-pad
  settings [F: `plugins/drawing-pad/src/backend.ts:36-41`].
- There is no plugin package source on Android: no install flow and no asset
  route [F: `docs/android-parity-gaps.md:74-75`]. Core plugins would have to be
  bundled into the APK, which is a packaging decision this tree does not make.
- The UI shim is a second implementation of `PluginUi`
  [F: `src/core/plugin-ui.ts:328-440`] against a React host that already exists
  [F: `components/plugin-ui-host.tsx:496-504`]. Divergence is permanent.
- Net: A is not a smaller plugin system, it is a different one. This is a
  conclusion from the citations above, not a measurement [G: settled by running
  the prototype and listing which plugin features survive].

### Security posture

- The trust model does not change: plugin code is still trusted and unsandboxed
  [F: `docs/plugin-architecture.md:9-12`].
- WebView adds a browser context. This tree has no WebView configuration to
  audit [F: `android/gradle/libs.versions.toml:1-42` declares no webkit artifact,
  and `android/app/src/main/java/com/learnharness/android/MainActivity.kt` has no
  WebView]. If the shim exposes a native JavaScript bridge, every plugin loaded in
  that WebView can call all of it; per-plugin scoping is a bridge design problem
  [G: settled by the slice's bridge review]. The first slice avoids that by
  exposing no bridge at all.
- A stub must not silently write to WebView storage and call it persistence; that
  would hide data loss from the learner [G: design rule].

### Effort

- Prototype for one plugin: **M** [G: WebView shell, asset loading, shim for the
  handful of methods `session-notes` calls (`plugins/session-notes/src/main.ts:12,22,74`,
  `plugins/session-notes/src/editor.ts:33`), roster row, tests].
- All five frontends: **L** [G: each adds its own UI subset and asset shape,
  `plugins/{flashcards,coding-questions,drawing-pad,rich-code-blocks,session-notes}/manifest.json`].
- Parity: **not reachable** under A's definition, because the backends are gone
  [F: `plugins/{flashcards,coding-questions,drawing-pad,rich-code-blocks,session-notes}/manifest.json`].

### Smallest prototype that proves it

`session-notes` [G: chosen by comparing the five core plugins' builds and source
sizes]. It is the smallest core plugin that exercises both the frontend context
and the `ctx.call` path without a worker, child process or split bundle:
single `main.js`/`backend.cjs` [F: `plugins/session-notes/scripts/build.mjs:16-17`],
a 103-line backend [F: `plugins/session-notes/src/backend.ts`], and ordinary DOM
widgets [F: `plugins/session-notes/src/main.ts:12,22,74`].

Acceptance: WebView loads the built `main.js`; the notes panel mounts; the editor
renders; `read-note` returns an empty snapshot and `save-note` rejects with a
visible "backend unavailable" message; no `backend.cjs` is packaged or loaded;
no Node globals are requested.

## Option B: WebView frontend plus QuickJS backend sandbox

Shape: A's WebView frontend, plus an embedded JS engine running `backend.cjs` and
bridging `ctx.call` to it. This is the only option that can preserve the plugin
contract.

### What breaks or must be built

- The frontend half of B is exactly A (see above); no new frontend evidence is
  needed here.
- QuickJS is not in this tree; there is no JS engine dependency at all
  [F: `android/gradle/libs.versions.toml:1-42`, `android/app/build.gradle.kts:63-84`].
- Backends are CommonJS loaded through `createRequire`
  [F: `src/core/plugins.ts:43-44`, `scripts/plugin-loader.cjs:1-11`]. A QuickJS
  host needs a CommonJS loader, module cache and resolution shim [G: settled by
  loading one real backend].
- Node builtins must be shimmed. Measured imports: `node:fs`, `node:fs/promises`,
  `node:path`, `node:crypto` in four core backends, `Buffer` in two, and
  `node:child_process` in coding questions
  [F: `plugins/session-notes/src/backend.ts:1-4,78`,
  `plugins/drawing-pad/src/backend.ts:1-3`,
  `plugins/rich-code-blocks/src/backend.ts:1-3`,
  `plugins/flashcards/src/backend.cjs:2-9`,
  `plugins/flashcards/src/store.cjs:2-4`,
  `plugins/coding-questions/src/runner.ts:1-3`].
- Host services in `PluginBackendContext` must each be bridged
  [F: `src/core/plugins.ts:142-205`]. On Android, `learning` can start from
  `RoomChatStore.getChat` [F: `android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:83`],
  but it is `suspend` [F: `android/app/src/main/java/dev/learnharness/core/ports/Ports.kt:70-73`]
  while the plugin API is synchronous [F: `src/core/plugins.ts:86`].
- `agents`, `workers` and the job runner that backends use do not exist on
  Android: only the Room tables exist [F: `docs/android-parity-gaps.md:74`,
  `android/app/src/main/java/dev/learnharness/android/persistence/Daos.kt:366-392`],
  and there is no job runner [F: `docs/android-parity-gaps.md:52`].
  Inference exists only as a single OpenAI-compatible client
  [F: `android/app/src/main/java/learnharness/providers/openai/OpenAiChatClient.kt:22`].
- Two JS contexts (WebView and QuickJS) need a serialized message channel for
  `call`, notifications, settings updates and mount invocations
  [G: settled by the prototype].
- Activation lifecycle, abort and module cache must be reproduced
  [F: `scripts/plugin-loader.cjs:9`, `src/server/plugin-host.ts:459-490`].
- The PR-0 runtime decision is absent from this tree: no document mentions it,
  and `docs/android-port-plan.md`, referenced by `android/README.md:3`, is not
  present [F: `android/README.md:3`, `android/gradle/libs.versions.toml:1-42`].
  Until it exists, engine choice, memory limits and packaging are open.

### Security posture

- QuickJS can contain crashes and memory errors if the only interface is host
  functions [G: engine property, not measured here]. It does not make plugins
  safe by itself: the bridged capability set is the real permission set.
- The backend API already includes read access to every saved session
  [F: `src/core/plugins.ts:79-93`], model inference that can incur cost
  [F: `src/core/plugins.ts:107-123`] and workers that can incur model cost
  [F: `src/core/plugins.ts:162-163`]. A sandbox that exposes those is a sandbox
  around code, not around data or cost.
- Coding questions need process spawning [F: `plugins/coding-questions/src/runner.ts:1-3`]
  and its manifest says it runs local code unsandboxed
  [F: `plugins/coding-questions/manifest.json`]. Bridging `child_process` gives
  that capability back to every plugin that can reach it; not bridging it breaks
  the plugin.
- Two bridges (WebView-to-native and QuickJS-to-native) are more attack surface
  than one [G: settled by bridge design review].
- QuickJS has no JIT [G: engine property], so backend-heavy plugins such as
  flashcards [F: `plugins/flashcards/src/backend.cjs`] may be slower.
  Performance is unmeasured here.

### Effort

- Engine proof with one trivial backend: **L** [G: embed, CJS loader, basic
  globals, one host function].
- One real plugin end to end: **XL** [G: plus fs/crypto/Buffer shims, `handle`
  bridge, `learning.getSession` over suspend Room, WebView channel].
- Parity for all core plugins: **XL+** [G: plus workers, agents, inference and
  the question/problem lifecycle, none of which exist on Android
  (`docs/android-parity-gaps.md:74`)].

### Smallest prototype that proves it

`session-notes` [G: same selection as A], plus one more reason: its 103-line
backend touches the hard bridges at once - async file I/O, SHA-256, `Buffer`,
`handle`, and a synchronous learning-data read
[F: `plugins/session-notes/src/backend.ts:1-4,42-98`].
A smaller backend such as `rich-code-blocks` (54 lines,
`plugins/rich-code-blocks/src/backend.ts`) would prove the engine but not those
bridges.

Acceptance: the WebView notes panel calls `read-note` and `save-note`; the
QuickJS context executes the real `backend.cjs`; a note saves to an app-private
file and survives WebView reload; the Room session read returns data through
`RoomChatStore.getChat`; aborting activation tears down the QuickJS context and
the file handles.

## Option C: native Compose reimplementation with a second plugin API

Shape: the host implements the `PluginUi` kit in Compose and defines a new plugin
API; plugins are ported to it.

### What breaks

- Every existing plugin package. The manifest requires JS entries
  [F: `src/core/plugins.ts:602-605`], and plugin content is `HTMLElement`-based
  throughout [F: `src/core/plugin-ui.ts:223,252-284`].
- Plugin code uses browser globals directly: `document`, `window`,
  `navigator.clipboard` [F: `plugins/session-notes/src/main.ts:99-101,147-153`].
  A Compose API cannot host that without a compatibility layer.
- Plugin `styles.css` has no meaning in Compose
  [F: `plugins/session-notes/manifest.json:11`].
- The community catalog would be a second ecosystem; the desktop routes exist
  [F: `app/api/plugin-catalog/route.ts`] and Android has none
  [F: `docs/android-parity-gaps.md:75`].
- The second API must re-express the whole frontend context
  [F: `src/core/plugins.ts:450-560`], 35 UI methods
  [F: `src/core/plugin-ui.ts:328-440`], and the backend services
  [F: `src/core/plugins.ts:142-205`].
- Two APIs mean two contracts to maintain forever [G: product estimate].

### Security posture

- If the second API is declarative and host-rendered (plugin supplies data, host
  draws widgets), it can be strictly safer than A or B: no plugin JS, no WebView
  and no bridge [G: design choice].
- If it loads native plugin code (DEX/Kotlin), it is worse: arbitrary code in the
  app process with no sandbox [G: design choice].
- The current trust model does not transfer automatically
  [F: `docs/plugin-architecture.md:9-12`]. The API shape has to decide this, and
  no such API exists in this tree: the only plugin contract is
  `src/core/plugins.ts` [F: `src/core/plugins.ts:450-560`].

### Effort

- Prototype for one plugin: **L** [G: Compose UI subset plus a Kotlin backend
  port plus the second API skeleton].
- Parity: **XL+** and a permanent second ecosystem [G].

### Smallest prototype that proves it

`session-notes`: a Compose side panel with a text editor, a Markdown preview, a
save button, and a Kotlin port of the 103-line backend
[F: `plugins/session-notes/src/backend.ts`] over `RoomChatStore`
[F: `android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:83`].
Judgment [G]: it exercises the most Compose-shaped surface of any core plugin -
a panel, a text editor, buttons, a dialog and Markdown
[F: `plugins/session-notes/src/main.ts:10-135`, `plugins/session-notes/src/editor.ts:1-7`].

Acceptance: open the native notes panel for a saved session, edit and save, and
reopen it with the text restored. No JS engine and no WebView in the process.

## Comparison

| | A: WebView frontend only | B: WebView + QuickJS | C: native Compose |
| --- | --- | --- | --- |
| Runs existing frontends | Yes, with a shim [F: `public/plugin-loader.js:1-3`] | Yes, same shim | No, rewrite [F: `src/core/plugin-ui.ts:223`] |
| Runs existing backends | No [F: `plugins/{flashcards,coding-questions,drawing-pad,rich-code-blocks,session-notes}/manifest.json`] | Yes, if Node shims exist [F: `plugins/session-notes/src/backend.ts:1-4`, `plugins/coding-questions/src/runner.ts:1-3`] | No, rewrite [F: `src/core/plugins.ts:142-205`] |
| New runtime dependency | WebView only; the slice adds `androidx.webkit` for asset loading [F: no webkit or JS engine in `android/gradle/libs.versions.toml:1-42`] | WebView plus a JS engine [F: no JS engine in `android/gradle/libs.versions.toml:1-42`] | None |
| Security | Same trust model plus browser surface [F: `docs/plugin-architecture.md:9-12`] | Engine containment, capability still wide [F: `src/core/plugins.ts:79-163`] | Best if declarative, worst if native code [G] |
| Prototype effort | M [G] | XL [G] | L [G] |
| Parity effort | Not reachable [F: `plugins/{flashcards,coding-questions,drawing-pad,rich-code-blocks,session-notes}/manifest.json`] | XL+ [G] | XL+ and a second ecosystem [G] |
| Blocked by | Nothing technical, but no install source [F: `docs/android-parity-gaps.md:74-75`] | PR-0 and Android backend services [F: `docs/android-next-plan.md:96-98`, `docs/android-parity-gaps.md:74`] | A second API design [F: `src/core/plugins.ts:450-560` is the only plugin context in the tree] |

## Unknowns that would change the answer

- The PR-0 runtime decision, absent from this tree
  [F: `android/README.md:3` references `docs/android-port-plan.md`, which is not
  present]. It decides whether B is even allowed.
- Whether the operator wants to reopen plugins at all; the current plan says
  wontfix [F: `docs/android-next-plan.md:96-98`].
- The real size of the `PluginUi` WebView shim [G: measured only by the first
  slice].
- Whether a QuickJS-hosted backend can run without changing the synchronous
  `learning` contract [F: `src/core/plugins.ts:83-92` versus
  `android/app/src/main/java/dev/learnharness/core/ports/Ports.kt:70-73`].
- Whether community plugins matter on Android; the catalog is desktop-only
  [F: `docs/android-parity-gaps.md:75`].

## Recommendation

**Recommend B, gated on PR-0.** It is the only option that runs the plugin
packages this repository already ships: A loses every core plugin's backend
[F: `plugins/{flashcards,coding-questions,drawing-pad,rich-code-blocks,session-notes}/manifest.json`],
and C replaces the API instead of hosting it
[F: `src/core/plugin-ui.ts:223`, `src/core/plugins.ts:602-605`].
Do not start B's engine work until the PR-0 runtime decision exists
[F: `android/README.md:3` references a plan file that is not in this tree]. If
PR-0 rejects a JS runtime, keep plugins wontfix as the current plan says
[F: `docs/android-next-plan.md:96-98`]; do not fall back to C, which is a second
ecosystem, not parity.

The first slice is shared by A and B and contains no JS engine, so it can start
before PR-0 and measures the real risk: the WebView frontend shim.

## First PR slice (exact)

Title: `feat(android): load one core plugin frontend in a WebView`

Scope: `session-notes` only, stub backend only, no QuickJS.

Files:

1. `android/app/src/main/java/com/learnharness/android/plugins/PluginWebView.kt` (new):
   a Compose `AndroidView` wrapper around `WebView` with JavaScript enabled,
   file and content access disabled, no mixed content, no `addJavascriptInterface`
   call, and no WebView storage beyond what the shim needs.
2. `android/app/src/main/java/com/learnharness/android/plugins/PluginAssets.kt`
   (new): serve the staged plugin files through `WebViewAssetLoader`. This adds
   `androidx.webkit:webkit` to `android/gradle/libs.versions.toml` and
   `android/app/build.gradle.kts`; the tree has neither today
   [F: `android/gradle/libs.versions.toml:1-42`].
3. `android/app/src/main/assets/plugins/host.html` and `host.js` (new): the shim.
   It imports `session-notes/main.js` as a module, provides `signal`, `cleanup`,
   `registerSidePanel`, no-op `registerAction`/`placeAction`/`registerSelectionAction`,
   `onNotification`/`onResync`, and `ui.mountButton`/`mountMarkdown`/`openDialog`.
   `ctx.call` answers `read-note` with `{ text: "", revision: null }` and rejects
   `save-note` with `Backend execution is not available on Android yet.`
4. `android/app/src/main/java/com/learnharness/android/session/PluginRoster.kt`
   (new) implementing `PluginRecordSource` with one row, `session-notes`
   [F: `android/app/src/main/java/dev/learnharness/android/session/ExtraSettingsState.kt:161`],
   and `android/app/src/main/java/com/learnharness/android/MainActivity.kt:128-133`
   changed to use it instead of `emptyList()`.
5. `android/app/src/main/java/com/learnharness/android/ui/screens/ExtraSettingsSections.kt`:
   make the plugin row open the WebView when tapped, in addition to its enable
   toggle [F: `android/app/src/main/java/com/learnharness/android/ui/screens/ExtraSettingsSections.kt:78-112`].
6. `android/app/build.gradle.kts`: a `Copy` task that stages
   `plugins/session-notes/dist/{main.js,styles.css,manifest.json}` into the
   assets directory before assets are merged, and fails with a clear message
   when `dist` is absent. Developers run the plugin's existing
   `npm run build` first [F: `plugins/session-notes/scripts/build.mjs:16-17`].
   No `backend.cjs` is ever staged [F: `src/server/plugin-host.ts:1425` for the
   desktop equivalent of that rule].

Acceptance:

- The unmodified `session-notes` frontend built from this branch runs in the
  WebView, mounts its side panel, renders the editor, and renders Markdown
  widgets through the shim.
- Editing works in memory; Save shows the explicit backend-unavailable error.
  No silent persistence.
- No `backend.cjs` file in the APK; no Node globals requested; no JavaScript
  bridge in this slice.
- `./gradlew testDebugUnitTest assembleDebug lintDebug` green, `node
  scripts/check-android-contracts.mjs` clean, and a device screenshot of the
  panel in the PR body, per the existing gates
  [F: `docs/android-next-plan.md:24-33`].
- Unit coverage in this slice is limited to the Kotlin roster and settings flag;
  JS shim behavior is verified on the device because the Android test stack has
  no JS test harness [F: `android/app/build.gradle.kts:80-82`].

Non-goals: QuickJS, backend execution, note persistence, plugin install/uninstall,
community catalog, other core plugins, the full `PluginUi` kit, native top-bar
or selection chrome.

Decisions the slice records rather than assumes: how plugin dist files are
staged (copy task above), that there is no JS bridge in slice 1, and that a
plugin with a rejected backend call must surface the failure instead of faking
success.
