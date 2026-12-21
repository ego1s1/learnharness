# Measurement protocol

One run = one candidate on one device. Record every field in `results/<candidate>.md`. Never copy a number from this document into a result.

## Probes

| ID | Probe | How it is taken | Unit |
| --- | --- | --- | --- |
| M1 | APK size delta | `assembleDebug` arm64-v8a only; compare with the PR-1 scaffold APK; also record the uncompressed native-lib bytes | bytes |
| M2 | Cold start to JS ready | Process start to the `runtime-ready` log marker, 5 runs, median | ms |
| M3 | Time to first token | Provider request start to first text delta, 5 runs, median | ms |
| M4 | Full stream time | Request start to stream end | ms |
| M5 | Tool-call round trip | Tool-call delta complete to tool result back in context | ms |
| M6 | Persist and read back | `writeChat` start to `readChat` byte-equal | ms |
| M7 | Reattach | Deltas before backgrounding + deltas after reattach vs total expected; record any loss | count |
| M8 | Memory | RSS after five turns | MB |
| M9 | 16 KB alignment | `zipalign -c -P 16 -v 4 app.apk` and `llvm-readelf -l lib/<abi>/*.so` | pass/fail |
| M10 | Thermal/battery note | Qualitative after a 10-minute run, plus battery delta | note |

## Baselines

- First-token baseline: the trunk web client (`npm run dev` on this repo) against the same provider and model, same network, same prompt. Measure it first, on the same day.
- Size baseline: the PR-1 scaffold APK, recorded when PR-1 lands. Until then, record the PR-1 placeholder as "no baseline".
- Startup baseline: none exists for Android. The web baseline is the only comparison.

## Pass/fail mapping

From `docs/android-port-plan.md`:

- PR-0 perf: chosen path no more than 2 s slower to first token than the web baseline.
- PR-1 perf: empty debug APK at or below 50 MB.
- PR-4 perf: on-device first token no more than 1 s slower than the trunk web client.

Record the number that decides each box next to the box, in the PR that owns it.

## Recording rules

- A field is either a measured number, a `FAIL`, or `NOT RUN` with a reason. No estimate goes in a result file.
- Record device model, Android version, ABI, runtime artifact and version, and git SHA on every result.
- One result file per candidate. Keep failed runs in the file; do not delete them.
- Logs that back a number go to a sibling `<candidate>-logs/` directory, not inline.
