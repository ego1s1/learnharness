# Android dictation and attachment audit (parity round 9)

- Branch: `android/tooloop-canvas-folders`
- Date: 2026-12-22
- Scope: dictation and attachment wiring under `android/`, plus the device test script.
- Method: static trace of the working tree. No Gradle run (another build owns the tree), no device attached.
- Doc path: `docs/android-dictation-attachments-audit.md`

The working tree carries the round-9 dictation and attachment slices as uncommitted changes, so this audit reads the files as they are on disk, not as they are at `HEAD`.

## Verdict

**ISSUES.**

| Flow | Verdict | One line |
|---|---|---|
| Dictation | **ISSUES** | The happy path is wired, but a denied microphone is a silent dead end and the Dictation settings do nothing on Android. |
| Attachments | **ISSUES** | Picking and refusals work; sending an image cannot complete, the image never reaches the model, and the relaunch thumbnail path is not wired. |
| Device script | **BLOCKED** | Written below, but unexecuted: it needs a device at the device gate. No screenshots are claimed. |

### Top three risks

1. **Sending with a photo fails whenever the send reaches the provider step, and the pending photo is already discarded.** `MainActivity` clears the chip list before the turn is accepted (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:314-321`), then `SessionController.runTurn` calls `chatStore.saveImageSnapshot(chatId, "img_" + newMessageId(), snapshot)` (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:296-298`). The store requires the snapshot id to be the 64-hex SHA-256 of the decoded bytes and throws otherwise (`android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:156-162`). The generated id can never match, so with a key configured every image send throws before the user message is appended; without a key the turn returns earlier and the chip is still gone (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:279-288`).
2. **Even if persistence were fixed, the image never reaches the model.** Request history flattens a learner message to its text blocks (`android/app/src/main/java/dev/learnharness/android/session/SessionMessageCodec.kt:108-111` via `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:62-69`), and the request message type has only string content (`android/app/src/main/java/learnharness/providers/openai/ChatCompletionRequest.kt:20-27`). The desktop sends native image content (`src/core/native-messages.ts:227-228`).
3. **A denied microphone is a silent dead end.** The permission launcher starts dictation only when granted and does nothing on denial (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:161-163`); the dictation strip is hidden while the status stays idle (`android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163`), and the Retry affordance calls `dictation.retry()`, which cannot re-launch the permission request (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:346`, `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:222-227`, `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:268-271`).

Next in line: the relaunch thumbnail projection (A12), the missing recognition-service `<queries>` (D5), and the lack of image normalization (A6).

### Severity scale

- **Critical** - the flow cannot complete for any user.
- **High** - silent data loss, or a failure a user will hit in normal use.
- **Medium** - wrong behaviour or a parity gap under common conditions.
- **Low** - polish, dead code, or an edge case.
- **PASS** - traced end to end and correct.

---

## 1. Dictation

### 1.1 Trace: what the code does today

1. The manifest declares the microphone permission: `<uses-permission android:name="android.permission.RECORD_AUDIO" />` (`android/app/src/main/AndroidManifest.xml:4`).
2. `MainActivity` builds one `DictationState` per activity composition, wrapping `AndroidSpeechRecognizer` with its default language (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:156`).
3. The composer mic calls `onDictateStart`: if `RECORD_AUDIO` is already granted it calls `dictation.start()`, otherwise it launches the permission request (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:334-344`).
4. The launcher's result callback starts dictation only on a grant; a denial is a no-op (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:161-163`).
5. `DictationState.start` moves the status to `Listening`, clears the live transcript, and calls the engine (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:200-212`).
6. `AndroidSpeechRecognizer.start` checks `SpeechRecognizer.isRecognitionAvailable`, re-checks the permission, lazily creates one `SpeechRecognizer` on first use, and calls `startListening` (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:262-277`).
7. The intent sets free-form language model, `EXTRA_LANGUAGE`, partial results, and one max result (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:289-295`).
8. The listener maps partials to interim text, results to a final (or `NO_MATCH`), and platform error codes to the seam's failures (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:297-318`, `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:334-343`).
9. Finals travel through an unlimited channel to the one collector in `MainActivity`, which appends the text to the active chat's composer (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:160-167`, `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:177-186`, `android/app/src/main/java/com/learnharness/android/MainActivity.kt:221-226`).
10. The strip renders only when the status is not idle; the composer mic renders only when the status is idle (`android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163-177`, `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:209-217`).
11. Stop moves to `Processing` and calls `stopListening` (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:215-219`, `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:279-281`).
12. `DictationState.destroy` is terminal (sets `destroyed`, destroys the engine, resets the status, closes the finals channel), and `MainActivity` calls it from a `DisposableEffect` (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:230-237`, `android/app/src/main/java/com/learnharness/android/MainActivity.kt:157`, `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:283-287`).

### 1.2 Findings

| ID | Verdict | Finding | Evidence | Confidence |
|---|---|---|---|---|
| D1 | **PASS** | `RECORD_AUDIO` is declared. | `android/app/src/main/AndroidManifest.xml:4` | Certain |
| D2 | **PASS** | A runtime request exists on the first mic tap, gated by `checkSelfPermission`. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:161-163`, `android/app/src/main/java/com/learnharness/android/MainActivity.kt:334-344` | Certain |
| D3 | **High** | Denial is silent: no error, no rationale, no settings route, and the strip never appears because the status stays `Idle`. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:161-163`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163`; `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:97-103` | Certain |
| D4 | **High** | Retry after a permission error cannot re-request the permission: Retry calls `dictation.retry()`, the adapter only re-checks and reports the error, and the launcher is not on that path. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:345-346`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:222-227`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:268-271`; `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:237-263` | Certain |
| D5 | **High risk** | No `<queries>` entry for `android.speech.RecognitionService`. With `targetSdk = 36`, the platform's package-visibility rules can make `isRecognitionAvailable` return false, which turns every attempt into `Unavailable`. | `android/app/src/main/AndroidManifest.xml:1-23`; `android/app/build.gradle.kts:16`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:264-267` | Medium (platform-documented requirement; needs device confirmation) |
| D6 | **Medium** | The Dictation language setting is persisted and shown but never used: the adapter is constructed with the default `"en"`, and the intent always carries that field. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:156`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:254-257`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:289-295`; `android/app/src/main/java/dev/learnharness/android/session/SettingsState.kt:340-345`; `android/app/src/main/java/com/learnharness/android/ui/screens/SettingsSections.kt:381-393` | Certain |
| D7 | **Medium** | The Dictation engine setting is ignored and the UI is misleading: it offers Deepgram, Parakeet, Custom, OpenAI and Groq, while Android always runs the platform recognizer. | `android/app/src/main/java/com/learnharness/android/ui/screens/SettingsSections.kt:372-380`; `android/app/src/main/java/com/learnharness/android/ui/screens/SettingsSections.kt:647-654`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:156` | Certain |
| D8 | **Medium** | The recognizer is created lazily and reused for every attempt; it is destroyed only when the activity composition is disposed. There is no per-attempt teardown, so a recognizer left in an error or busy state is reused. | `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:272-276`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:283-287`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:157` | Risk (device-dependent) |
| D9 | **High** | Dictation is not tied to the Chat screen or to app foreground. Navigating back to the list only changes the screen; the recognizer keeps running, the strip is no longer visible, and the next final is appended to whatever chat is active at delivery. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:156-157`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:228`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:350-366`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163-177`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:221-226` | High (code-certain that no stop is wired; platform continuation is expected) |
| D10 | **Medium** | Back-to-back finals can lose text. The collector reads `currentChat` through `rememberUpdatedState`, which only refreshes at recomposition; two finals before a frame can both append to the same stale draft, and `updateComposer` replaces rather than merges. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:220-226`; `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:241-244` | Low-Medium (timing-dependent) |
| D11 | **Medium** | There is no timeout or cancel from `Processing`. If the recognizer never delivers a final or an error after `stopListening`, the strip is stuck on "Finishing..." with no way out except recreating the activity. | `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:215-219`; `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:215-233` | Certain code fact; platform outcome varies |
| D12 | **PASS** | The recognizer intent carries language, partial results and max results, and the listener reads the best transcript. | `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:289-295`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:297-306`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:321-326` | Certain |
| D13 | **PASS** | The state machine emits one final per utterance, drops duplicates, ignores callbacks after destroy, and destroy is terminal. These are unit-tested against a fake engine. | `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:160-197`; `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:230-237`; `android/app/src/test/java/dev/learnharness/android/session/DictationStateTest.kt:135-149`; `android/app/src/test/java/dev/learnharness/android/session/DictationStateTest.kt:295-323` | Certain |
| D14 | **Low** | `DictationBar`'s idle row is unreachable in production because the strip only renders when the status is not idle. | `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163`; `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:97-103` | Certain |
| D15 | **Low** | `Unavailable` is a dead end: the strip offers no retry and the composer mic is hidden, so an installed recognizer needs an app restart to be picked up. | `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:102`; `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:292-308`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:216` | Certain |
| D16 | **Low** | Language-specific platform errors (`ERROR_LANGUAGE_NOT_SUPPORTED`, `ERROR_LANGUAGE_UNAVAILABLE`, newer codes) collapse to the generic `CLIENT` failure. | `android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:334-343` | Certain |

### 1.3 Breakpoints in detail

**Permission denial (D3, D4).** The first mic tap is the only place that can launch the permission dialog (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:334-344`). Once the user denies, the status is still `Idle`, so `ChatScreen` hides the dictation strip (`android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163`) and shows no explanation. Tapping the mic again re-launches the request, but after the OS records a second denial the launcher returns false immediately with no dialog. If an error state is ever reached (for example the permission was revoked while the error strip was up), Retry runs the adapter's permission check and fails again without a dialog (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:268-271`). There is no `shouldShowRequestPermissionRationale` call and no app-settings intent anywhere in `android/app/src/main` (grep found none), so the only recovery is the user finding the OS settings themselves.

**Settings that do nothing (D6, D7).** The Dictation settings page is real and persists values (`android/app/src/main/java/dev/learnharness/android/session/SettingsState.kt:340-345`), but `MainActivity` constructs the recognizer with no language argument and no engine argument (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:156`). On Android the engine list cannot be honored as written: the app has no Deepgram/OpenAI/Groq client and no sherpa-onnx port; it only has the platform `SpeechRecognizer` (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:254-257`).

**Lifecycle (D8, D9, D11).** The `DisposableEffect` is keyed to the activity composition, not to the Chat screen (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:157`). Back navigation only flips a screen enum (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:228`). There is no lifecycle observer, no `ON_STOP` cancel, and no timeout in the state machine (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:215-219`). Teardown itself is correct and terminal (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:230-237`, covered by `android/app/src/test/java/dev/learnharness/android/session/DictationStateTest.kt:295-323`); it just happens much later than the microphone UI suggests.

**What works.** The permission is declared, the runtime request exists, the intent extras are complete, the error mapping is pinned by tests, and the finals channel is exactly-once with a single collector. The state machine is the strongest part of this slice (`android/app/src/test/java/dev/learnharness/android/session/DictationStateTest.kt:51-343`).

---

## 2. Attachments

### 2.1 Trace: what the code does today

1. The paperclip launches `ActivityResultContracts.GetContent()` with `image/*` (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:328`, launcher at `android/app/src/main/java/com/learnharness/android/MainActivity.kt:164-166`).
2. The URI result is read on `Dispatchers.IO` with `contentResolver.openInputStream(uri)?.readBytes()`. A read failure is swallowed into `ByteArray(0)`, then `prepareAttachment` runs (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:167-174`).
3. `prepareAttachment` applies the size guard, magic-byte sniff, contract support, header geometry, and pixel guard, then returns a base64 `ImageSnapshot` (`android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:127-153`).
4. An accepted result adds a `ComposerAttachment(label = "Image")` plus the snapshot to a remembered list; a refusal sets `attachmentError` (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:175-183`).
5. `ChatScreen` receives the chips and the error through a copy of the chat state, renders the chips in the composer strip, and renders the error line above it (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:306-310`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:195-201`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:209-217`; `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:75-77`; `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:162-205`).
6. Send: with chips present it calls `controller.sendWithImages(text, snapshots)`, then clears the chips and the error immediately (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:314-321`).
7. `sendWithImages` clears the draft and launches the turn; it returns early if a job is already active for the chat (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:203-213`).
8. `runTurn` first resolves the API key. Without a key it returns before appending anything (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:275-288`). With a key it saves each snapshot via `chatStore.saveImageSnapshot(chatId, "img_" + newMessageId(), snapshot)` and then appends a new `LhUserMessage` whose content is text plus inline image blocks, saving the message list (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:292-308`).
9. `RoomChatStore.saveImageSnapshot` requires a 64-hex snapshot id equal to the SHA-256 of the decoded image bytes, and throws `IllegalArgumentException("Invalid image snapshot identity")` otherwise (`android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:156-162`).
10. Request history is built by `requestMessages`, which maps a learner message to its text only (`android/app/src/main/java/dev/learnharness/android/session/SessionMessageCodec.kt:105-125`, especially `android/app/src/main/java/dev/learnharness/android/session/SessionMessageCodec.kt:108-111`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:62-69`). The request message type holds a single string content (`android/app/src/main/java/learnharness/providers/openai/ChatCompletionRequest.kt:20-27`, serialized at `android/app/src/main/java/learnharness/providers/openai/ChatCompletionRequest.kt:59-86`).
11. The saved transcript is projected by `SessionTranscript.rows`, whose learner row carries text only (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:414-421`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:39-51`, especially `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:42`).
12. The image-aware projection exists in `TranscriptMappings` (`android/app/src/main/java/com/learnharness/android/ui/mapping/TranscriptMappings.kt:41-66`) and is consumed by tests (`android/app/src/test/java/dev/learnharness/android/mapping/TranscriptMappingTest.kt:185`; `android/app/src/test/java/dev/learnharness/android/session/AttachmentsTest.kt:238`). Its output is drawn by `SubmittedImages` (`android/app/src/main/java/com/learnharness/android/ui/components/TranscriptRows.kt:108-111`; `android/app/src/main/java/com/learnharness/android/ui/components/SubmittedImages.kt:39-72`).

### 2.2 Breakpoint chain

```
pick (works)
  -> read (stream never closed; size checked after a full read)
  -> prepare (works; webp/gif refused instead of normalized)
  -> chip (works; lost on rotation)
  -> send (chip cleared before the turn is accepted)
  -> snapshot save (always throws: invalid snapshot identity)
  -> message append (never reached)
  -> model request (drops image blocks even if reached)
  -> relaunch render (drops image blocks)
```

`pick`, `prepare` and `chip` work (with the caveats above); `read` is lossy, and everything from `send` onward is broken or lossy.

### 2.3 Findings

| ID | Verdict | Finding | Evidence | Confidence |
|---|---|---|---|---|
| A1 | **Medium** | The content stream is never closed (`openInputStream` without `use`), leaking a file descriptor per pick. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:170-172` | Certain |
| A2 | **Medium** | The whole file is read into memory before the 25 MiB guard, unlike the desktop's bounded read. A very large pick can OOM before the refusal. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:171`; `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:128-134`; `src/agent/tools/learner-image.ts:74` | Certain code fact; OOM depends on heap |
| A3 | **PASS** | `prepareAttachment` refusals are surfaced to the user as a red line above the composer. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:182`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:195-201`; `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:75-107` | Certain |
| A4 | **PASS (copy) / parity gap** | The WebP/GIF copy is honest: it names the format and asks for png/jpeg. But the desktop accepts WebP/GIF/BMP by normalizing them, so Android refuses what desktop handles. | `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:43-48`; `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:87-93`; `android/app/src/test/java/dev/learnharness/android/session/AttachmentsTest.kt:99-107`; `src/agent/image-processing/types.ts:35`; `src/agent/tools/learner-image.ts:80-88` | Certain |
| A5 | **Medium** | HEIC/AVIF and other gallery formats are not sniffed at all (only PNG, JPEG, GIF, WebP are), so a modern camera photo can be refused as "Not a supported image". The generic message also lists webp and gif as if they were supported. | `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:198-205`; `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:90` | Certain for sniffing; gallery format depends on device |
| A6 | **High** | No normalization or resize: the original bytes (up to 25 MiB) are base64-stored in the message and, if the snapshot save worked, in the image table too. The desktop normalizes to a bounded PNG/JPEG (1600x1600, 1 MiB in the worker). | `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:145-152`; `src/agent/image-processing/learner-image-worker.mjs:11`; `src/agent/tools/learner-image.ts:84` | Certain |
| A7 | **Medium** | The pending chip and the attachment error live in `remember`, not `rememberSaveable`, so a rotation or process recreation loses the picked image and its error. The activity declares no `configChanges`, so rotation recreates it. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:158-159`; `android/app/src/main/AndroidManifest.xml:12-20` | Certain |
| A8 | **High** | Chips are cleared optimistically on Send. If `sendWithImages` returns early (job already active) or `runTurn` returns early (no API key), the image is gone with no message. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:314-321`; `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:209`; `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:279-288` | Certain |
| A9 | **Critical** | Every send with an image that reaches the provider step throws before the message is appended: the snapshot id is `"img_" + newMessageId()` but the store requires the SHA-256 hex digest. The error row shows "Invalid image snapshot identity", and Retry re-sends only the caption text. | `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:296-298`; `android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:160-162`; `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:260-266`; `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:227-233`; `android/app/src/test/java/dev/learnharness/android/persistence/RoomPersistenceTest.kt:106-113` | Certain |
| A10 | **Critical** | Image blocks are dropped from the model request. Even a successfully stored image is sent as text only, and an image-only message becomes an empty user message. | `android/app/src/main/java/dev/learnharness/android/session/SessionMessageCodec.kt:108-111`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:62-69`; `android/app/src/main/java/learnharness/providers/openai/ChatCompletionRequest.kt:20-27`; `src/core/native-messages.ts:227-228` | Certain |
| A11 | **Medium** | The composer allows attachment-only sends, but the text-only request projection turns that into an empty user message with no image. | `android/app/src/main/java/com/learnharness/android/ui/model/ComposerUiModels.kt:42-51`; `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:165-171`; `android/app/src/main/java/dev/learnharness/android/session/SessionMessageCodec.kt:108-111` | Certain |
| A12 | **High** | After relaunch, stored images are not rendered. The production projection is `SessionTranscript`, which drops image blocks; the image-aware `TranscriptMappings` is only used by tests, so `SubmittedImages` never receives images for a real session. | `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:414-421`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:42`; `android/app/src/main/java/com/learnharness/android/ui/mapping/TranscriptMappings.kt:41-66`; `android/app/src/main/java/com/learnharness/android/ui/components/TranscriptRows.kt:108-111`; `android/app/src/main/java/com/learnharness/android/ui/components/SubmittedImages.kt:39-72` | Certain |
| A13 | **Medium** | Thumbnail decode runs during composition on the main thread, and it ignores EXIF orientation; a camera JPEG can render sideways. The stored snapshot is raw bytes, despite the contract describing an upright, metadata-free picture. | `android/app/src/main/java/com/learnharness/android/ui/components/SubmittedImages.kt:77-85`; `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:145-152`; `android/app/src/main/java/learnharness/contracts/ChatRecords.kt:286-293` | Certain for code; visual impact device-dependent |
| A14 | **Low** | The attachment error has no dismiss; it persists until the next successful attach or send. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:158-159`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:180-182`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:319-320` | Certain |
| A15 | **Low** | Every pending chip is labelled "Image"; there is no filename, mime, or thumbnail preview, so two pending images are indistinguishable. | `android/app/src/main/java/com/learnharness/android/MainActivity.kt:178`; `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:162-205` | Certain |
| A16 | **Low-Medium** | Storage is duplicated: the image travels inline (base64) in the message and would also be written to `imageSnapshots`, but the transcript never reads `imageSnapshots`. | `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:296-306`; `android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:87-103`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:42` | Certain |
| A17 | **Low** | The per-image snapshot saves and the message save are not one transaction; a failure after the first snapshot leaves orphans. | `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:296-306`; `android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:156-172` | Certain |
| A18 | **Medium (test gap)** | The controller test double stubs `saveImageSnapshot` as unsupported and there is no `sendWithImages` test, so A8/A9 are invisible to the unit suite. | `android/app/src/test/java/dev/learnharness/android/session/SessionControllerTest.kt:367` (no `sendWithImages` match in `android/app/src/test`) | Certain |

### 2.4 The three blockers in detail

**A9 - snapshot identity.** `RoomChatStore` (like the desktop store at `src/store/chats.ts:281-288`) treats the snapshot id as content identity: 64 lowercase hex characters equal to the SHA-256 of the decoded bytes (`android/app/src/main/java/dev/learnharness/android/persistence/RoomChatStore.kt:158-162`). The caller passes `"img_" + newMessageId()`, which is `img_msg_<12 chars>` (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:83`, `android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:297`). The regex check fails before any write. Worse, the id is minted independently of the message id minted three lines later (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:297-303`), so it would not identify the message either. The store contract itself is covered by a test that uses the digest (`android/app/src/test/java/dev/learnharness/android/persistence/RoomPersistenceTest.kt:106-113`); the controller path is not.

**A10 - the model never sees the image.** The record can hold image blocks (`android/app/src/main/java/learnharness/contracts/ChatRecords.kt:94-98`), and the mapping into display rows can draw them (`android/app/src/main/java/com/learnharness/android/ui/mapping/TranscriptMappings.kt:50-66`). But the request projection reduces a user message to `SessionTranscript.userText`, which filters text blocks (`android/app/src/main/java/dev/learnharness/android/session/SessionMessageCodec.kt:108-111`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:62-69`). The request model cannot represent an image part at all: `ChatMessage.content` is `String?` (`android/app/src/main/java/learnharness/providers/openai/ChatCompletionRequest.kt:20-27`). This is structural, not a one-line wiring miss.

**A12 - the relaunch projection.** `renderSaved` is the only production projection of stored messages, and it calls `SessionTranscript.rows` (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:414-421`). `SessionTranscript.row` for a user message constructs `TranscriptRow.User(id, text)` with the default empty image fields (`android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:42`; defaults at `android/app/src/main/java/com/learnharness/android/ui/model/TranscriptUiModels.kt:105-115`). `TranscriptRows` only calls `SubmittedImages` when those fields are populated (`android/app/src/main/java/com/learnharness/android/ui/components/TranscriptRows.kt:108-111`). The fully tested image mapping in `TranscriptMappings` is not imported by any main-source file (grep over `android/app/src` finds it only in `android/app/src/main/java/com/learnharness/android/ui/mapping/TranscriptMappings.kt` itself and tests). So after relaunch, even a correctly persisted image shows neither a thumbnail nor a count line: the learner row carries text only, and an image-only message projects as an empty "You" row.

---

## 3. Device test script

Unexecuted. It needs the device gate: phone attached, unlocked, app installed, and a provider key for the send case (`docs/android-next-plan.md:24-33`). Record each screenshot path in the PR body; do not claim a pass without it (`docs/android-next-plan.md:88-90`).

### 3.0 Setup and screenshot convention

```sh
# from the repository root; run only at the device gate
adb devices
adb shell pm clear com.learnharness.android     # wipes sessions, settings and keys
adb shell am start -n com.learnharness.android/.MainActivity
mkdir -p /tmp/round9
adb exec-out screencap -p > /tmp/round9/00-launch.png
```

The package and activity come from `android/app/build.gradle.kts:8`, `android/app/build.gradle.kts:14`, and `android/app/src/main/AndroidManifest.xml:12-20`. To make every tap exact, dump the view hierarchy before each case and record the measured bounds:

```sh
adb shell uiautomator dump /sdcard/round9.xml
adb pull /sdcard/round9.xml /tmp/round9/
```

`pm clear` wipes the saved provider key, so re-enter it (Settings -> "Models and keys" -> key field -> Save) before T5. Screenshot names below are the minimum set.

### 3.1 Element map

| Name | Where it is | Source |
|---|---|---|
| Create FAB | Bottom-right 56dp square with a plus, on the list/settings/graph screens | `android/app/src/main/java/com/learnharness/android/ui/components/FloatingChrome.kt:144-161` |
| "Teaching session" | Top pill of the FAB menu | `android/app/src/main/java/com/learnharness/android/ui/components/FloatingChrome.kt:83-90` |
| Mic | Composer row, immediately left of the paperclip; semantics "Dictate" | `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:84-93` |
| Paperclip | Composer row, right of the mic; semantics "Attach files" | `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:94-101` |
| Send | Far right of the composer row; semantics "Send" | `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:102-112` |
| Stop dictation | Square at the right of the dictation strip; semantics "Stop dictation" | `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:173-180` |
| Retry (dictation) | Text button at the right of the error strip | `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:237-263` |
| Retry (turn) | Text button at the right of the red turn-error row | `android/app/src/main/java/com/learnharness/android/ui/components/StatusRows.kt:57-93` |
| Settings gear | Third destination in the bottom pill | `android/app/src/main/java/com/learnharness/android/ui/components/FloatingChrome.kt:130-135` |
| Dictation settings | Settings category "Dictation" | `android/app/src/main/java/com/learnharness/android/ui/screens/SettingsScreen.kt:68-75` |

### 3.2 T1 - Grant the microphone

**Setup:** fresh data (see 3.0).

**Taps:**
1. Create FAB.
2. "Teaching session".
3. Mic.
4. System dialog: "While using the app".

**Expected:** the dialog closes; the dictation strip appears above the composer with the pulsing dot, "Listening" and "Speak now…" (`android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:99`, `android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:141-182`); the composer mic disappears while listening (`android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:216`).

**Screenshots:** `01-permission-dialog.png`, `02-listening.png`.

**Current-code prediction:** PASS.

### 3.3 T2 - Deny the microphone

**Setup:** fresh data again.

**Taps:**
1. Create FAB -> "Teaching session".
2. Mic -> "Don't allow".
3. Mic -> "Don't allow".
4. Mic a third time.

**Expected by the current code:** after each denial the screen is unchanged: no strip, no error, no settings link (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:161-163`; `android/app/src/main/java/com/learnharness/android/ui/screens/ChatScreen.kt:163`). The third tap should show no dialog at all (the OS "don't ask again" state) and still no feedback. Then `adb shell pm grant com.learnharness.android android.permission.RECORD_AUDIO`, tap Mic, and the strip should start (the permission check at `android/app/src/main/java/com/learnharness/android/MainActivity.kt:334-340` passes).

**Screenshots:** `03-deny-first.png`, `04-deny-second.png`, `05-deny-no-dialog.png`, `06-grant-via-adb.png`.

**Current-code prediction:** FAIL for UX (silent). The last step (grant via adb) should PASS.

### 3.4 T3 - Dictate a phrase

**Setup:** T1 granted; a chat open.

**Taps:**
1. Tap the composer field and type `The answer is`.
2. Mic.
3. Say "forty two".
4. Stop dictation.

**Expected:** interim text replaces itself in the strip (`android/app/src/main/java/dev/learnharness/android/session/DictationState.kt:171-175`); after stop, "Finishing..." (`android/app/src/main/java/com/learnharness/android/ui/components/DictationBar.kt:215-233`) and then the draft becomes `The answer is forty two` (append logic at `android/app/src/main/java/com/learnharness/android/MainActivity.kt:221-226`). The strip disappears when the status returns to idle.

**Screenshots:** `07-dictate-interim.png`, `08-dictate-draft.png`.

**Probe:** dictate two short phrases back to back and check that both land (D10).

**Current-code prediction:** PASS on the happy path; the race probe may fail intermittently.

### 3.5 T4 - Attach a photo

**Setup:** chat open; one JPEG/PNG in the gallery.

**Taps:**
1. Paperclip.
2. Pick a photo, then confirm ("Add"/"Select"; wording is system UI).
3. Tap the chip's `x`.
4. Attach the same photo again.
5. Rotate the device to landscape and back.

**Expected:** a chip reading `Image` with a close button appears above the field (`android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:75-77`, `android/app/src/main/java/com/learnharness/android/ui/components/Composer.kt:162-205`); `x` removes it (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:329-331`). After rotation the chip is expected to be gone (A7: `remember`, no `configChanges`; `android/app/src/main/java/com/learnharness/android/MainActivity.kt:158-159`; `android/app/src/main/AndroidManifest.xml:12-20`).

**Screenshots:** `09-chip.png`, `10-chip-removed.png`, `11-chip-after-rotation.png`.

**Current-code prediction:** PASS for attach/remove; FAIL for rotation retention.

### 3.6 T5 - Send with a photo

**Setup:** a chat with a provider key configured; one photo attached; caption `what is this?`.

**Taps:**
1. Attach the photo.
2. Type the caption.
3. Send.
4. Tap Retry on the error row.

**Expected by the current code:** the chip disappears immediately (`android/app/src/main/java/com/learnharness/android/MainActivity.kt:314-321`); the red turn-error row reads `Invalid image snapshot identity` with Retry (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:260-266`; `android/app/src/main/java/com/learnharness/android/ui/components/StatusRows.kt:72-91`); no learner row is appended. Retry re-sends the caption as text only, with no image (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:227-233`).

**Variation (busy):** send a text message that streams, attach a photo while it streams, then Send. Expected: the chip disappears, no message and no error, because `sendWithImages` returns when the job is active (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:209`).

**Screenshots:** `12-send-image-error.png`, `13-retry-text-only.png`, `14-busy-send-chip-gone.png`.

**Current-code prediction:** FAIL (A9). If no key is configured, expect the "Not configured" error instead and the chip already gone (A8); configure a key to reach A9.

### 3.7 T6 - Relaunch and inspect the transcript

**Setup:** T5 must have produced a persisted learner message first. Today it cannot, so this case is a re-test after the A9/A12 fixes.

```sh
adb shell am force-stop com.learnharness.android
adb shell am start -n com.learnharness.android/.MainActivity
```

**Taps:** open the same session from the list.

**Expected after a fix:** the learner row shows the caption and a thumbnail (`android/app/src/main/java/com/learnharness/android/ui/components/TranscriptRows.kt:108-111`; `android/app/src/main/java/com/learnharness/android/ui/components/SubmittedImages.kt:39-72`).

**Expected by the current code:** no learner row at all (the send never persisted), or, if only the snapshot call were bypassed, the caption with no thumbnail (`android/app/src/main/java/dev/learnharness/android/session/SessionController.kt:416`; `android/app/src/main/java/dev/learnharness/android/session/SessionTranscript.kt:42`).

**Screenshot:** `15-relaunch.png`.

**Current-code prediction:** FAIL / not testable as a thumbnail check.

### 3.7.1 Probes after the core six

| Probe | Taps | Expected by current code | Screenshot |
|---|---|---|---|
| WebP refusal | Paperclip -> a `.webp` image (push to Downloads if the gallery hides it) | Red line: `image/webp images are not supported yet; attach a png or jpeg` (`android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:91`) | `16-refuse-webp.png` |
| GIF refusal | Paperclip -> a `.gif` | `image/gif images are not supported yet; attach a png or jpeg` (`android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:91`) | `17-refuse-gif.png` |
| Unknown/HEIC | Paperclip -> a HEIC or unknown image | Generic `Not a supported image (png, jpeg, webp, gif)` (`android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:90`, sniff set at `android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:198-205`) | `18-refuse-heic.png` |
| Oversize | Push an image over 25 MiB and pick it | `Image is X MiB; the limit is 25.0 MiB` (`android/app/src/main/java/dev/learnharness/android/session/Attachments.kt:80-83`) | `19-refuse-large.png` |
| Dictation settings honesty | Settings gear -> Dictation -> pick `OpenAI` -> back -> chat -> Mic | Same platform recognizer; the choice has no effect (D7) | `20-dictation-settings.png` |
| Language honesty | Settings -> Dictation -> Language `hi-IN` -> Save -> chat -> Mic -> speak Hindi | Still the `"en"` hint (D6) | `21-language-setting.png` |

The WebP/GIF/oversize files can be pushed with `adb push <file> /sdcard/Download/`; open them through the picker's file browser if the photo picker filters them out.

### 3.8 Recording results

For each case record: case id, pass/fail, screenshot path, `uiautomator` bounds file, device build, and the exact error text if any. The gate's rule is that a unit that fails its gate stops the queue (`docs/android-next-plan.md:24-33`).

---

## 4. Limits of this audit

- No Gradle run: this audit does not claim the tree compiles or that the unit suite is green. Another build owns the tree.
- No device: every device expectation above is a prediction from code, not an observation. The device script is unexecuted.
- Platform behaviour that needs the device to settle: the `<queries>` effect (D5), recognizer reuse after errors (D8), background listening (D9), and whether the gallery returns HEIC (A5).
- Code-certain findings that no device run can change: A9 (the snapshot id cannot satisfy the store's regex), A10 (the request model has no image content), A12 (the production projection drops images), and D6/D7 (the settings values are never read by the recognizer construction).
- The existing parity document still describes these rows as ABSENT/PARTIAL (`docs/android-parity-gaps.md:33`, `docs/android-parity-gaps.md:49`); it predates this working tree and was not updated by this audit.
