package com.learnharness.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.learnharness.android.ui.theme.LearnharnessTheme

/**
 * The scaffold's single screen. Intentionally empty: PR-5 replaces it with
 * the chat UI once the core contracts and persistence layers exist.
 */
@Composable
fun EmptyScreen(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LearnharnessTheme.colors.background),
    )
}
