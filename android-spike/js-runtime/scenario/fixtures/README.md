# Fixtures

`openai-stream.sse` is **synthetic**. It was written by hand to match the OpenAI-compatible chat-completions streaming shape. It was not captured from a real provider, and it contains no real model output.

Why a wire-format fixture instead of a pi-ai internal event fixture: the internal `AssistantMessageEvent` shapes belong to `@earendil-works/pi-ai`, which is not installed in this checkout and cannot be inspected at this base SHA. The provider wire format is stable, public and sufficient to drive the fetch/stream path end to end. The prototype adapter converts wire chunks through pi-ai exactly as production does.

The tool call uses `list_sessions`, a real tool name from `src/agent/tools/graph.ts:47`, with empty arguments.

Rules for replacing or extending fixtures:

- Keep them small and deterministic.
- Mark any real capture with its provider, model, date and redactions.
- Never commit API keys or account identifiers.
