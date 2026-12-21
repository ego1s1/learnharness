package com.learnharness.android

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import com.learnharness.android.ui.preview.sampleChatState
import com.learnharness.android.ui.preview.sampleSessionListState
import com.learnharness.android.ui.screens.ChatScreen
import com.learnharness.android.ui.screens.SessionListScreen
import com.learnharness.android.ui.screens.SettingsScreen
import com.learnharness.android.ui.theme.ColorSchemePreference
import com.learnharness.android.ui.theme.FontPreferenceStore
import com.learnharness.android.ui.theme.LearnharnessColors
import com.learnharness.android.ui.theme.LearnharnessTheme
import com.learnharness.android.ui.theme.LearnharnessTypography
import com.learnharness.android.ui.theme.monetColors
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
            var fontPreference by remember {
                mutableStateOf(FontPreferenceStore.load(this@MainActivity))
            }
            var colorPreference by remember {
                mutableStateOf(FontPreferenceStore.loadColorScheme(this@MainActivity))
            }
            val seed = remember { wallpaperSeedColor(this@MainActivity) }
            val colors = when (colorPreference) {
                ColorSchemePreference.MONET -> seed?.let { monetColors(it) } ?: LearnharnessColors()
                ColorSchemePreference.DESKTOP -> LearnharnessColors()
            }
            LearnharnessTheme(
                colors = colors,
                typography = LearnharnessTypography(fontPreference = fontPreference),
            ) {
                var screen by remember { mutableStateOf(Screen.LIST) }
                var sessionList by remember { mutableStateOf(sampleSessionListState()) }
                var chat by remember { mutableStateOf(sampleChatState()) }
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
                            fontPreference = fontPreference,
                            onFontPreferenceChange = {
                                fontPreference = it
                                FontPreferenceStore.save(this@MainActivity, it)
                            },
                            colorPreference = colorPreference,
                            onColorPreferenceChange = {
                                colorPreference = it
                                FontPreferenceStore.saveColorScheme(this@MainActivity, it)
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
            }
        }
    }
}
