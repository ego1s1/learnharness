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
import androidx.compose.runtime.setValue
import com.learnharness.android.ui.components.FloatingChrome
import com.learnharness.android.ui.screens.ChatScreen
import com.learnharness.android.ui.screens.SessionListScreen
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
import dev.learnharness.android.session.SessionController
import learnharness.contracts.ChatKind
import learnharness.providers.openai.OkHttpTransport
import okhttp3.OkHttpClient

private enum class Screen { LIST, CHAT, SETTINGS }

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
                val controller = remember {
                    val db = LearnharnessDatabase.open(this@MainActivity)
                    val chatStore = RoomChatStore(db)
                    SessionController(
                        chatStore = chatStore,
                        summaries = { chatStore.listChats() },
                        authStore = KeystoreAuthStore(db),
                        transport = OkHttpTransport(client = OkHttpClient()),
                        defaultModel = "gpt-4o-mini",
                    )
                }
                LaunchedEffect(controller) { controller.load() }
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
                        )
                        Screen.CHAT -> ChatScreen(
                            state = chat,
                            onBack = { screen = Screen.LIST },
                            onRetry = { controller.retry() },
                            onComposerValueChange = { controller.updateComposer(it) },
                            onSend = { controller.send(chat.composer.value) },
                            onStop = { controller.stop() },
                            onAttach = {},
                            onRemoveAttachment = {},
                        )
                    }
                }
                AnimatedVisibility(
                    modifier = Modifier.align(Alignment.BottomCenter),
                    visible = screen != Screen.CHAT,
                    enter = fadeIn(spring()) + slideInVertically(spring()) { it / 2 },
                    exit = fadeOut(spring()) + slideOutVertically(spring()) { it / 2 },
                ) {
                    FloatingChrome(
                        settingsSelected = screen == Screen.SETTINGS,
                        onHome = { screen = Screen.LIST },
                        onSettings = { screen = Screen.SETTINGS },
                        onSearch = { screen = Screen.LIST; searchSignal++ },
                        onNewTeaching = { screen = Screen.CHAT },
                        onNewPractice = { screen = Screen.CHAT },
                    )
                }
                }
            }
        }
    }
}
