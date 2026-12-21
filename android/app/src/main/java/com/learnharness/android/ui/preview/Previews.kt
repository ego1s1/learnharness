package com.learnharness.android.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.learnharness.android.ui.model.ChatError
import com.learnharness.android.ui.model.ComposerState
import com.learnharness.android.ui.model.SessionKindFilter
import com.learnharness.android.ui.model.StreamingState
import com.learnharness.android.ui.screens.ChatScreen
import com.learnharness.android.ui.screens.SessionListScreen
import com.learnharness.android.ui.theme.LearnharnessTheme

/**
 * Design previews for the two screens: the same states the integration will
 * feed them, rendered inside the scaffold theme. Open in Android Studio's
 * preview pane; they need no emulator.
 */

@Preview(name = "Sessions", widthDp = 360, heightDp = 780, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun SessionListPreview() {
    LearnharnessTheme {
        SessionListScreen(
            state = sampleSessionListState(),
            onNewTeachingSession = {},
            onNewPracticeSession = {},
            onOpenSession = {},
            onQueryChange = {},
            onKindFilterChange = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "Sessions - filtered", widthDp = 360, heightDp = 780, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun SessionListFilteredPreview() {
    LearnharnessTheme {
        SessionListScreen(
            state = sampleSessionListState().copy(
                query = "topology",
                kindFilter = SessionKindFilter.TEACHING,
            ),
            onNewTeachingSession = {},
            onNewPracticeSession = {},
            onOpenSession = {},
            onQueryChange = {},
            onKindFilterChange = {},
            onOpenSettings = {},
        )
    }
}

@Preview(name = "Chat - streaming", widthDp = 360, heightDp = 780, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun ChatStreamingPreview() {
    LearnharnessTheme {
        ChatScreen(
            state = sampleChatState(),
            onBack = {},
            onRetry = {},
            onComposerValueChange = {},
            onSend = {},
            onStop = {},
            onAttach = {},
            onRemoveAttachment = {},
        )
    }
}

@Preview(name = "Chat - error", widthDp = 360, heightDp = 780, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun ChatErrorPreview() {
    LearnharnessTheme {
        ChatScreen(
            state = sampleChatState(
                streaming = null,
                error = ChatError("Something went wrong: the connection dropped mid-turn.", retryable = true),
                composer = ComposerState(value = "Try again when you're ready."),
            ),
            onBack = {},
            onRetry = {},
            onComposerValueChange = {},
            onSend = {},
            onStop = {},
            onAttach = {},
            onRemoveAttachment = {},
        )
    }
}

@Preview(name = "Chat - empty", widthDp = 360, heightDp = 780, showBackground = true, backgroundColor = 0xFF141414)
@Composable
private fun ChatEmptyPreview() {
    LearnharnessTheme {
        ChatScreen(
            state = sampleChatState().copy(
                title = "",
                phase = com.learnharness.android.ui.model.SessionPhase.PROBE,
                rows = emptyList(),
                streaming = StreamingState(compacting = true),
            ),
            onBack = {},
            onRetry = {},
            onComposerValueChange = {},
            onSend = {},
            onStop = {},
            onAttach = {},
            onRemoveAttachment = {},
        )
    }
}
