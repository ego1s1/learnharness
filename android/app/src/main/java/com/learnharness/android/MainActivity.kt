package com.learnharness.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.learnharness.android.ui.preview.sampleChatState
import com.learnharness.android.ui.preview.sampleSessionListState
import com.learnharness.android.ui.screens.ChatScreen
import com.learnharness.android.ui.screens.SessionListScreen
import com.learnharness.android.ui.theme.LearnharnessTheme

// Temporary host: sample states until the session layer lands (PR-5 wiring).
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LearnharnessTheme {
                var openChatId by remember { mutableStateOf<String?>(null) }
                var sessionList by remember { mutableStateOf(sampleSessionListState()) }
                var chat by remember { mutableStateOf(sampleChatState()) }
                if (openChatId == null) {
                    SessionListScreen(
                        state = sessionList,
                        onNewTeachingSession = { openChatId = "new-teach" },
                        onNewPracticeSession = { openChatId = "new-practice" },
                        onOpenSession = { openChatId = it },
                        onQueryChange = { sessionList = sessionList.copy(query = it) },
                        onKindFilterChange = { sessionList = sessionList.copy(kindFilter = it) },
                        onOpenSettings = {},
                    )
                } else {
                    ChatScreen(
                        state = chat,
                        onBack = { openChatId = null },
                        onRetry = {},
                        onComposerValueChange = {
                            chat = chat.copy(composer = chat.composer.copy(value = it))
                        },
                        onSend = { chat = chat.copy(streaming = null) },
                        onStop = { chat = chat.copy(streaming = null) },
                        onAttach = {},
                        onRemoveAttachment = {},
                    )
                }
            }
        }
    }
}
