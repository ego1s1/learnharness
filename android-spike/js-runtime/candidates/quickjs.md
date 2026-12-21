# Candidate: QuickJS / QuickJS-NG

Status: evaluated on paper. No device run.

## Snapshot

| Field | Value |
| --- | --- |
| Engine | QuickJS-NG (maintained fork) |
| License | MIT **[documented from the repository]** |
| Activity | GitHub push on 2026-12-21, ~4.3k stars **[documented]** |
| Version seen | QuickJS-NG 0.15.0, released 2026-05-21 **[documented]** |
| ABIs | arm64-v8a through Android AAR bindings such as `OpenQuickJS/quickjs-android` **[documented]** |
| Payload | ~1-2 MB per ABI **[guess]** |
| 16 KB pages | One popular binding has a filed alignment issue; verify the chosen AAR **[documented]** |

## What the engine provides

ECMAScript with promises, async/await, ES modules through a host module loader. No JIT: it is an interpreter.

## What it does not provide

No `fetch`, no WebCrypto, no `ReadableStream`, no timers, no `node:*` builtins, no fs. These are host-provided by design; hosts such as nginx's njs add WebCrypto, and quickjs-wasi exposes an optional fetch adapter. The agent code would need all of them plus `node:fs`, `node:path`, `node:crypto` and `process.env` shims.

## What a prototype would have to add

- A Kotlin fetch bridge with streaming response bodies and AbortController.
- `TextEncoder`/`TextDecoder`, timers, URL, `structuredClone`.
- Crypto bridge: randomUUID, random bytes, SHA-256, HMAC.
- Node builtin shims for the imports the agent graph actually pulls.
- An SSE parser and async-iterable plumbing on top of the bridge.

That is a Node compatibility layer, and it would have to be maintained forever.

## Where it is the right tool

PR-9 plugin backends: a small sandbox where no fs, no network and no Node APIs are available unless the host grants them. That is exactly QuickJS's design point.

## Verdict

Rejected for the agent core. Retained as the leading candidate for the PR-9 plugin-backend gate.
