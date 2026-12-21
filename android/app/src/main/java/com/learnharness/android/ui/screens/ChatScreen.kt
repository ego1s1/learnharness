package com.learnharness.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.DictationBar
import com.learnharness.android.ui.components.PracticeDock
import com.learnharness.android.ui.components.QuestionDock
import com.learnharness.android.ui.components.ChatComposer
import com.learnharness.android.ui.components.ErrorRow
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.components.StreamingRow
import com.learnharness.android.ui.components.TranscriptRowView
import com.learnharness.android.ui.components.TranscriptSeamView
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhTracking
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import com.learnharness.android.ui.model.ChatError
import com.learnharness.android.ui.model.ChatScreenState
import com.learnharness.android.ui.model.SeamEntry
import com.learnharness.android.ui.model.SessionPhase
import com.learnharness.android.ui.model.StreamingState
import com.learnharness.android.ui.model.TranscriptEntryKind
import com.learnharness.android.ui.model.TranscriptRow
import com.learnharness.android.ui.model.transcriptSeams

/**
 * The single-column chat, the phone sibling of `components/chat.tsx` with the
 * desktop's top bar (`top-bar.tsx`), transcript flow (`transcript-flow.tsx`),
 * row renderers (`transcript-entry.tsx`, `ai-elements/message.tsx`) and dock
 * composer (`composer.tsx`).
 *
 * Dropped on purpose (the PR-5 design rules): the right panel, floating
 * windows, hover toolbars, the selection toolbar, side threads, plan panel,
 * question dock, dictation, and the keyboard registry. The remaining loop is
 * list -> open -> send -> stream -> retry.
 *
 * The screen owns no state. [state] is a snapshot, every interaction is a
 * callback, and the transcript's seams are computed with the same rhythm the
 * desktop flow uses.
 */
@Composable
fun ChatScreen(
    state: ChatScreenState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onComposerValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onOpenModelPicker: () -> Unit = {},
    onAnswerQuestion: (String) -> Unit = {},
    onSubmitThinking: (String) -> Unit = {},
    onNextProblem: () -> Unit = {},
    dictationStatus: dev.learnharness.android.session.DictationStatus = dev.learnharness.android.session.DictationStatus.Idle,
    dictationTranscript: String = "",
    onDictateStart: () -> Unit = {},
    onDictateStop: () -> Unit = {},
    onDictateRetry: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    val items = remember(state.rows, state.streaming, state.error) { chatItems(state) }
    // Seams depend only on the entry sequence, not the streaming text: keying
    // the pass on the projected kinds keeps it off the per-token path.
    val seamEntries = remember(items) {
        items.map { SeamEntry(kind = it.kind, provisional = it.provisional) }
    }
    val seams = remember(seamEntries) { transcriptSeams(seamEntries) }
    val listState = rememberLazyListState()

    // Follow the tail: jump to the newest content whenever it changes. A
    // touch drag in progress is never interrupted. (The desktop's finer
    // at-tail suppression belongs to the integration; see the README.)
    LaunchedEffect(items.size, state.rows.lastOrNull(), state.streaming, state.error) {
        if (items.isNotEmpty() && !listState.isScrollInProgress) {
            listState.scrollToItem(items.lastIndex)
            listState.scrollBy(100_000f)
        }
    }

    Box(modifier.fillMaxSize().background(palette.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            LhTopBar(
                onBack = onBack,
                title = state.title,
                trailing = {
                    if (state.title.isNotBlank()) {
                        PhaseChip(state.phase)
                        ModelButton(onClick = onOpenModelPicker)
                    }
                },
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (items.isEmpty()) {
                    EmptyTranscript()
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = LhSpacing.x4,
                            end = LhSpacing.x4,
                            top = LhSpacing.x3,
                            bottom = LhSpacing.x3,
                        ),
                    ) {
                        itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                            Column(Modifier.fillMaxWidth()) {
                                TranscriptSeamView(seam = seams[index])
                                when (item) {
                                    is ChatItem.Message -> TranscriptRowView(item.row)
                                    is ChatItem.Stream -> StreamingRow(item.state)
                                    is ChatItem.Failure -> ErrorRow(item.error, onRetry = onRetry)
                                }
                            }
                        }
                    }
                }
            }
            val pending = remember(state.rows) {
                dev.learnharness.android.session.pendingQuestionIn(state.rows)
            }
            val practiceTail = remember(state.rows, state.kind) {
                dev.learnharness.android.session.practiceTail(state.rows, state.kind)
            }
            // One stack, one gap: the question blocks the turn, practice is the
            // active task, and dictation is a composer mode, so it sits closest
            // to the field. A dock appearing shrinks the transcript, never the
            // composer, which stays anchored above the IME.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = LhSpacing.x4),
                verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
            ) {
                if (pending != null) {
                    QuestionDock(
                        question = pending,
                        streaming = state.streaming != null,
                        onAnswer = onAnswerQuestion,
                    )
                }
                if (practiceTail.pending != null || practiceTail.concluded != null) {
                    PracticeDock(
                        tail = practiceTail,
                        streaming = state.streaming != null,
                        onSubmitThinking = onSubmitThinking,
                        onNextProblem = onNextProblem,
                    )
                }
                if (dictationStatus != dev.learnharness.android.session.DictationStatus.Idle) {
                    DictationBar(
                        status = dictationStatus,
                        transcript = dictationTranscript,
                        onStart = onDictateStart,
                        onStop = onDictateStop,
                        onRetry = onDictateRetry,
                    )
                }
                if (state.attachmentError != null) {
                    LhText(
                        text = state.attachmentError,
                        modifier = Modifier.padding(vertical = LhSpacing.x1),
                        style = uiStyle(LhType.sm, palette.error),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(
                        start = LhSpacing.x4,
                        end = LhSpacing.x4,
                        top = LhSpacing.x2,
                        bottom = LhSpacing.x3,
                    ),
            ) {
                ChatComposer(
                    state = state.composer,
                    onValueChange = onComposerValueChange,
                    onSend = onSend,
                    onStop = onStop,
                    onAttach = onAttach,
                    onRemoveAttachment = onRemoveAttachment,
                    onDictate = if (dictationStatus == dev.learnharness.android.session.DictationStatus.Idle) onDictateStart else null,
                )
            }
        }
    }
}

/** The header's phase tag: flat, quiet, decoration (`PhaseChip`). */
@Composable
private fun PhaseChip(phase: SessionPhase) {
    val palette = lhPalette()
    LhText(
        text = phase.label.uppercase(),
        style = uiStyle(
            LhType.xs,
            palette.mutedForeground,
            letterSpacing = LhTracking.wide,
        ),
        maxLines = 1,
    )
}

/** `ConversationEmptyState` for a session with nothing in it yet. */
@Composable
private fun EmptyTranscript() {
    val palette = lhPalette()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(LhSpacing.x8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(LhSpacing.x3),
        ) {
            LhText(
                text = "New session",
                style = uiStyle(LhType.sm, palette.foreground),
            )
            LhText(
                text = "The teacher will open by probing what you already know.",
                style = uiStyle(LhType.sm, palette.mutedForeground),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * One drawable unit of the transcript: a projected message, the live working
 * cue, or the turn error. The seam pass needs only the flow kind and whether
 * the entry is provisional.
 */
private sealed interface ChatItem {
    val key: String
    val kind: TranscriptEntryKind
    val provisional: Boolean

    data class Message(val row: TranscriptRow) : ChatItem {
        override val key: String get() = row.id
        override val kind: TranscriptEntryKind get() = row.entryKind
        override val provisional: Boolean get() = false
    }

    data class Stream(val state: StreamingState) : ChatItem {
        override val key: String get() = "stream"
        override val kind: TranscriptEntryKind get() = TranscriptEntryKind.WORK
        override val provisional: Boolean get() = true
    }

    data class Failure(val error: ChatError) : ChatItem {
        override val key: String get() = "error"
        override val kind: TranscriptEntryKind get() = TranscriptEntryKind.BLOCK
        override val provisional: Boolean get() = false
    }
}

private fun chatItems(state: ChatScreenState): List<ChatItem> = buildList {
    state.rows.forEach { add(ChatItem.Message(it)) }
    state.streaming?.let { add(ChatItem.Stream(it)) }
    state.error?.let { add(ChatItem.Failure(it)) }
}


@Composable
private fun ModelButton(onClick: () -> Unit) {
    val palette = lhPalette()
    LhPressable(
        onClick = onClick,
        modifier = Modifier.padding(start = LhSpacing.x2),
        shape = RoundedCornerShape(percent = 50),
        pressedColor = palette.accent,
    ) {
        Box(
            Modifier.height(48.dp).padding(horizontal = LhSpacing.x3),
            contentAlignment = Alignment.Center,
        ) {
            LhText(
                text = "Model",
                style = uiStyle(LhType.sm, palette.mutedForeground),
                maxLines = 1,
            )
        }
    }
}
