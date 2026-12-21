package dev.learnharness.android.plugins

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginBackendRunnerTest {
    @Test
    fun scriptEmbedsSourcesAndOperation() {
        var captured: String? = null
        val runner = PluginBackendRunner(
            pluginId = "session-notes",
            preludeSource = "PRELUDE;",
            loaderSource = "LOADER;",
            backendSource = "const x = \"a\\\"b\";",
            sessionsJson = "{\"s1\":{}}",
            evaluate = { script -> captured = script; "{\"ok\":true}" },
        )
        val result = runBlocking { runner.handle("save-note", "{\"sessionId\":\"s1\"}") }
        assertEquals("{\"ok\":true}", result)
        val script = captured.orEmpty()
        assertTrue(script.startsWith("PRELUDE;"))
        assertTrue(script.contains("__lhBackendSource="))
        assertTrue(script.contains("const x ="))
        assertTrue(script.contains("__lhHandleBackend(\"save-note\""))
        assertTrue(script.contains("\"sessions\":{\"s1\":{}}"))
        assertTrue(script.contains("__lhResult"))
    }

    @Test
    fun quoteEscapes() {
        assertEquals("\"a\\\"b\\\\c\\nd\"", quote("a\"b\\c\nd"))
    }
}
