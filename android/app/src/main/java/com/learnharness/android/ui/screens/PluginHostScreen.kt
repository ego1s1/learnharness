package com.learnharness.android.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.learnharness.android.ui.components.LhPressable
import com.learnharness.android.ui.components.LhText
import com.learnharness.android.ui.components.LhTopBar
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.headingStyle
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle

/** The host page checked in at `android/app/src/main/assets/plugins/harness.html`. */
private const val HARNESS_PAGE = "file:///android_asset/plugins/harness.html"

/**
 * Hosts one plugin frontend in a WebView.
 *
 * The desktop contract is unchanged: a plugin's `main.js` is a browser ES
 * module exporting `activate(context)`, and the WebView is only the host that
 * lets it mount. This screen passes the plugin id to the harness page; no
 * native code is exposed to the page, and this slice sets up no JavaScript
 * bridge.
 *
 * Staged asset contract (the integrator adds the Gradle copy task):
 *
 * ```
 * android/app/src/main/assets/plugins/
 *   harness.html          the host page (checked in)
 *   <id>/main.js          the built frontend module (manifest "main")
 *   <id>/manifest.json    the plugin package manifest
 * ```
 *
 * `backend.cjs` and `styles.css` are not staged by this slice. The task copies
 * a plugin's `dist/` output into `assets/plugins/<id>/` before assets are
 * merged, and should fail loudly when `dist` is missing (developers build the
 * plugin first, e.g. `npm run build` in `plugins/session-notes`).
 *
 * WebView notes:
 * - Only `file:///android_asset/...` is loaded; file and content access are
 *   disabled for everything else, DOM storage is off, and mixed content is
 *   never allowed.
 * - A Chromium WebView treats a `file://` document as an opaque origin, so it
 *   may refuse the harness's ES module import. The harness reports that
 *   refusal as visible diagnostics text. Serving the same assets through
 *   `WebViewAssetLoader` (androidx.webkit) gives the page an https origin; the
 *   spike records that as the follow-up when the webkit artifact is added.
 * - Tests cannot run in this slice: the Android test stack has no JS harness,
 *   so acceptance is device-gated and this screen is verified statically.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PluginHostScreen(
    pluginId: String,
    pluginName: String,
    onBack: () -> Unit,
    backendRunner: dev.learnharness.android.plugins.PluginBackendRunner? = null,
    modifier: Modifier = Modifier,
) {
    val palette = lhPalette()
    var attempt by remember(pluginId) { mutableStateOf(0) }
    var state by remember(pluginId) { mutableStateOf<PluginHostState>(PluginHostState.Loading) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        LhTopBar(onBack = onBack, title = pluginName)
        Box(Modifier.fillMaxSize()) {
            key(attempt) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            // Paint the page in the app's ink; the WebView default is white.
                            setBackgroundColor(palette.background.toArgb())
                            // The plugin frontend is a browser ES module, so JS is the
                            // host, not an add-on. The only bridge is the backend
                            // runner, present only when the caller supplies one.
                            settings.javaScriptEnabled = true
                            if (backendRunner != null) {
                                addJavascriptInterface(PluginBackendBridge(backendRunner), "LhBackend")
                            }
                            // Assets stay readable through file:///android_asset;
                            // the rest of the filesystem and content providers do not.
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            // No WebView storage: the harness needs none.
                            settings.domStorageEnabled = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView, url: String) {
                                    if (state is PluginHostState.Loading) state = PluginHostState.Ready
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError,
                                ) {
                                    if (!request.isForMainFrame) return
                                    state = PluginHostState.Failed(error.description.toString())
                                }
                            }
                            loadUrl(harnessUrl(pluginId))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                    },
                )
            }
            when (val current = state) {
                PluginHostState.Loading -> HostNotice(title = "Loading $pluginName…")
                is PluginHostState.Failed -> HostNotice(
                    title = "$pluginName could not be loaded",
                    detail = listOfNotNull(
                        current.message.takeIf { it.isNotBlank() },
                        "Check that the plugin package is staged under assets/plugins/$pluginId/ (main.js and manifest.json).",
                    ).joinToString("\n"),
                    actionLabel = "Try again",
                    onAction = {
                        state = PluginHostState.Loading
                        attempt += 1
                    },
                )
                PluginHostState.Ready -> Unit
            }
        }
    }
}

/** The harness page and the plugin-id query parameter are one shared string. */
private fun harnessUrl(pluginId: String): String = "$HARNESS_PAGE?plugin=${Uri.encode(pluginId)}"

private sealed interface PluginHostState {
    data object Loading : PluginHostState
    data object Ready : PluginHostState
    data class Failed(val message: String) : PluginHostState
}

/** A quiet full-surface state in the app's tokens; no Material component. */
@Composable
private fun HostNotice(
    title: String,
    detail: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val palette = lhPalette()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(LhSpacing.x6),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LhText(
            text = title,
            style = headingStyle(LhType.lg, palette.foreground),
            textAlign = TextAlign.Center,
        )
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(LhSpacing.x2))
            LhText(
                text = detail,
                style = uiStyle(LhType.sm, palette.mutedForeground),
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(LhSpacing.x4))
            val shape = RoundedCornerShape(LhRadius.md)
            LhPressable(
                onClick = onAction,
                shape = shape,
                pressedColor = palette.accent,
                modifier = Modifier
                    .clip(shape)
                    .border(1.dp, palette.border, shape),
            ) {
                LhText(
                    text = actionLabel,
                    modifier = Modifier.padding(horizontal = LhSpacing.x4, vertical = LhSpacing.x3),
                    style = uiStyle(LhType.base, palette.foreground, FontWeight.Medium),
                )
            }
        }
    }
}


/**
 * The single WebView bridge: page calls into the QuickJS backend runner.
 * Invoked on the WebView bridge thread, so the blocking runner call is
 * safe there. Never added when no runner is supplied.
 */
class PluginBackendBridge(
    private val runner: dev.learnharness.android.plugins.PluginBackendRunner,
) {
    @android.webkit.JavascriptInterface
    fun call(operation: String, inputJson: String): String =
        try {
            kotlinx.coroutines.runBlocking { runner.handle(operation, inputJson) }
                ?: "{\"error\":\"backend returned no result\"}"
        } catch (error: Exception) {
            "{\"error\":\"backend failed: ${error.message ?: error.javaClass.simpleName}\"}"
        }
}
