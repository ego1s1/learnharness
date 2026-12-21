# Candidate: WebView (V8)

Status: evaluated on paper. No device run.

## Snapshot

| Field | Value |
| --- | --- |
| Project | Android System WebView (Chromium) |
| Engine | V8 plus the full browser platform |
| License | System component, not shipped in the APK |
| ABIs | All device ABIs |
| Payload | ~0 MB in the APK |
| Activity | Updated with the OS and Play |

## What it provides

Browser `fetch`, `ReadableStream`, `TextEncoder`, `AbortController`, `crypto.subtle` in secure contexts, workers, `Intl`. Zero packaging cost.

## What it does not provide

No `node:fs`, `node:path`, `process.env`, `node:crypto` module, no `require`, no worker threads, no long-running background execution guarantees. JS runs on the UI thread unless dispatched to a worker, and the WebView lifecycle is tied to the Activity.

## Fit

It is already the natural host for plugin *frontends* at PR-9, which mount into raw `HTMLElement`s (`src/core/plugins.ts:212` and siblings). For the agent core it would still need a Node shim layer, and it adds browser security-model constraints to a background agent.

## Verdict

Rejected for the agent core. It is the PR-9 plugin frontend host, not a runtime for pi-ai.
