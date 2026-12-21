# Candidate: Hermes

Status: evaluated on paper. No device run.

## Snapshot

| Field | Value |
| --- | --- |
| Project | `facebook/hermes` |
| Engine | Bytecode-oriented JS engine built for React Native |
| License | MIT **[documented]** |
| ABIs | arm64-v8a through the NDK build |
| Activity | Maintained by Meta for React Native |
| Payload | ~3-5 MB per ABI **[guess]** |
| Intl | Only when enabled, and only on Apple/Android platforms **[documented]** |

## What the engine provides

Good startup and low memory for React Native apps, ES2015+ features, async/await, generators. It is designed to be driven by React Native's runtime, not by an arbitrary host.

## What it does not provide

No fetch, streams, crypto, timers, fs or Node builtins. There is no "Hermes AAR" for general embedding; a host builds it from source against the NDK and uses its C API. A third-party engineering note reports no standalone shipping story.

## What a prototype would have to add

The same Kotlin host layer as QuickJS, plus building Hermes from source for Android and wiring its C API through JNI. That is more work than QuickJS for no benefit in this scenario.

## Verdict

Rejected for the agent core. It is a React Native engine; this app is not React Native.
