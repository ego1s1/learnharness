# Bringing upstream changes down to the Android app

The Android app is a separate implementation of the same contracts. Upstream
web changes reach it through three levers, in this order.

## 1. The drift detector

`scripts/check-android-contracts.mjs` parses the TypeScript interfaces in
`src/core/contracts/chat.ts`, `src/core/contracts/plan.ts`, and
`src/core/settings.ts`, and compares their fields against the Kotlin data
classes in `android/app/src/main/java/learnharness/contracts/`.

```sh
node scripts/check-android-contracts.mjs
```

Exit 0 means the shapes match. Exit 1 names every missing or extra field
with its class, for example `MISSING FIELD ChatSummary.folderId`. Fix the
named Kotlin class, then run the Android unit tests. Deliberate divergences
live in the script's allowlists with reasons attached, so a new entry there
is a reviewable decision, not silent drift.

Run this after every upstream pull that touches those files, and in CI on
the Android branches.

## 2. The golden fixtures

`tests/fixtures/golden-data/` holds saved records in the on-disk formats.
The Android unit tests (`ContractProjectionTest`) project the same fixtures
through the Kotlin contracts. When upstream changes a stored shape, update
the fixture on the web side first, then let the Android test failure point
at the Kotlin projection that needs the same change.

## 3. The port seam

On device, storage sits behind the same port interfaces the web server
uses (`src/core/ports.ts`, mirrored in the Android persistence layer). A
web feature that only changes server internals behind those ports needs no
Android change. A feature that changes a port, a contract, or a fixture
shows up in lever 1 or 2. Everything else is new Android work sequenced in
`docs/android-port-plan.md`.

## Branch layout

Android work stacks on branches named `android/*` in the fork. Upstream
`main` merges into the bottom of the stack first, then the drift detector
runs, then each stacked branch rebases or merges in order. Never merge
upstream straight into a feature branch without running lever 1.
