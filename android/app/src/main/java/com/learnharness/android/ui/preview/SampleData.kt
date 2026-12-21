package com.learnharness.android.ui.preview

import com.learnharness.android.ui.model.AssistantBlock
import com.learnharness.android.ui.model.ChatError
import com.learnharness.android.ui.model.ChatScreenState
import com.learnharness.android.ui.model.ComposerState
import com.learnharness.android.ui.model.MarkerKind
import com.learnharness.android.ui.model.SessionKind
import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.SessionListItem
import com.learnharness.android.ui.model.SessionListState
import com.learnharness.android.ui.model.SessionPhase
import com.learnharness.android.ui.model.StreamingState
import com.learnharness.android.ui.model.TranscriptRow
import java.time.Instant

/**
 * Fixture states for the `@Preview`s (and a shape reference for adapters).
 * Timestamps are relative to the preview clock so the meta lines always read
 * naturally.
 */

fun sampleSessionListState(nowMillis: Long = System.currentTimeMillis()): SessionListState {
    fun ago(minutes: Long) = Instant.ofEpochMilli(nowMillis - minutes * 60_000).toString()
    return SessionListState(
        kindFilter = SessionKindFilter.ALL,
        activeSessionId = "chat-topology",
        sessions = listOf(
            SessionListItem(
                id = "chat-topology",
                title = "Point-set topology: open covers",
                updatedAt = ago(2),
                phase = SessionPhase.TEACH,
                messageCount = 18,
                busy = true,
            ),
            SessionListItem(
                id = "chat-eigen",
                title = "Eigenvalues by hand",
                updatedAt = ago(64),
                kind = SessionKind.PRACTICE,
                phase = SessionPhase.TEACH,
                messageCount = 9,
                pendingProblem = true,
            ),
            SessionListItem(
                id = "chat-compact",
                title = "Why compactness matters",
                updatedAt = ago(190),
                phase = SessionPhase.PLAN,
                messageCount = 23,
                pendingQuestion = true,
            ),
            SessionListItem(
                id = "chat-spivak",
                title = "Reading: Spivak ch. 2",
                updatedAt = ago(60 * 26),
                messageCount = 12,
            ),
            SessionListItem(
                id = "chat-linear",
                title = "Linear maps drill",
                updatedAt = ago(60 * 24 * 9),
                kind = SessionKind.PRACTICE,
                messageCount = 31,
            ),
        ),
    )
}

fun sampleChatState(
    streaming: StreamingState? = StreamingState(),
    error: ChatError? = null,
    composer: ComposerState = ComposerState(busy = streaming != null),
): ChatScreenState = ChatScreenState(
    title = "Point-set topology: open covers",
    phase = SessionPhase.TEACH,
    streaming = streaming,
    error = error,
    composer = composer,
    rows = listOf(
        TranscriptRow.User(
            id = "m1",
            text = "What is an open cover, exactly?",
        ),
        TranscriptRow.Assistant(
            id = "m2",
            blocks = listOf(
                AssistantBlock.Thinking(
                    text = "The learner wants the definition first. Keep it concrete, then connect it to compactness only if they ask.",
                ),
                AssistantBlock.Text(
                    "An open cover of a space X is a family of open sets whose union is all of X. " +
                        "Every point of X sits inside at least one member of the family.",
                ),
            ),
        ),
        TranscriptRow.ToolResult(
            id = "m3",
            toolName = "read",
            headline = "notes/topology.md",
            input = "{\n  \"path\": \"notes/topology.md\"\n}",
            output = "# Compactness\n\nA space is compact when every open cover has a finite subcover.\n",
        ),
        TranscriptRow.Marker(
            id = "m4",
            kind = MarkerKind.PHASE_TEACH,
        ),
        TranscriptRow.Assistant(
            id = "m5",
            streaming = streaming != null,
            blocks = listOf(
                AssistantBlock.Text(
                    "A subcover keeps only some of those sets and still covers X. Compactness is exactly the promise " +
                        "that no matter which open cover you are handed, a finite subcover hides inside it.",
                ),
            ),
        ),
    ),
)
