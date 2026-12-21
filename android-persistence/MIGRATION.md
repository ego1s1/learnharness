# Migration reader: existing files → Room

Status: PR-3 spike plan. Base `0f4252e283bce5b37b1f91fe8e6f505287e307d5`.

Goal (plan § PR-3): one-time import of the desktop data directory so a user
moving to Android keeps chats, settings, graph ledgers, jobs and keys. The
reader is also the import half of the export/backup path (§ 8 of `DESIGN.md`).

## 1. Input

A user-picked directory through the Storage Access Framework (or an exported
zip with the same layout):

```
<root>/
  chats/<id>.json
  graph/{nodes,chains,sessions,coverage}.jsonl
  graph/{sources,positions,render-settings,source-organization,format}.json
  jobs/<id>.json
  settings.json
  themes/<id>.json
  prompts/**/*.md
  auth.json                 (optional, explicit consent only)
  plugins/<namespace>/...   (optional; plugin data layout)
```

Discovery rules, matching the fs adapters:

- Only names ending in the expected extension are read
  (`src/store/chats.ts:187-190`, `src/store/themes.ts:39-43`).
- `.tmp-<uuid>` leftovers are ignored (the fs listings already skip them,
  `src/store/atomic-write.ts:26-28`) and are never deleted by the importer.
- Ids must pass the same guards as the stores (`^[A-Za-z0-9_-]+$` for chats,
  `src/store/chats.ts:24-27`; plugin ids, `src/store/plugin-agent-records.ts:7-9`).
  A bad file name is quarantined, not imported.
- A missing directory is not an error (the fs stores treat it as empty,
  `src/store/chats.ts:183-234`, `src/store/themes.ts:32-38`).

## 2. Ordering

1. `settings.json`
2. `themes/`, `prompts/`
3. `graph/format.json` (guard first), then graph ledgers and sidecars
4. `chats/`
5. `jobs/`
6. plugin namespaces
7. `auth.json` last, explicit consent only

Auth last so a crash never leaves the user with imported keys but no imported
data, and so the plaintext source can be deleted only after everything else
succeeded.

## 3. Per-format readers

### 3.1 chats/<id>.json

For each file, in ONE Room transaction:

1. Read bytes, `JSON.parse`. A parse failure quarantines the record; it never
   aborts the import.
2. Must be a JSON object (`src/store/chats.ts:82-85`).
3. `version` guard: a numeric version greater than `CURRENT_CHAT_VERSION` (2)
   is quarantined with the same honest-refusal message
   (`src/store/chats.ts:86-93`), never downgraded or rewritten.
4. Validate `sideChats` structure (`src/store/chats.ts:95-103`); invalid →
   quarantine the record.
5. Drop invalid `antigravityResume` references
   (`src/store/chats.ts:104-105`) instead of failing the record.
6. Insert `chat_records` (`version` absent = 1; `kind` absent = teach), fragment
   `messages` (256 KiB parts), `turns`, `extractions`, `imageSnapshots`
   (base64 → BLOB; the sha256 is re-checked and a mismatched snapshot is
   dropped while the chat still imports), side threads and side messages.
   Kotlin's Base64 decoder is strict where Node's is lenient: use the MIME
   decoder or validate the input first (DESIGN.md § 6 item 12).
7. Record `message_count` and the source hash in `imports`.

A record that fails validation leaves no partial rows (the transaction rolls
back).

### 3.2 graph/*.jsonl

- Read `format.json` first. A version newer than `CURRENT_GRAPH_FORMAT_VERSION`
  refuses the whole graph import (`src/store/graph-format.ts:42-52`), exactly
  like the web reader.
- Stream line by line. Empty lines are skipped; a line that fails
  `JSON.parse` is skipped and counted (a torn append,
  `src/store/graph.ts:60-79`).
- Each parsed line goes through the same strict shape guards as
  `src/store/graph.ts:88-128`. Invalid lines are skipped and counted.
- Insert rows preserving file order (`seq`). No dedupe: duplicate ids are
  meaningful link-appends (`src/store/graph.ts:2-16`).
- Batch in transactions of N lines (N tuned in PR-3) with a resume marker per
  file.

### 3.3 graph sidecars

- `sources.json`: each entry validated as `NotesSource`; invalid entries are
  skipped (`src/store/graph.ts:271-290`). Upsert preserves any existing
  extraction log (`src/store/graph.ts:168-173`).
- `positions.json`: `{positions: {id: {x, y}}, updatedAt}`; only finite numbers
  survive (`src/store/graph.ts:241-259`); `updatedAt` goes to `meta`.
- `render-settings.json`: sanitize with `sanitizeRenderSettings`; a corrupt
  file is skipped (the web reader returns null → defaults,
  `src/store/render-settings.ts:20-33`).
- `source-organization.json`: `parseSourceOrganization`; invalid data refuses
  that one import rather than overwriting (`src/core/source-organization.ts`).

### 3.4 settings.json

1. Parse. Failure → quarantine, app starts at factory defaults.
2. Keep the RAW parsed document as the stored JSON (unknown top-level keys and
   unknown section keys survive; the sanitizer runs on every read anyway,
   `src/core/settings.ts:557-576`). This differs from the web write path,
   which stores a sanitized record (`src/store/settings.ts:131-143`); on
   import, preserving beats normalizing.
3. A newer `version` is preserved untouched, like the web sanitizer
   (`src/store/settings.ts:119-122`).
4. File-access policy: malformed policy is kept as-is in the raw document; the
   next read applies the existing restricted fallback
   (`src/store/settings.ts:112-118`).

### 3.5 jobs/<id>.json

Parse, validate the `JobRecord` shape (id, kind, chatId, toolCallId, status,
activity, timestamps; `src/core/contracts/jobs.ts:34-61`), insert by id. A
re-import keeps the record with the newer `updatedAt` (same list order rule as
`src/store/jobs.ts:92-105`). Invalid files are quarantined.

### 3.6 themes/<id>.json and prompts/**/*.md

- Themes: run `parseThemeFile`; invalid files are skipped with a count
  (`src/store/themes.ts:19-27`).
- Prompts: walk the tree, keep only `.md` under valid segment paths
  (`src/store/prompt-overrides.ts:45-62`), insert `(segment_path, text)`.

### 3.7 plugin namespaces

Read each plugin directory the user selects, run the same record validators as
`src/store/plugin-agent-records.ts:10-24` and
`src/store/plugin-task-records.ts:14-47`, and insert scoped by namespace. A
corrupt record is quarantined with its id, never partially imported.

### 3.8 auth.json (explicit consent)

1. Show the file name and entry count, never the values.
2. Parse. A non-object or corrupt file aborts with no writes
   (`src/store/auth.ts:63-78`).
3. For each entry: classify `string` vs reserved `json`, encrypt with the
   Keystore key (§ 5 of `DESIGN.md`), insert in one transaction.
4. On success, ask whether to delete the source file. Never delete silently.
5. Never log names+values together; names alone are fine.

## 4. Idempotency and re-import policy

An `imports(kind, source_path, sha256, imported_at, status, counts_json)` table
records every file attempt.

| Kind | Same hash again | Changed hash |
| --- | --- | --- |
| chats | skip | upsert by id, last `updatedAt` wins; on-device records absent from the source are never deleted |
| settings | skip | replace the single row when the source is newer (no timestamp exists; ask the user) |
| graph ledgers | skip | refuse with "graph was already imported; reset the graph import first" (append-only; a silent second import duplicates lines) |
| graph sidecars | skip | replace the map/settings/positions |
| jobs | skip | upsert by id, newer `updatedAt` wins |
| themes/prompts | skip | upsert by id/path |
| plugin records | skip | upsert by (namespace, id) |
| auth | skip | per-entry upsert only after re-confirming with the user |

The graph refusal is the one destructive-looking rule: it protects the
append-only truth from accidental duplication.

## 5. Failure handling

- Every record imports in its own transaction; a failure quarantines that
  record and continues.
- `import_failures(kind, source_path, reason_code, reason_text, at)` stores no
  raw content (it can contain secrets or learner data).
- The summary screen shows imported/skipped/quarantined per kind and links to
  the failure list.
- Cancellation stops between records; already-imported records stay, and the
  hash markers make a retry safe.
- A source file that changes during the import (hash mismatch at the end) is
  reported, not half-merged: the file hash is checked again before the
  marker commits.

## 6. Version guards (honest refusals)

| Source | Newer than this app | Behavior |
| --- | --- | --- |
| chat record | `version > 2` | quarantine, message, never rewrite |
| graph family | `format.json version > 1` | refuse the whole graph import |
| settings | `version > 1` | import raw, preserve unknown keys |
| plugin record | `version != 1` | quarantine that record |

## 7. Post-import verification

- Compare source counts (files/lines) with imported counts plus skipped plus
  quarantined; the import fails loudly if they don't add up.
- `PRAGMA integrity_check` after the import.
- Spot-check one chat, one settings delta and one graph ledger against the
  golden fixtures (`tests/fixtures/golden-data/`) as unit tests, per the PR-3
  plan's unit box.

## 8. Performance

- Batched inserts (`@Insert` list), transactions sized by bytes not rows.
- One writer; the import runs on `Dispatchers.IO` with a foreground progress
  notification if the user leaves the screen.
- The PR-3 perf box (100 recent chats) is measured after import on the Room
  path against the trunk JSON read; this plan only fixes the read shape.
