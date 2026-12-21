# Results: `<candidate>` on `<device>`

Status: TEMPLATE. Copy to `results/<candidate>.md` and fill on a device. Delete no rows: a failed or skipped row stays with its reason.

## Run identity

| Field | Value |
| --- | --- |
| Candidate | `nodejs-mobile` / `quickjs` / `hermes` / `j2v8` / `webview` |
| Runtime artifact and version | TODO |
| Node or ECMAScript version | TODO |
| Device model | TODO |
| Android version | TODO |
| ABI | arm64-v8a |
| Repo SHA | TODO |
| Date | TODO |
| Web baseline measured first? | yes / no |

## Size

| Field | Value |
| --- | --- |
| M1 APK size delta (bytes) | TODO |
| Uncompressed native libs (bytes) | TODO |
| M9 16 KB alignment | TODO: pass / fail |

## Scenario checkpoints

| ID | Checkpoint | Result | Evidence |
| --- | --- | --- | --- |
| C1 | Reply streamed (>=2 deltas) | TODO | |
| C2 | Tool call parsed | TODO | |
| C3 | Tool result round-trips | TODO | |
| C4 | Record persisted (v2) | TODO | |
| C5 | Survives process death | TODO | |
| C6 | Reattach after backgrounding | TODO | |

## Timings

| ID | Probe | Run 1 | Run 2 | Run 3 | Run 4 | Run 5 | Median |
| --- | --- | --- | --- | --- | --- | --- | --- |
| M2 | Cold start to JS ready (ms) | | | | | | |
| M3 | Time to first token (ms) | | | | | | |
| M4 | Full stream time (ms) | | | | | | |
| M5 | Tool-call round trip (ms) | | | | | | |
| M6 | Persist and read back (ms) | | | | | | |
| M7 | Deltas lost on reattach | | | | | | |
| M8 | RSS after 5 turns (MB) | | | | | | |

## Web baseline (same network, same provider/model)

| Probe | Value |
| --- | --- |
| Time to first token (ms) | TODO |
| Full stream time (ms) | TODO |

## Verdict

- Meets PR-0 first-token budget (<= web + 2 s): TODO
- Meets PR-1 size budget (<= 50 MB scaffold): TODO
- Notes: TODO
