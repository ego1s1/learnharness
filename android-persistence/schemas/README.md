# Schemas

JSON Schema (2020-12) for the file formats `MIGRATION.md` reads. They are
structural documentation and test input, not runtime gates: the TS stores
(and their PR-2 Kotlin ports) stay the authority, and several of them are
deliberately more lenient than the store (unknown properties are allowed,
numbers are not range-checked where the sanitizer clamps).

| File | Format |
| --- | --- |
| `chat-record.schema.json` | `chats/<id>.json` |
| `graph-ledgers.schema.json` | one line of `graph/*.jsonl` |
| `graph-sidecars.schema.json` | `graph/*.json` (sources, positions, format, render-settings, source-organization) |
| `settings.schema.json` | `settings.json` |
| `auth.schema.json` | `auth.json` |
| `job-record.schema.json` | `jobs/<id>.json` |
| `theme-file.schema.json` | `themes/<id>.json` |

Validated against `tests/fixtures/golden-data/` in PR-3 implementation. The
fixtures are read-only inputs from the web repo; nothing here modifies them.
