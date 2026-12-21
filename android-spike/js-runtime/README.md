# PR-0 slice A spike: JavaScript runtime on Android

Status: structure only. Not runnable on the machine that authored it (no JDK, no emulator, no device). See `docs/android-pr0-js-runtime.md` for the findings and recommendation.

Base: `0f4252e283bce5b37b1f91fe8e6f505287e307d5`.

## What this is

The structural half of the PR-0 runtime spike: a fixed scenario, recorded-shape provider fixtures, the host contract each runtime prototype must implement, a measurement protocol tied to the plan's pass/fail boxes, per-candidate notes, and a results template.

The paper half lives in `docs/android-pr0-js-runtime.md`.

## What this is not

- Not an Android project. There is deliberately no Gradle skeleton in this slice: without a JDK it could not be compiled, and an unbuildable project is worse than a clear contract. The device prototype creates the throwaway Android project and implements `harness/host-api.d.ts` against one candidate.
- Not a runner. Nothing here executes the real agent code.
- Not the PR-0 decision record. The path 1 versus path 2 decision lands in `docs/android-port-plan.md` after the device prototype.

## Layout

```text
android-spike/js-runtime/
├── README.md                     this file
├── scenario/
│   ├── README.md                 the fixed scenario and its checkpoints
│   ├── scenario.json             machine-readable form
│   └── fixtures/
│       ├── README.md             fixture provenance and limits
│       └── openai-stream.sse     synthetic OpenAI-compatible stream with one tool call
├── harness/
│   ├── host-api.d.ts             the bridge contract every prototype must implement
│   └── measurement-protocol.md   probes, baselines, thresholds, recording rules
├── candidates/
│   ├── nodejs-mobile.md
│   ├── quickjs.md
│   ├── j2v8-v8.md
│   ├── hermes.md
│   └── webview-v8.md
└── results/
    └── TEMPLATE.md               fill one copy per candidate on a device
```

## How to use it on a device-capable machine

1. Read the memo's recommendation first.
2. Pick a candidate (the memo recommends nodejs-mobile only, if path 1 is pursued).
3. Create a throwaway Android app that implements `harness/host-api.d.ts`.
4. Bundle the agent code for the chosen runtime and run the scenario in `scenario/`.
5. Copy `results/TEMPLATE.md` to `results/<candidate>.md` and fill every field with a measured value or an explicit failure.
6. Feed the result back into PR-0's decision record.

## Scope

API-backed providers only. CLI providers, OAuth, plugins and dictation are out of scope, matching `docs/android-port-plan.md`.
