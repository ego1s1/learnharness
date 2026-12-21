package com.learnharness.android

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.learnharness.android.ui.components.FloatingChrome
import com.learnharness.android.ui.screens.ChatScreen
import com.learnharness.android.ui.screens.SessionListScreen
import com.learnharness.android.ui.screens.GraphScreen
import com.learnharness.android.ui.screens.ModelPickerScreen
import com.learnharness.android.ui.screens.SettingsScreen
import com.learnharness.android.ui.theme.ColorSchemePreference
import com.learnharness.android.ui.theme.FontChoices
import com.learnharness.android.ui.theme.FontChoicesStore
import com.learnharness.android.ui.theme.LearnharnessColors
import com.learnharness.android.ui.theme.LearnharnessTheme
import com.learnharness.android.ui.theme.LearnharnessTypography
import com.learnharness.android.ui.theme.monetColors
import com.learnharness.android.ui.theme.systemMonetColors
import com.learnharness.android.ui.theme.wallpaperSeedColor
import dev.learnharness.android.persistence.KeystoreAuthStore
import dev.learnharness.android.persistence.LearnharnessDatabase
import dev.learnharness.android.persistence.RoomChatStore
import dev.learnharness.android.providers.ChatProviderFactory
import dev.learnharness.android.session.ModelPickerState
import dev.learnharness.android.session.SessionController
import dev.learnharness.android.session.answerPendingQuestion
import dev.learnharness.android.session.catalogSource
import dev.learnharness.android.session.folderListState
import dev.learnharness.android.session.GraphDaoSource
import dev.learnharness.android.session.GraphListState
import dev.learnharness.android.session.SettingsState
import dev.learnharness.android.session.requestNextProblem
import dev.learnharness.android.persistence.RoomSettingsStore
import learnharness.contracts.ChatKind
import learnharness.providers.openai.OkHttpTransport
import okhttp3.OkHttpClient

private enum class Screen { LIST, GRAPH, CHAT, SETTINGS, PICKER }

// Host: the session layer over Room and the provider transport.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reducedMotion = try {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Settings.SettingNotFoundException) {
            false
        }
        setContent {
            var fontChoices by remember {
                mutableStateOf(FontChoicesStore.load(this@MainActivity))
            }
            var colorPreference by remember {
                mutableStateOf(FontChoicesStore.loadColorScheme(this@MainActivity))
            }
            val seed = remember { wallpaperSeedColor(this@MainActivity) }
            val colors = when (colorPreference) {
                ColorSchemePreference.MONET ->
                    systemMonetColors(this@MainActivity)
                        ?: seed?.let { monetColors(it) }
                        ?: LearnharnessColors()
                ColorSchemePreference.DESKTOP -> LearnharnessColors()
            }
            LearnharnessTheme(
                colors = colors,
                typography = LearnharnessTypography(fonts = fontChoices),
            ) {
                var screen by remember { mutableStateOf(Screen.LIST) }
                val db = remember { LearnharnessDatabase.open(this@MainActivity) }
                val chatStore = remember(db) { RoomChatStore(db) }
                val authStore = remember(db) { KeystoreAuthStore(db) }
                val activityScope = rememberCoroutineScope()
                val folderHolder = remember(db) {
                    RoomSettingsStore(db).folderListState(activityScope)
                }
                LaunchedEffect(folderHolder) { folderHolder.load() }
                val settingsHolder = remember(db) { SettingsState(RoomSettingsStore(db), authStore, activityScope) }
                val graphHolder = remember(db) { GraphListState(GraphDaoSource(db.graphDao())) }
                val folderState by folderHolder.state.collectAsState()
                val controller = remember {
                    SessionController(
                        chatStore = chatStore,
                        summaries = { chatStore.listChats() },
                        authStore = authStore,
                        transport = OkHttpTransport(client = OkHttpClient()),
                        defaultModel = "gpt-4o-mini",
                    )
                }
                LaunchedEffect(controller) { controller.load() }
                val activeChatId by controller.activeChatId.collectAsState()
                var pickerSettings by remember { mutableStateOf<learnharness.contracts.ChatSettings?>(null) }
                LaunchedEffect(activeChatId) {
                    pickerSettings = activeChatId?.let { chatStore.getChat(it)?.settings }
                }
                val modelPicker = remember(activeChatId, pickerSettings) {
                    ModelPickerState(
                        providerId = "openai",
                        catalogSource = ChatProviderFactory().catalogSource(authStore),
                        initialSettings = pickerSettings,
                        persistSettings = { settings ->
                            activeChatId?.let { chatStore.saveSettings(it, settings) }
                        },
                    )
                }
                LaunchedEffect(screen) {
                    when (screen) {
                        Screen.PICKER -> modelPicker.load()
                        Screen.SETTINGS -> settingsHolder.load()
                        Screen.GRAPH -> graphHolder.load()
                        else -> Unit
                    }
                }
                val sessionList by controller.listState.collectAsState()
                val chat by controller.activeChat.collectAsState()
                var searchSignal by remember { mutableStateOf(0) }
                BackHandler(enabled = screen != Screen.LIST) { screen = Screen.LIST }
                Box(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = screen,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn() togetherWith fadeOut()
                        } else {
                            val forward = targetState.ordinal > initialState.ordinal
                            (fadeIn(spring()) + slideInHorizontally(spring()) { offset ->
                                if (forward) offset / 2 else -offset / 2
                            }) togetherWith
                                (fadeOut(spring()) + slideOutHorizontally(spring()) { offset ->
                                    if (forward) -offset / 2 else offset / 2
                                }) using SizeTransform(clip = false)
                        }
                    },
                    label = "screen",
                ) { current ->
                    when (current) {
                        Screen.PICKER -> ModelPickerScreen(
                            state = modelPicker.state.collectAsState().value,
                            onBack = { screen = Screen.CHAT },
                            onQueryChange = { modelPicker.setQuery(it) },
                            onSelect = { modelPicker.select(it) },
                            onRetry = { modelPicker.load() },
                        )
                        Screen.GRAPH -> GraphScreen(
                            state = graphHolder.state.collectAsState().value,
                            onBack = { screen = Screen.LIST },
                            onQueryChange = { graphHolder.setQuery(it) },
                            onOpenChain = { graphHolder.selectChain(it.id) },
                            onRetry = { graphHolder.load() },
                        )
                        Screen.SETTINGS -> SettingsScreen(
                            fonts = fontChoices,
                            onFontsChange = {
                                fontChoices = it
                                FontChoicesStore.save(this@MainActivity, it)
                            },
                            colorPreference = colorPreference,
                            onColorPreferenceChange = {
                                colorPreference = it
                                FontChoicesStore.saveColorScheme(this@MainActivity, it)
                            },
                            monetAvailable = seed != null,
                            sectionsState = settingsHolder.state.collectAsState().value,
                            onConcurrencyCommit = { settingsHolder.setWorkerRequestConcurrency(it.toIntOrNull()) },
                            onRoleModelCommit = { role, provider, model -> settingsHolder.setRoleModel(role, provider, model) },
                            onRoleThinkingPick = { role, level -> settingsHolder.setRoleThinking(role, level) },
                            onProviderKeySave = { envVar, value -> settingsHolder.setProviderKey(envVar, value) },
                            onProviderKeyRemove = { settingsHolder.removeProviderKey(it) },
                            onGraphEnabledChange = { settingsHolder.setGraphEnabled(it) },
                            onGraphRenderingChange = { settingsHolder.setGraphRendering(it) },
                            onDictationEnginePick = { settingsHolder.setDictationEngine(it) },
                            onDictationLanguageCommit = { settingsHolder.setDictationLanguage(it) },
                            onBack = { screen = Screen.LIST },
                        )
                        Screen.LIST -> SessionListScreen(
                            state = sessionList,
                            onNewTeachingSession = { controller.createChat(ChatKind.TEACH); screen = Screen.CHAT },
                            onNewPracticeSession = { controller.createChat(ChatKind.PRACTICE); screen = Screen.CHAT },
                            onOpenSession = { controller.openChat(it); screen = Screen.CHAT },
                            onQueryChange = { controller.setQuery(it) },
                            onKindFilterChange = { controller.setKindFilter(it) },
                            onOpenSettings = { screen = Screen.SETTINGS },
                            searchFocusSignal = searchSignal,
                            folderState = folderState,
                            onToggleFolder = { folderHolder.toggleCollapsed(it) },
                            onCreateFolder = { folderHolder.createFolder(it) },
                        )
                        Screen.CHAT -> ChatScreen(
                            state = chat,
                            onBack = { screen = Screen.LIST },
                            onRetry = { controller.retry() },
                            onComposerValueChange = { controller.updateComposer(it) },
                            onSend = { controller.send(chat.composer.value) },
                            onStop = { controller.stop() },
                            onOpenModelPicker = { screen = Screen.PICKER },
                            onAnswerQuestion = { controller.answerPendingQuestion(it) },
                            onSubmitThinking = { controller.send(it) },
                            onNextProblem = { controller.requestNextProblem() },
                            onAttach = {},
                            onRemoveAttachment = {},
                        )
                    }
                }
                AnimatedVisibility(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    visible = screen == Screen.LIST || screen == Screen.SETTINGS || screen == Screen.GRAPH,
                    enter = fadeIn(spring()) + slideInVertically(spring()) { it / 2 },
                    exit = fadeOut(spring()) + slideOutVertically(spring()) { it / 2 },
                ) {
                    FloatingChrome(
                        settingsSelected = screen == Screen.SETTINGS,
                        graphSelected = screen == Screen.GRAPH,
                        onGraph = { screen = Screen.GRAPH },
                        onHome = { screen = Screen.LIST },
                        onSettings = { screen = Screen.SETTINGS },
                        onSearch = { screen = Screen.LIST; searchSignal++ },
                        onNewTeaching = { controller.createChat(ChatKind.TEACH); screen = Screen.CHAT },
                        onNewPractice = { controller.createChat(ChatKind.PRACTICE); screen = Screen.CHAT },
                    )
                }
                }
            }
        }
    }
}
