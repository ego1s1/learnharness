# Fixed scenario

PR-0 fixes one scenario so both runtime paths are measured against the same work:

> one user message, one streamed provider reply, one tool call, and one persisted chat record.

This directory defines that scenario for the JS-runtime slice. It is a specification, not a runner.

## Steps

1. **Send.** The user message `Explain the chain rule with one example.` enters the agent loop.
2. **Stream.** The provider reply comes from a recorded fixture (`fixtures/openai-stream.sse`) through the runtime's fetch/stream path. The reply must arrive as incremental text deltas, not one final blob.
3. **Tool call.** The streamed reply contains one tool call: `list_sessions` with arguments `{}`. It is a real tool name from `src/agent/tools/graph.ts:47`. The harness resolves it with a fixture result and feeds it back into the loop.
4. **Persist.** The turn produces a `ChatRecord` (version 2, `src/core/contracts/chat.ts:24-57`). The record is written through the host store, the process is force-stopped, and the record is read back and compared.

## Checkpoints

| ID | Checkpoint | Pass condition |
| --- | --- | --- |
| C1 | Reply streamed | At least two text deltas observed before completion |
| C2 | Tool call parsed | Name `list_sessions`, arguments `{}`, one call id |
| C3 | Tool result round-trips | The fixture result reaches the next model request context |
| C4 | Record persisted | `ChatRecord.version === 2` with id, title, timestamps, messages, turns |
| C5 | Survives process death | After force-stop and relaunch, the read-back record is byte-identical to the written one |
| C6 | Reattach | A stream interrupted by backgrounding can be reattached without losing deltas |

## Out of scope

- Real network access (allowed as an optional live variant, never required for the unit run).
- OAuth or subscription providers.
- CLI providers, plugins, images, dictation.
- Rendering. This scenario is headless.
