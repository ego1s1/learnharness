package dev.learnharness.android.plugins

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs a plugin backend bundle under QuickJS against the sandboxed host.
 *
 * Each call evaluates prelude, loader, and backend in one fresh QuickJS
 * context. The backend functions are host-synchronous (filesystem and
 * crypto are Kotlin-backed globals), so pending microtasks settle under
 * the JNI job pump and the result JSON lands on `__lhResult`.
 */
class PluginBackendRunner(
    private val pluginId: String,
    private val preludeSource: String,
    private val loaderSource: String,
    private val backendSource: String,
    private val sessionsJson: String = "{}",
    private val evaluate: (String) -> String? = QuickJsEngine::eval,
) {
    /** Points the host filesystem at this plugin's sandbox directory. */
    fun configureSandbox(filesDir: File) {
        QuickJsEngine.configureSandbox(File(filesDir, "plugins/$pluginId"))
    }

    /**
     * Runs one backend operation. [inputJson] is the raw JSON object text
     * the operation expects. Returns the result JSON text, or null when
     * the script failed before producing a value.
     */
    suspend fun handle(operation: String, inputJson: String): String? =
        withContext(Dispatchers.IO) {
            evaluate(buildScript(operation, inputJson))
        }

    internal fun buildScript(operation: String, inputJson: String): String {
        val contextJson = "{\"dataDirectory\":\".\",\"sessions\":" + sessionsJson + "}"
        return buildString {
            append(preludeSource)
            append("\n;globalThis.__lhBackendSource=")
            append(quote(backendSource))
            append(";\nglobalThis.__lhBackendContext=")
            append(contextJson)
            append(";\n")
            append(loaderSource)
            append("\n;globalThis.__lhResult=undefined;")
            append("__lhHandleBackend(")
            append(quote(operation))
            append(", ")
            append(quote(inputJson))
            append(").then(function (v) { globalThis.__lhResult = v; }, function (e) {")
            append(" globalThis.__lhResult = JSON.stringify({ error: String(e && e.message || e) });")
            append("}); \"pending\"")
        }
    }
}


/** JSON string literal for embedding source text in a script. */
/** JSON string literal for embedding source text in a script. */
internal fun quote(value: String): String = buildString {
    append('"')
    for (ch in value) {
        when (ch) {
            '"' -> { append('\\'); append('"') }
            '\\' -> append("\\\\")
            '\n' -> { append('\\'); append('n') }
            '\r' -> { append('\\'); append('r') }
            '\t' -> { append('\\'); append('t') }
            else -> if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
        }
    }
    append('"')
}
