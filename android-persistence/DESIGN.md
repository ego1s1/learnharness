# Design: on-device persistence for the Android port

Status: PR-3 spike, design only. Base `0f4252e283bce5b37b1f91fe8e6f505287e307d5`.
Everything below is derived from the source at that SHA, not from memory.

## 1. What persists today

The web/desktop app keeps every mutable record under one data root
(`config.ts:20-35`, `LH_DATA_DIR` or `<repo>/data`). The Android app has no
repo and no env seam, so all of it moves into app-private storage.

| File(s) | Format | Port | Source |
| --- | --- | --- | --- |
| `chats/<id>.json` | one JSON `ChatRecord` per chat | `ChatStore` | `src/store/chats.ts`, `src/core/contracts/chat.ts:24-54` |
| `graph/nodes.jsonl` | append-only `GraphNode` lines | `GraphStore` | `src/store/graph.ts:54-141` |
| `graph/chains.jsonl` | append-only `GraphChain` assertions | `GraphStore` | `src/store/graph.ts:143-150` |
| `graph/sessions.jsonl` | `SessionCheckpoint` lines | `GraphStore` | `src/store/graph.ts:152-157` |
| `graph/coverage.jsonl` | `CoverageEntry` lines | `GraphStore` | `src/store/graph.ts:159-164` |
| `graph/sources.json` | `{srcId: NotesSource}` map | `GraphStore` | `config.ts:81`, `src/store/graph.ts:166-197` |
| `graph/source-organization.json` | `SourceOrganization` | `SourceOrganizationStore` | `config.ts:83`, `src/store/source-organization.ts` |
| `graph/positions.json` | `{positions, updatedAt}` | `GraphStore` | `config.ts:87`, `src/store/graph.ts:236-264` |
| `graph/render-settings.json` | `GraphRenderSettings` | (route-level) | `config.ts:93`, `src/store/render-settings.ts` |
| `graph/format.json` | `{version}` family stamp | (read guard) | `config.ts:100`, `src/store/graph-format.ts` |
| `settings.json` | delta-shaped `UserSettings` | `SettingsStore` | `config.ts:118`, `src/store/settings.ts` |
| `themes/<id>.json` | `ThemeFile` per theme | `ThemeStore` | `config.ts:141`, `src/store/themes.ts` |
| `prompts/**/*.md` | per-segment prompt overrides | `PromptOverrideStore` | `config.ts:133`, `src/store/prompt-overrides.ts` |
| `jobs/<id>.json` | one `JobRecord` per job | `JobStore` | `src/store/jobs.ts:22` |
| `auth.json` | flat `{VAR: value}` secret map | `AuthStore` | `config.ts:160-162`, `src/store/auth.ts` |
| plugin data dirs | plugin agent/task records | plugin stores | `src/store/plugin-agent-records.ts`, `plugin-task-records.ts` |

Not carried over: `data/dictation/models` (PR-8 replaces dictation) and
`data/debug` (provider stream recordings; debug-only).

## 2. Target architecture

One Room database, `learnharness.db`, owned by the Android app process.

- **Location.** `context.getDatabasePath("learnharness.db")` (app-private
  `databases/`). Secrets' ciphertext rows live in the same DB; the wrapping key
  lives in the Android Keystore. Backup rules exclude the DB: a restored DB on
  another device is undecryptable anyway because the Keystore key never leaves
  the device, and a partial backup of chat data would be worse than none.
- **Threading.** Every Kotlin port method is `suspend`. The TS ports are
  synchronous because Node's sync fs blocks one event loop by design
  (`src/store/chats.ts:5-7`); Kotlin must never block the main thread. Web ports
  stay synchronous; the Android port interface adds `suspend`.
- **Transactions.** Every port method that does read-modify-write opens
  `db.withTransaction { }`. SQLite serializes writers, which is the on-device
  replacement for "the synchronous section cannot interleave".
- **Durability.** WAL journal mode, `PRAGMA synchronous=FULL` on open. The fs
  stores fsync the temp file but not the folder (`src/store/atomic-write.ts:14-16`),
  so Room is at least as durable; FULL makes commits durable through power loss.
- **Large values.** Android `CursorWindow` is ~2 MiB per row. Chat messages,
  images and plugin payloads are stored in fragments under a safe threshold
  (256 KiB) so no single row can exceed it. See § 4.1.
- **Corruption.** One corrupt chat file today costs one chat
  (`src/store/chats.ts:75-107`). A corrupt SQLite file would cost everything, so:
  keep per-record JSON payloads (a bad record stays a bad row, not a bad page),
  run `PRAGMA integrity_check` at open in debug, and ship an explicit export
  (JSON/JSONL zip) that `MIGRATION.md`'s reader can re-import.
- **Single process.** Room is single-process here. The desktop's
  "Electron main hand-edits auth.json while the server reads it" contract
  (`config.ts:146-158`) has no Android counterpart.

## 3. Port → adapter map

Ten ports in `src/core/ports.ts`, ten named adapters in
`room/PortAdapters.kt` + `room/KeystoreAuthStore.kt` (grep evidence in
`VERIFY.md`).

| Port (`src/core/ports.ts`) | Adapter | Tables | Transaction boundary |
| --- | --- | --- | --- |
| `PluginAgentRecordStore` | `RoomPluginAgentRecordStore` | `plugin_agent_records` | save |
| `PluginTaskRecordStore` | `RoomPluginTaskRecordStore` | `plugin_task_records` | save |
| `ChatStore` | `RoomChatStore` | `chat_records` + 7 child tables | every read-modify-write method |
| `GraphStore` | `RoomGraphStore` | `graph_*` (ledgers, sidecars, positions) | every append / upsert / rewrite |
| `SourceOrganizationStore` | `RoomSourceOrganizationStore` | `source_organization` | read + write |
| `JobStore` | `RoomJobStore` | `jobs` | create / update / delete |
| `SettingsStore` | `RoomSettingsStore` | `settings_record` | read + write |
| `ThemeStore` | `RoomThemeStore` | `themes` | write / delete |
| `PromptOverrideStore` | `RoomPromptOverrideStore` | `prompt_overrides` | write / delete |
| `AuthStore` | `KeystoreAuthStore` | `auth_entries` + Keystore key | set / delete |

## 4. Store-by-store decisions

### 4.1 ChatStore

The record is a mix of hot scalar state, opaque native agent history, and
append-only logs. One table per concern:

- `chat_records`: identity, title, timestamps, kind, version, `settings_json`,
  `tree_json`, private `resume_json`. No messages.
- `chat_message_parts`: one row per fragment of one message, `(chat_id, seq,
  part_no)`. `seq` preserves array order, `message_id` is indexed for queries,
  `text` holds the exact JSON text of the message. A message under 256 KiB is
  one part; bigger ones are split on UTF-8 boundaries.
- `chat_turns` / `chat_extractions`: append-only usage logs. The port's
  idempotency ("append once per turn id / startedAt",
  `src/core/ports.ts:80-86`) becomes a unique index `(chat_id, turn_id)` /
  `(chat_id, started_at)` plus `INSERT OR IGNORE`; the fs adapter scans the
  array instead (`src/store/chats.ts:301-303, 313-315`).
- `chat_images` + `chat_image_parts`: snapshot metadata plus chunked bytes.
  The fs record stores base64 text; Room stores decoded bytes (`BLOB`) and the
  adapter re-encodes on read. `saveImageSnapshot`'s sha256 check stays in the
  adapter (`src/store/chats.ts:282`).
- `chat_side_threads` + `chat_side_messages`: thread metadata (anchor text,
  open flag, resume reference) and messages by seq. The compare-and-save
  barrier (`src/store/chats.ts:397-409`) becomes a transaction that re-reads
  the thread, compares raw JSON text, then updates.

All mutations of `chat_records` and its children happen inside one
`withTransaction`, which is exactly the fs adapter's documented discipline
("a synchronous read/merge/write keeps concurrent worker and turn writes from
losing snapshots", `src/store/chats.ts:280-281`).

### 4.2 GraphStore

Ledgers are append logs, not entity tables: `nodes.jsonl` may contain the same
id several times (link-appends) and chains merge at read
(`src/store/graph.ts:2-16`, `src/core/contracts/graph.ts:158-193`). The Room
tables therefore keep an `autoGenerate` `seq` primary key and **no unique
constraint on id**; child tables hold aliases, premises and provenance.
`readNodes()` reassembles in `seq` order with three queries grouped in Kotlin
(not `@Relation`: child order must be preserved and N+1 would be worse).

`rewriteLedgers` (`src/core/ports.ts:170-175`) is one transaction that deletes
and reinserts only the provided ledgers. The fs adapter replaces files one at a
time (`src/store/graph.ts:212-233`); a crash between two files can leave a
half-rewritten graph, while Room's one transaction cannot. That is a deliberate
strengthening, noted as a difference in § 6.

The format stamp (`graph/format.json`, `src/store/graph-format.ts`) is a `meta`
row: reads throw on a newer stamp, writes create the current one.

### 4.3 JobStore

`jobs` keeps indexed copies of `kind`, `chat_id`, `tool_call_id`, `status`,
`updated_at` beside the verbatim `record_json`. The copies are derived from the
record in the same transaction; no unique index is added on
`(chat_id, tool_call_id)` because the fs store never enforced one and
`findJobByToolCallId` returns the newest match (`src/store/jobs.ts:107-110`),
not "the" match.

### 4.4 SettingsStore

One row, one JSON column. `UserSettings` is deliberately delta-shaped and the
sanitizer preserves unknown keys verbatim for forward compatibility
(`src/core/settings.ts:557-576`); typed columns would silently drop a newer
app's fields. The sanitizer remains the authority on read and write
(`src/store/settings.ts:125-143`).

### 4.5 ThemeStore, PromptOverrideStore, SourceOrganizationStore

- `themes(id PK, name, mode, colors_json)`: invalid rows are skipped on read
  exactly like invalid files (`src/store/themes.ts:19-27`).
- `prompt_overrides(segment_path PK, text)`: the traversal guard
  (`isValidSegmentPath`) stays in the adapter; the file walk becomes an indexed
  prefix query.
- `source_organization(id=1, json)`: one document; `parseSourceOrganization`
  refuses corrupt/ newer data rather than overwriting (`src/core/source-organization.ts`).

### 4.6 Plugin record stores

The fs stores are constructed per directory and use `fs.realpathSync(root)` as
the resume namespace (`src/store/plugin-agent-records.ts:32-50`). On Android the
adapter takes a logical `namespace: String` (the plugin data namespace) and
scopes rows by it. Whole records stay JSON with indexed identity columns; the
strict validators (`validate()` in both stores) run in Kotlin before the write,
so the DB never holds a record the fs store would have rejected.

## 5. Keystore design: replacing plaintext `auth.json`

### 5.1 Threat model

Today `auth.json` is plaintext, mode 0600, by design hand-editable
(`src/store/auth.ts:1-18`). On Android the same secrets must survive: process
death, a lost or stolen device with the app data extracted, and accidental
inclusion in logs or backups. Keystore-backed AES-GCM means the ciphertext is
useless without a key that never leaves the device's secure hardware/keystore.
It does **not** protect against code running as the app (root, instrumentation):
nothing at this layer can.

### 5.2 Key

- `KeyGenParameterSpec(alias = "lh_auth_v1", PURPOSE_ENCRYPT | PURPOSE_DECRYPT)`
  with `KeyProperties.KEY_ALGORITHM_AES`, block mode `GCM`, padding `NONE`,
  key size 256.
- `setUserAuthenticationRequired(false)`: background jobs and boot-time reads
  need keys without a per-use biometric prompt; the device lock is the
  boundary. `setUnlockedDeviceRequired(false)` for the same reason.
- StrongBox is not required: fall back to TEE when unavailable
  (`setIsStrongBoxBacked(true)` only when `FEATURE_STRONGBOX_KEYSTORE` is
  present, with a TEE retry).
- Aliases are versioned (`lh_auth_v1`) so a future key rotation can re-wrap.

### 5.3 Ciphertext storage

`auth_entries(name TEXT PK, kind TEXT NOT NULL, iv BLOB NOT NULL, ciphertext
BLOB NOT NULL, key_alias TEXT NOT NULL, updated_at TEXT NOT NULL)`.

- AES/GCM/NoPadding, random 12-byte IV per write, 128-bit tag appended by the
  provider.
- AAD binds the entry identity and kind:
  `"$name\u0000$kind\u0000lh_auth_v1"`. Swapping ciphertexts between rows fails
  decryption instead of returning the wrong secret.
- `kind`: `string` for ordinary env-style keys, `json` for reserved structured
  entries (`LH_CUSTOM_STT_AUTH`, the custom-provider key/binding). This mirrors
  `authVars()`'s string projection and the reserved-entry readers
  (`src/store/auth.ts:80-86, 128-174`).

### 5.4 Port behavior

- `authVars()`: decrypt every `string` entry; reserved structured entries are
  excluded from the projection exactly as today.
- Corrupt/undecryptable ciphertext must not be mistaken for "no keys":
  ordinary read returns `{}` (the documented first-boot state,
  `src/core/ports.ts:289-292`), but every write path first does the strict read
  (`readStoredMap`, `src/store/auth.ts:63-78`) and throws `AuthStorageError`
  rather than overwriting a damaged record with `{}`.
- `setAuthVar` / `deleteAuthVar`: `withTransaction` read-validate-encrypt-write.
  Absent delete is a silent success, like `src/store/auth.ts:119-125`.
- No `process.env` projection: the web's fill-gap precedence
  (`src/server/keys.ts`) has no meaning on-device. Keys come from Keystore only.
- No logs: exceptions never carry values; `toString` of the payload is never
  called; release builds are non-debuggable.

### 5.5 Key loss and migration

- Factory reset, restore to a new device, or key invalidation
  (`KeyPermanentlyInvalidatedException`) leaves undecryptable rows. The app
  surfaces "re-enter your provider keys", never silently starts empty on a
  write path.
- Import from `auth.json` is explicit and opt-in: read the file, validate the
  map, encrypt each entry, commit one transaction, then delete the source file
  if the user asks. Plaintext may still exist in flash backup blocks or a
  desktop copy; secure erase is not promised on flash.

## 6. Every sync-fs assumption that differs under Room

Grouped; each item names the fs behavior and its Room counterpart.

### Concurrency and atomicity

1. **Mutual exclusion comes from the sync section.** `src/store/chats.ts:280-281`
   ("a synchronous read/merge/write keeps concurrent worker and turn writes
   from losing snapshots"), `:371-376`, `src/store/auth.ts` read-then-write,
   `src/store/jobs.ts:80-89`. Room has no implicit section: every one of these
   methods must be wrapped in `withTransaction`, or two coroutines lose updates.
2. **Atomicity comes from rename.** `writeFileAtomicSync` gives all-or-nothing
   file replacement (`src/store/atomic-write.ts:1-29`). Room gives it per
   transaction commit, including multi-table changes that the fs version does
   one file at a time.
3. **No locking, last writer wins** (`src/store/atomic-write.ts:17`). Room
   serializes writers; transactions queue instead of racing. Long transactions
   now block other writers, which the fs version never did.
4. **Readers see old or new complete bytes** (`src/store/atomic-write.ts:5-6`).
   Room readers see the last committed snapshot; inside a write transaction a
   reader sees uncommitted rows. The adapter must not leak rows read inside a
   transaction before it commits.
5. **The Windows in-place fallback disappears.** `allowInPlaceFallback`,
   `nativeSettlement` and `requireAtomic` (`src/store/atomic-write.ts:41-67`,
   `src/store/chats.ts:65-69`, `src/store/jobs.ts:33-43`,
   `src/core/ports.ts:57-60`) exist because a held file can force a non-atomic
   save. Room has no such fallback: the option becomes a no-op (or selects
   `synchronous=FULL` for barrier writes).
6. **Durability is weaker on the fs side.** fsync of the temp file, never the
   folder (`src/store/atomic-write.ts:14-16`). WAL + `synchronous=FULL` is
   strictly stronger; `synchronous=NORMAL` (Android default) would be weaker, so
   the open config sets FULL.
7. **Events fire after the write.** `emit("chats-changed")` etc. run
   post-write (`src/store/chats.ts:29-37, 52, 342, 354`, `src/store/jobs.ts:45-48`).
   In Room they must fire after `withTransaction` returns, never inside, or a
   listener can query pre-commit state.
8. **Cross-process access exists today.** Electron main and the server share
   `auth.json`; Room is used from one process. Multi-process would need
   `enableMultiInstanceInvalidation` and no process-local caching.

### Record semantics

9. **Read-modify-write methods** (each needs a transaction): `saveMessages`,
   `saveAntigravityResume`, `saveImageSnapshot`, `appendTurnUsage`,
   `appendExtractionUsage`, `saveSettings`, `renameChat`, `saveTree`,
   `updateSideChats`, `saveSideAntigravityResume` (`src/store/chats.ts:239-409`);
   `createJob`/`updateJob`/`deleteJobsForChat` (`src/store/jobs.ts:49-131`);
   `upsertSource`/`appendSourceUsage`/`deleteSources` and `writePositions`
   (`src/store/graph.ts:168-205`); every `authStore` mutation; plugin `save`.
10. **JSON text is the comparison currency, canonicalized the same way on
    both sides.** `saveMessages` compares
    `JSON.stringify(messages.slice(0, count))` and `updateSideChats`/
    `saveSideAntigravityResume` compare stringified anchors and messages
    (`src/store/chats.ts:245-256, 384, 400`). Storage keeps the exact text
    (lossless round-trip), but each comparison must parse-then-serialize both
    sides through one canonical serializer, exactly like `JSON.stringify`.
    Comparing raw text alone would falsely mismatch an imported file's
    whitespace; re-serializing only one side would mismatch key order.
    Residual risk: JS and Kotlin number formatting differ for exotic values
    (1e21, -0), so a test must pin the message shapes in the golden fixtures.
11. **Timestamp ordering is `localeCompare`, not byte order.**
    `src/store/chats.ts:230` and `src/store/jobs.ts:101` sort ISO strings with
    `localeCompare`; SQL `ORDER BY text DESC` uses BINARY collation. For
    canonical ISO-8601 UTC strings they agree, but an imported record with a
    non-UTC offset or odd format can order differently. Either validate/normalize
    timestamps at import or sort in Kotlin with a matching comparator.
12. **Base64 leniency.** Node's `Buffer.from(data, "base64")` tolerates junk;
    Kotlin's `Base64` decoder is strict (`src/store/chats.ts:282`). Validation
    must reject early or replicate the lenient decode, or a snapshot that the
    web accepts fails on Android.
13. **`structuredClone` before the callback.**
    `src/store/chats.ts:380` hands the callback deep copies. Kotlin needs an
    explicit deep copy (JSON round-trip), or the callback can mutate stored rows.
14. **The callback runs inside the lock.** `updateSideChats` takes an arbitrary
    synchronous function (`src/core/ports.ts:106`). Under Room it runs inside
    `withTransaction`; it must stay non-suspending and do no IO, or it can
    deadlock the single writer.
15. **Idempotent appends are scans today** (`src/store/chats.ts:301-303,
    313-315`, `src/store/graph.ts:193-195`). Room does it with unique indexes and
    `INSERT OR IGNORE`, which is stronger (dedupes even under concurrency).
16. **Compare-and-save barriers.** `saveSideAntigravityResume` throws when the
    thread or reference changed (`src/store/chats.ts:397-409`). The Room
    version must re-read and compare inside the transaction; a check outside
    it is a lost-update bug.
17. **Delete return values are best-effort.** `deleteChat` returns false on any
    unlink error (`src/store/chats.ts:350-359`), `deleteJobsForChat` counts
    successful unlinks (`src/store/jobs.ts:116-131`). Map `DELETE` row counts to
    the same booleans/ints.

### Graph ledgers

18. **Duplicate ids are the format.** A later `nodes.jsonl` line for an id is a
    link-append (`src/store/graph.ts:2-16`). A relational PK/unique index on
    `id` would silently destroy history. Seq-keyed rows, no unique id.
19. **Torn appends are tolerated.** A partial last line is skipped on read
    (`src/store/graph.ts:60-79`). SQLite rows are atomic, but the migration
    reader must still tolerate a torn last line in the source files.
20. **Read-time shape validation.** The fs reader skips lines that don't match
    the contract (`src/store/graph.ts:88-128`). In Room, validation moves to the
    write/import boundary; a runtime read returns typed rows. If the DB file is
    damaged, SQLite fails loudly instead of skipping one line.
21. **The format stamp can refuse reads** (`src/store/graph-format.ts:42-52`).
    A `meta` row keeps that honest-refusal behavior, including on import.
22. **Rewriting is per-file today** (`src/store/graph.ts:207-233`): a crash can
    leave nodes rewritten and chains not. One Room transaction is all-or-nothing.
23. **Positions carry an `updatedAt` header** (`src/store/graph.ts:236-264`)
    that reads discard. Keep it in `meta` so a future conflict check can exist.
24. **Sources upsert preserves the usage log** (`src/store/graph.ts:168-173`).
    In SQL: update the record columns, leave the extractions column untouched,
    in one statement/transaction.

### Auth, settings, themes, prompts, plugins

25. **`auth.json` is a hand-editable file with 0600** (`config.ts:146-162`,
    `src/store/auth.ts:1-18, 96-107`). Keystore ciphertext rows remove the
    hand-edit contract and the mode; app sandbox is the new boundary.
26. **Auth read is tolerant, write is strict** (`src/store/auth.ts:63-94`).
    Keep exactly that split across decrypt failures.
27. **Settings distinguishes absent from a dangling symlink**
    (`src/store/settings.ts:51-71`). Android app-private storage has no
    user-created symlinks; absent row = first boot. Keep the corrupt-vs-absent
    distinction for file-access policy, not the lstat walk.
28. **Settings preserve unknown keys** (`src/core/settings.ts:557-576`): the
    Room column must be the whole JSON document, not typed columns.
29. **Themes skip invalid files individually** (`src/store/themes.ts:31-44`);
    skip invalid rows individually the same way.
30. **Prompt override paths are validated for traversal**
    (`src/store/prompt-overrides.ts:26-28, 64-88`); keep `isValidSegmentPath`
    in the Kotlin adapter even though SQL has no path semantics.
31. **Plugin resume namespace is a realpath** (`src/store/plugin-agent-records.ts:49`);
    Android uses a logical namespace because there is no per-plugin directory.
32. **"Record disappeared while loading"** (`src/store/plugin-agent-records.ts:55`)
    cannot happen inside a Room transaction; the error path becomes a
    validation error instead.

### Platform

33. **The `LH_DATA_DIR` / `LH_AUTH_FILE` seams are gone** (`config.ts:8-22,
    160-162`). App-private storage replaces them; the migration reader is the
    only path between the two worlds.
34. **Backup and restore change shape.** Files are copyable/inspectable today;
    a Room DB needs a checkpointed export. Ship an export/import path, exclude
    the DB from Android auto-backup, and let `MIGRATION.md` consume the export.
35. **CursorWindow is a new limit with no fs analog.** Whole-file reads never
    had a 2 MiB row limit; Room does. Hence the fragment tables (§ 2, § 4.1).
36. **Corruption blast radius is bigger.** Per-file corruption today loses one
    record; per-database corruption loses all. Mitigations in § 2.
37. **Blocking is not free.** The fs adapters block the event loop on purpose;
    Room on the main thread throws. Kotlin ports must be `suspend`.
38. **`removeLeftoverTemps` has no analog** (`src/store/atomic-write.ts:69-83`):
    no temp files exist.
39. **File modes for jobs/auth** (`src/store/jobs.ts:34-42`,
    `src/store/auth.ts:100-107`) become app sandbox + Keystore; no chmod
    equivalent is needed or possible.

## 7. Decisions taken provisionally

I made these calls to keep the design concrete; all are reversible.

1. **Hybrid document/relational chat storage** (JSON fragments for messages,
   typed child tables for usage and side threads). Alternative: one JSON
   document per chat. Rejected because idempotent appends and the
   compare-and-save barrier map to keys and transactions, and the document
   would still need chunking.
2. **One Room DB for everything** including ciphertext rows. Alternative: a
   separate secrets DB. One DB keeps transactions across chat+auth simple;
   the Keystore key is the security boundary, not the file.
3. **`synchronous=FULL` + WAL.** Slower writes, but this DB holds the money
   log and native resume barriers.
4. **Suspend Kotlin ports.** Alternative: keep synchronous ports and
   `runBlocking` in the adapter, rejected as a main-thread hazard.
5. **Settings as one JSON column.** Typed columns would drop unknown keys.
6. **Graph ledgers typed with seq, no unique ids.** Faithful to append-merge
   semantics.
7. **Message fragments at 256 KiB.** Chosen below the 2 MiB window with room
   for cursor overhead.

## 8. Open questions for the operator

1. Is an export/import archive (JSON/JSONL zip) a PR-3 deliverable or PR-10?
   The migration reader can serve as the import half either way.
2. Should `auth.json` import be automatic on first launch when found, or
   always an explicit user action? The design assumes explicit.
3. Is `synchronous=FULL` acceptable for the perf box ("100 recent chats"), or
   should only barrier writes use it?
4. Should the DB be excluded from Android auto-backup entirely, or should chat
   data (non-secret) be backed up while auth rows are excluded? Excluding
   everything is the simple, safe default.

## 9. Risks

- **CursorWindow.** If any single JSON element exceeds the window after
  fragmenting, the read fails. The fragment size is a constant to tune in PR-3
  implementation against a real oversized image message.
- **JSON text fidelity.** Any layer that parses and re-serializes messages
  breaks the fs adapter's prefix comparisons. The design forbids it; a test
  must pin byte-identical round-trips.
- **Keystore unavailability.** Some devices have flaky Keystore providers; the
  adapter needs a clear degraded state, never silent key loss.
- **Migration scale.** A large graph (hundreds of thousands of JSONL lines)
  must import in batched transactions with progress and resume markers.
