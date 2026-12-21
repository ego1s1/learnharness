# Android persistence (PR-3 spike)

Design artifacts for the on-device persistence layer of the Android port.
Nothing here is built or run by the web app; the directory is self-contained.

- Base SHA: `0f4252e283bce5b37b1f91fe8e6f505287e307d5`
- Plan: `docs/android-port-plan.md` (§ PR-3 - Local persistence)
- Scope: this directory only. No file outside `android-persistence/` was changed.

## Contents

| Path | What it is |
| --- | --- |
| `DESIGN.md` | The design: Room architecture, port-to-adapter map, Keystore-backed auth, and every sync-fs assumption that changes under Room |
| `MIGRATION.md` | The one-time reader plan from the existing JSON/JSONL files into Room |
| `VERIFY.md` | Evidence for this spike: `java -version`, port/adapter grep counts, base SHA, method |
| `room/Ports.kt` | Kotlin mirror of the ten `src/core/ports.ts` interfaces (sketch; PR-2 owns final shapes) |
| `room/Entities.kt` | Room `@Entity` sketches |
| `room/Daos.kt` | Room `@Dao` interface sketches, including the transaction methods the ports need |
| `room/Database.kt` | The `@Database` sketch and open configuration |
| `room/PortAdapters.kt` | One named adapter class per port (the grep-checked mapping) |
| `room/KeystoreAuthStore.kt` | The `AuthStore` adapter: Android Keystore + Room ciphertext rows |
| `schemas/` | JSON Schema (2020-12) for the file formats the migration reads |

## Source read for this spike

`src/core/ports.ts`, `src/server/stores.ts`, `config.ts` (the data-root seam; the
brief's `src/server/config.ts` does not exist at this SHA), `src/store/*.ts`
(atomic-write, chats, graph, graph-format, jobs, settings, themes, auth,
prompt-overrides, source-organization, render-settings, plugin records),
`src/core/contracts/*.ts`, `src/core/settings.ts`, `src/core/themes.ts`,
`src/core/antigravity-resume.ts`, `src/core/native-messages.ts`.

## Status

Design-only. Not compiled: no Java runtime is installed on this machine
(`java -version` output is recorded verbatim in `VERIFY.md`). The Kotlin files
are sketches that pin schema, transaction boundaries and adapter names, not
shippable code.
