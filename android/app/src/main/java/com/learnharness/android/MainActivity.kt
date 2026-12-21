package com.learnharness.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.learnharness.android.ui.components.FloatingChrome
import com.learnharness.android.ui.screens.ChatScreen
import com.learnharness.android.ui.screens.SessionListScreen
import com.learnharness.android.ui.screens.GraphScreen
import com.learnharness.android.ui.screens.ModelPickerScreen
import com.learnharness.android.ui.screens.PluginHostScreen
import com.learnharness.android.ui.screens.SettingsScreen
import com.learnharness.android.ui.responsive.LocalWindowSize
import com.learnharness.android.ui.responsive.rememberWindowSize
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
import dev.learnharness.android.session.ExtraSettingsState
import dev.learnharness.android.plugins.PluginBackendRunner
import dev.learnharness.android.session.AssetPluginRoster
import com.learnharness.android.ui.model.ComposerAttachment
import dev.learnharness.android.session.AndroidSpeechRecognizer
import dev.learnharness.android.session.AttachmentResult
import dev.learnharness.android.session.ByteSource
import dev.learnharness.android.session.DictationState
import dev.learnharness.android.session.ImportedTheme
import dev.learnharness.android.session.SettingsState
import dev.learnharness.android.session.ThemeImportResult
import dev.learnharness.android.session.parseThemeImport
import dev.learnharness.android.session.prepareAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import learnharness.contracts.ImageSnapshot
import java.util.UUID
import dev.learnharness.android.session.requestNextProblem
import dev.learnharness.android.persistence.RoomSettingsStore
import learnharness.contracts.ChatKind
import learnharness.providers.openai.OkHttpTransport
import learnharness.providers.openai.OpenAiConfig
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
            var importedTheme by remember { mutableStateOf<ImportedTheme?>(null) }
            var themeImportError by remember { mutableStateOf<String?>(null) }
            val seed = remember { wallpaperSeedColor(this@MainActivity) }
            val colors = importedTheme?.colors ?: when (colorPreference) {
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
                val extraSettingsHolder = remember(db) {
                    ExtraSettingsState(
                        RoomSettingsStore(db),
                        AssetPluginRoster(this@MainActivity.assets),
                        activityScope,
                    )
                }
                val graphHolder = remember(db) { GraphListState(GraphDaoSource(db.graphDao())) }
                val folderState by folderHolder.state.collectAsState()
                val controller = remember {
                    SessionController(
                        chatStore = chatStore,
                        summaries = { chatStore.listChats() },
                        authStore = authStore,
                        transport = OkHttpTransport(client = OkHttpClient()),
                        apiKeyNames = listOf("OPENCODE_API_KEY", "OPENAI_API_KEY"),
                        transportForEnvVar = { envVar ->
                            val http = OkHttpClient()
                            if (envVar == "OPENCODE_API_KEY") {
                                OkHttpTransport(OpenAiConfig("https://opencode.ai/inference/go/openai/v1"), http)
                            } else {
                                OkHttpTransport(client = http)
                            }
                        },
                        defaultModel = "gpt-4o-mini",
                    )
                }
                LaunchedEffect(controller) { controller.load() }
                val dictation = remember { DictationState(AndroidSpeechRecognizer(this@MainActivity)) }
                DisposableEffect(dictation) { onDispose { dictation.destroy() } }
                var pendingImages by remember { mutableStateOf<List<Pair<ComposerAttachment, ImageSnapshot>>>(emptyList()) }
                var attachmentError by remember { mutableStateOf<String?>(null) }
                val composeScope = rememberCoroutineScope()
                val micPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted -> if (granted) dictation.start() }
                val themePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetContent(),
                ) { uri ->
                    if (uri != null) {
                        composeScope.launch {
                            val text = withContext(Dispatchers.IO) {
                                runCatching {
                                    this@MainActivity.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                                }.getOrNull()
                            }
                            when (val result = text?.let { parseThemeImport(it) }) {
                                is ThemeImportResult.Success -> {
                                    importedTheme = result.theme
                                    themeImportError = null
                                }
                                is ThemeImportResult.Failure -> themeImportError = result.error.message
                                null -> themeImportError = "Could not read the theme file."
                            }
                        }
                    }
                }
                val startDictation = {
                    if (ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        dictation.start()
                    } else {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
                val imagePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetContent(),
                ) { uri ->
                    if (uri != null) {
                        composeScope.launch {
                            val result = withContext(Dispatchers.IO) {
                                val bytes = runCatching {
                                    this@MainActivity.contentResolver.openInputStream(uri)?.readBytes()
                                }.getOrNull() ?: ByteArray(0)
                                prepareAttachment(ByteSource { bytes })
                            }
                            when (result) {
                                is AttachmentResult.Accepted -> {
                                    pendingImages = pendingImages + (
                                        ComposerAttachment(id = UUID.randomUUID().toString(), label = "Image") to result.snapshot
                                    )
                                    attachmentError = null
                                }
                                is AttachmentResult.Refused -> attachmentError = result.refusal.message
                            }
                        }
                    }
                }
                val activeChatId by controller.activeChatId.collectAsState()
                var pickerSettings by remember { mutableStateOf<learnharness.contracts.ChatSettings?>(null) }
                LaunchedEffect(activeChatId) {
                    pickerSettings = activeChatId?.let { chatStore.getChat(it)?.settings }
                }
                var pickerProvider by remember { mutableStateOf("openai") }
                val modelPicker = remember(activeChatId, pickerSettings, pickerProvider) {
                    ModelPickerState(
                        providerId = pickerProvider,
                        catalogSource = ChatProviderFactory().catalogSource(authStore),
                        initialSettings = pickerSettings,
                        persistSettings = { settings ->
                            activeChatId?.let { chatStore.saveSettings(it, settings) }
                        },
                    )
                }
                LaunchedEffect(screen, modelPicker) {
                    when (screen) {
                        Screen.PICKER -> {
                            val vars = runCatching { authStore.authVars() }.getOrDefault(emptyMap())
                            pickerProvider = if (vars["OPENCODE_API_KEY"].isNullOrBlank()) "openai" else "opencode-go"
                            modelPicker.load()
                        }
                        Screen.SETTINGS -> {
                            settingsHolder.load()
                            extraSettingsHolder.load()
                        }
                        Screen.GRAPH -> graphHolder.load()
                        else -> Unit
                    }
                }
                val sessionList by controller.listState.collectAsState()
                val chat by controller.activeChat.collectAsState()
                val currentChat by rememberUpdatedState(chat)
                LaunchedEffect(dictation) {
                    dictation.finals.collect { finalText ->
                        val current = currentChat.composer.value
                        controller.updateComposer(if (current.isBlank()) finalText else current.trimEnd() + " " + finalText)
                    }
                }
                var searchSignal by remember { mutableStateOf(0) }
                var hostPlugin by remember { mutableStateOf<Pair<String, String>?>(null) }
                BackHandler(enabled = hostPlugin != null) { hostPlugin = null }
                BackHandler(enabled = hostPlugin == null && screen != Screen.LIST) { screen = Screen.LIST }
                if (hostPlugin != null) {
                    val (pluginId, pluginName) = hostPlugin!!
                    val backendRunner = remember(pluginId) {
                        runCatching {
                            val assets = this@MainActivity.assets
                            fun assetText(path: String) = assets.open(path).bufferedReader().use { it.readText() }
                            PluginBackendRunner(
                                pluginId = pluginId,
                                preludeSource = assetText("plugins/quickjs-prelude.js"),
                                loaderSource = assetText("plugins/quickjs-loader.js"),
                                backendSource = assetText("plugins/$pluginId/backend.cjs"),
                            ).also { it.configureSandbox(this@MainActivity.filesDir) }
                        }.getOrNull()
                    }
                    PluginHostScreen(
                        pluginId = pluginId,
                        pluginName = pluginName,
                        onBack = { hostPlugin = null },
                        backendRunner = backendRunner,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                ReadableColumn {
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
                            onSubmitDraft = { submission ->
                                controller.createChatWithOpening(submission.title, submission.kind, submission.openingText)
                                screen = Screen.CHAT
                            },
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
                                importedTheme = null
                                themeImportError = null
                                FontChoicesStore.saveColorScheme(this@MainActivity, it)
                            },
                            monetAvailable = seed != null,
                            importedThemeName = importedTheme?.name,
                            themeImportError = themeImportError,
                            onImportTheme = { themePicker.launch("application/json") },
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
                            extraState = extraSettingsHolder.state.collectAsState().value,
                            onShortcutEnabledChange = { action, enabled ->
                                extraSettingsHolder.setShortcutEnabled(action, enabled)
                            },
                            onPluginEnabledChange = { id, enabled ->
                                extraSettingsHolder.setPluginEnabled(id, enabled)
                            },
                            onOpenPlugin = { id, name -> hostPlugin = id to name },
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
                            onRenameSession = { id, title -> controller.renameSession(id, title) },
                            onDeleteSession = { controller.deleteSession(it) },
                            onCreateFolder = { folderHolder.createFolder(it) },
                        )
                        Screen.CHAT -> ChatScreen(
                            state = chat.copy(
                                composer = chat.composer.copy(attachments = pendingImages.map { it.first }),
                                attachmentError = attachmentError,
                            ),
                            onBack = { screen = Screen.LIST },
                            onRetry = { controller.retry() },
                            onComposerValueChange = { controller.updateComposer(it) },
                            onSend = {
                                if (pendingImages.isEmpty()) {
                                    controller.send(chat.composer.value)
                                } else {
                                    controller.sendWithImages(chat.composer.value, pendingImages.map { it.second })
                                    pendingImages = emptyList()
                                    attachmentError = null
                                }
                            },
                            onStop = { controller.stop() },
                            onOpenModelPicker = { screen = Screen.PICKER },
                            onAnswerQuestion = { controller.answerPendingQuestion(it) },
                            onSubmitThinking = { controller.send(it) },
                            onNextProblem = { controller.requestNextProblem() },
                            onAttach = { imagePicker.launch("image/*") },
                            onRemoveAttachment = { id ->
                                pendingImages = pendingImages.filter { it.first.id != id }
                            },
                            dictationStatus = dictation.status.collectAsState().value,
                            dictationTranscript = dictation.transcript.collectAsState().value,
                            onDictateStart = { startDictation() },
                            onDictateStop = { dictation.stop() },
                            onDictateRetry = { startDictation() },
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
}

/**
 * The scaffold's single content column.
 *
 * Fills the window with the theme background, then centers a column capped at
 * a readable measure so lists, chat and the floating chrome share one column
 * on tablets and landscape phones. On Compact windows the cap is a no-op and
 * the column is exactly the window, so the phone layout is unchanged.
 */
@Composable
private fun ReadableColumn(content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(LearnharnessTheme.colors.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        val windowSize = rememberWindowSize(maxWidth)
        CompositionLocalProvider(LocalWindowSize provides windowSize) {
            Box(
                modifier = Modifier
                    .widthIn(max = windowSize.contentMaxWidth)
                    .fillMaxSize(),
                content = content,
            )
        }
    }
}
