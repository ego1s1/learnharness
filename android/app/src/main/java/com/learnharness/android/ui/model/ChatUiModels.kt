package com.learnharness.android.ui.model

/**
 * The chat screen's snapshot: the header, the projected transcript, the live
 * working cue, the turn error, and the composer. `components/chat.tsx` is the
 * desktop source; `src/core/events.ts` says when the integration refreshes
 * each field (see the README's event table).
 *
 * Plain data plus callbacks: no ViewModel, no Compose types.
 */

/**
 * The live working cue at the transcript tail
 * (`TranscriptWorkingNote` + `PendingTurnIndicator`).
 */
data class StreamingState(
    /** Context compaction holds the model gate. */
    val compacting: Boolean = false,
    /** The turn is in a check phase (`evaluating`), not just thinking. */
    val evaluating: Boolean = false,
) {
    /** The uppercase label the shimmer animates. */
    val label: String
        get() = when {
            compacting -> "Compacting context"
            evaluating -> "Evaluating"
            else -> "Thinking"
        }
}

/** A failed turn or session read, as the red transcript row renders it. */
data class ChatError(
    /** Display text, already phrased (the desktop prefixes "Something went wrong: "). */
    val message: String,
    /** The turn can be retried; renders the Retry affordance. */
    val retryable: Boolean = false,
)

data class ChatScreenState(
    /** Empty on a new-session draft: the top bar renders no title then. */
    val title: String = "",
    val kind: SessionKind = SessionKind.TEACH,
    val phase: SessionPhase = SessionPhase.PROBE,
    val rows: List<TranscriptRow> = emptyList(),
    /** Null when idle. */
    val streaming: StreamingState? = null,
    val error: ChatError? = null,
    val composer: ComposerState = ComposerState(),
    /** The last refused attachment, already phrased for the composer strip
     *  (`AttachmentRefusal.message`); null when nothing was refused. */
    val attachmentError: String? = null,
)
