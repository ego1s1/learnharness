# Verification

- Task: PR-3 spike, on-device persistence design (plan `docs/android-port-plan.md` § PR-3).
- Base SHA: `0f4252e283bce5b37b1f91fe8e6f505287e307d5` (`git rev-parse HEAD`, clean tree at start).
- Scope: `android-persistence/` only. No branch was pushed and no PR was opened (local files only, per the operator update).

## 1. java -version (exact)

```
$ java -version
The operation couldn’t be completed. Unable to locate a Java Runtime.
Please visit http://www.java.com for information on installing Java.

exit=1
```

`which java` resolves to `/usr/bin/java`, but there is no Java runtime behind
it. Consequence: the Kotlin sketches in `room/` are not compiled on this
machine. They are design artifacts; the deliverable is the design, and
compilation belongs to PR-3 implementation inside the `android/` project.
This is an environment finding, not a blocker for the design.

## 2. Port coverage (both sides)

Ports declared in `src/core/ports.ts`:

```
$ grep -cE 'export interface [A-Za-z]+Store' src/core/ports.ts
10
```

Named adapters in this output:

```
$ grep -rhoE 'class [A-Za-z]+Store' android-persistence/ | wc -l
10
```

One-to-one match (multi-line class declarations checked with a script, since a
plain grep cannot span lines):

```
OK   PluginAgentRecordStore     -> RoomPluginAgentRecordStore
OK   PluginTaskRecordStore      -> RoomPluginTaskRecordStore
OK   ChatStore                  -> RoomChatStore
OK   GraphStore                 -> RoomGraphStore
OK   SourceOrganizationStore    -> RoomSourceOrganizationStore
OK   JobStore                   -> RoomJobStore
OK   SettingsStore              -> RoomSettingsStore
OK   ThemeStore                 -> RoomThemeStore
OK   PromptOverrideStore        -> RoomPromptOverrideStore
OK   AuthStore                  -> KeystoreAuthStore

ports=10 matched=10
```

`AuthStore` is the one adapter that is not Room-backed for its secrets:
`KeystoreAuthStore` keeps ciphertext rows in Room and the key in the Android
Keystore (`DESIGN.md` § 5).

## 3. Deliverables against the brief

| Brief item | Where |
| --- | --- |
| Room entity + DAO sketches matching each port | `room/Entities.kt` (30 entities), `room/Daos.kt` (12 DAOs), `room/Database.kt` |
| Named adapter per port | `room/PortAdapters.kt` (9), `room/KeystoreAuthStore.kt` (1) |
| JSON schemas for existing formats | `schemas/`: chat record, graph ledgers, graph sidecars, settings, auth (+ jobs, theme) |
| Migration reader plan | `MIGRATION.md` |
| Keystore design replacing auth.json | `DESIGN.md` § 5, `room/KeystoreAuthStore.kt` |
| Sync-fs assumptions vs Room transactions | `DESIGN.md` § 6, 39 numbered items |

Also produced: Kotlin port mirror (`room/Ports.kt`), architecture decisions
(`DESIGN.md` § 2-4), provisional decisions and open questions (§ 7-8), risks
(§ 9).

## 4. Method

- Read the ports (`src/core/ports.ts`), the composition root
  (`src/server/stores.ts`), the data-root seam (`config.ts`) and every fs
  adapter under `src/store/` that implements or supports them, plus the domain
  contracts they persist (`src/core/contracts/*`, `settings.ts`, `themes.ts`,
  `native-messages.ts`, `antigravity-resume.ts`, `source-organization.ts`).
- Cross-checked file formats against `tests/fixtures/golden-data/` (read-only:
  one chat record, graph ledgers, sources/positions/render settings, one job
  record, settings.json).
- The brief named `src/server/config.ts`; no such file exists at this SHA.
  The data-root layout lives in the repo-root `config.ts:20-35`, which is what
  I read. Recorded rather than guessed around.
- No source outside `android-persistence/` was modified.

## 5. Status

**PASS** (design deliverables complete, port coverage 10/10), with one
environment finding: no Java runtime, so the Kotlin sketches are uncompiled.
