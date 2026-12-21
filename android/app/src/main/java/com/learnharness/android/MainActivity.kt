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
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.learnharness.android.ui.components.FloatingChrome
import com.learnharness.android.ui.preview.sampleChatState
import com.learnharness.android.ui.preview.sampleSessionListState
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

private enum class Screen { LIST, CHAT, SETTINGS }

// Temporary host: sample states until the session layer lands (PR-5 wiring).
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
                var sessionList by remember { mutableStateOf(sampleSessionListState()) }
                var chat by remember { mutableStateOf(sampleChatState()) }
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
                            onNewTeachingSession = { screen = Screen.CHAT },
                            onNewPracticeSession = { screen = Screen.CHAT },
                            onOpenSession = { screen = Screen.CHAT },
                            onQueryChange = { sessionList = sessionList.copy(query = it) },
                            onKindFilterChange = { sessionList = sessionList.copy(kindFilter = it) },
                            onOpenSettings = { screen = Screen.SETTINGS },
                        )
                        Screen.CHAT -> ChatScreen(
                            state = chat,
                            onBack = { screen = Screen.LIST },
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
                if (screen != Screen.CHAT) {
                    FloatingChrome(
                        settingsSelected = screen == Screen.SETTINGS,
                        onHome = { screen = Screen.LIST },
                        onSettings = { screen = Screen.SETTINGS },
                        onNewTeaching = { screen = Screen.CHAT },
                        onNewPractice = { screen = Screen.CHAT },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                }
            }
        }
    }
}
