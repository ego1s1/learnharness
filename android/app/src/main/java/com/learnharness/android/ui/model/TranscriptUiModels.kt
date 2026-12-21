package com.learnharness.android.ui.model

import learnharness.contracts.ImageSnapshot

/**
 * Transcript rows, one per desktop transcript entry family:
 * `components/transcript-flow.tsx` ([TranscriptEntryKind]) and the
 * `LhMessage` union in the PR-2 contracts (`learnharness.contracts`:
 * `LhUserMessage`, `LhAssistantMessage`, `LhToolResultMessage`,
 * `LhMarkerMessage`).
 *
 * The adapter in the integration maps a projected message to one row; this
 * file stays plain Kotlin so seams and filtering can be tested without a UI.
 */

/**
 * The desktop flow kinds (`TranscriptEntryKind` minus the action-only
 * "anchor" / "attached" entries, which have no phone equivalent).
 */
enum class TranscriptEntryKind {
    /** Tutor prose: the assistant's text blocks. */
    PROSE,

    /** Quiet working cues: reasoning, compaction notes. */
    WORK,

    /** Cards and tool traces. */
    BLOCK,

    /** The learner's own message. */
    LEARNER,

    /** A named seam: phase changes and compaction cuts. */
    CUT,
}

/** One assistant content block the phone can draw. */
sealed interface AssistantBlock {
    /** Provider markdown, drawn as plain prose on the phone. */
    data class Text(val text: String) : AssistantBlock

    /** A reasoning segment; collapsed behind a disclosure like `Reasoning`. */
    data class Thinking(val text: String, val streaming: Boolean = false) : AssistantBlock
}

/** Marker presentations: the desktop's three marker shapes. */
enum class MarkerPresentation {
    /** Dotted rules + centered chip (`TranscriptCut`). */
    CUT,

    /** Centered quiet note (`TranscriptNote`). */
    NOTE,

    /** Centered arrow line ("Next problem"). */
    NEXT,
}

/**
 * The marker kinds the phone draws, keyed by the `customType` wire values in
 * the PR-2 contract (`MarkerType`) plus the phase seams, which the desktop
 * projects from history (`components/phase-divider.tsx`) rather than from a
 * marker message.
 */
enum class MarkerKind(val defaultLabel: String, val presentation: MarkerPresentation) {
    PHASE_PLAN("Planning", MarkerPresentation.CUT),
    PHASE_TEACH("Teaching", MarkerPresentation.CUT),
    COMPACTION_MOMENT("Context compacted", MarkerPresentation.NOTE),
    COMPACTION_CUT("History compacted", MarkerPresentation.CUT),
    PRACTICE_NEXT("Next problem", MarkerPresentation.NEXT),
    GRAPH_CONTEXT("Graph context", MarkerPresentation.NOTE),
    STEER("Steered", MarkerPresentation.NOTE),
    ABORT("Stopped", MarkerPresentation.NOTE),
    OTHER("", MarkerPresentation.NOTE);

    companion object {
        /**
         * `LhMarkerMessage.customType` -> marker. `display = false` markers
         * are dropped by the adapter; `plan-block`, `practice-thinking`,
         * side questions and plugin submissions are richer cards owned by
         * later slices, so they map to [OTHER] here.
         */
        fun fromCustomType(customType: String): MarkerKind = when (customType) {
            "probe-handoff" -> PHASE_PLAN
            "compaction" -> COMPACTION_CUT
            "practice-next" -> PRACTICE_NEXT
            "graph-context" -> GRAPH_CONTEXT
            "subagent-steer" -> STEER
            "subagent-abort" -> ABORT
            else -> OTHER
        }
    }
}

/** A transcript row the phone draws. [id] is the record message id. */
sealed interface TranscriptRow {
    val id: String

    /** The flow kind, for seam spacing. */
    val entryKind: TranscriptEntryKind

    /**
     * `LhUserMessage` (`LhUserContent` text) as the desktop learner entry:
     * the bordered passage with the "You" label.
     */
    data class User(
        override val id: String,
        val text: String,
        /** Images the record declares, drawn as a count when none can be shown. */
        val imageCount: Int = 0,
        /** Drawable snapshots when the record carries image data; empty when it
         *  only declares images (the count line still shows). */
        val images: List<ImageSnapshot> = emptyList(),
    ) : TranscriptRow {
        override val entryKind: TranscriptEntryKind = TranscriptEntryKind.LEARNER
    }

    /**
     * `LhAssistantMessage`: prose and reasoning blocks. [streaming] is the
     * live tail (the row with the active markdown part).
     */
    data class Assistant(
        override val id: String,
        val blocks: List<AssistantBlock> = emptyList(),
        val streaming: Boolean = false,
    ) : TranscriptRow {
        override val entryKind: TranscriptEntryKind =
            if (blocks.any { it is AssistantBlock.Text }) TranscriptEntryKind.PROSE
            else TranscriptEntryKind.WORK
    }

    /**
     * `LhToolResultMessage` as the desktop tool trace
     * (`components/artifacts/tool-call-card.tsx`): one collapsed line, the
     * payloads on expand. Input/output arrive serialized by the adapter; the
     * domain keeps them opaque.
     */
    data class ToolResult(
        override val id: String,
        val toolName: String,
        /** The headline argument: path, pattern, session id. */
        val headline: String = "",
        val input: String? = null,
        val output: String? = null,
        val error: String? = null,
        val running: Boolean = false,
    ) : TranscriptRow {
        override val entryKind: TranscriptEntryKind = TranscriptEntryKind.BLOCK
    }

    /**
     * A seam or notice: phase changes, compaction, practice-next, and the
     * displayable marker messages (`LhMarkerMessage`).
     */
    data class Marker(
        override val id: String,
        val kind: MarkerKind,
        val label: String = kind.defaultLabel,
        /** Quiet suffix, e.g. the compaction token count. */
        val meta: String? = null,
    ) : TranscriptRow {
        override val entryKind: TranscriptEntryKind = when (kind.presentation) {
            MarkerPresentation.CUT -> TranscriptEntryKind.CUT
            MarkerPresentation.NOTE -> TranscriptEntryKind.WORK
            MarkerPresentation.NEXT -> TranscriptEntryKind.BLOCK
        }
    }
}

/** The seam a row draws above itself. */
enum class TranscriptSeam {
    /** No gap: a cut owns the whole seam. */
    NONE,

    /** Half a line (12dp): the same run continues. */
    HALF,

    /** One line (24dp): the entry kind changed. */
    FULL,

    /** The prose rule (72dp tall, one hairline): tutor prose ends. */
    RULE,
}

/** One entry in the flow, as the seam pass sees it. */
data class SeamEntry(val kind: TranscriptEntryKind, val provisional: Boolean = false)

/**
 * The seam before each entry, ported from `renderTranscriptFlow`:
 * a plain rule closes a run of tutor prose before the next lasting kind;
 * same-kind runs get half a line, kind changes a full line; a cut owns its
 * own seam and never gets extra space. Provisional entries (the live working
 * cue) do not commit a rule.
 */
fun transcriptSeams(entries: List<SeamEntry>): List<TranscriptSeam> {
    if (entries.isEmpty()) return emptyList()
    val committed = entries.filter { !it.provisional }.map { it.kind }
    var nextCommitted = 0
    var previous: TranscriptEntryKind? = null
    return entries.map { entry ->
        val seam = when {
            previous == null -> TranscriptSeam.NONE
            entry.kind == TranscriptEntryKind.CUT || previous == TranscriptEntryKind.CUT -> TranscriptSeam.NONE
            previous == TranscriptEntryKind.PROSE && nextCommitted < committed.size &&
                committed[nextCommitted] != TranscriptEntryKind.PROSE &&
                committed[nextCommitted] != TranscriptEntryKind.CUT -> TranscriptSeam.RULE
            entry.kind == previous -> TranscriptSeam.HALF
            else -> TranscriptSeam.FULL
        }
        previous = entry.kind
        if (!entry.provisional) nextCommitted++
        seam
    }
}
