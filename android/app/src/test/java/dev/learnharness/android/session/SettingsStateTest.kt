package dev.learnharness.android.session

import dev.learnharness.core.ports.AuthStore
import dev.learnharness.core.ports.SettingsStore
import dev.learnharness.core.ports.UserSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import learnharness.contracts.BackgroundModelRole
import learnharness.contracts.DictationEngineId
import learnharness.contracts.ThinkingLevel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * SettingsState over fake [SettingsStore] / [AuthStore] seams - no Room, no
 * Keystore, no real keys. The scope is one dispatcher thread, the same
 * confinement the production holder gets from the main thread.
 */
class SettingsStateTest {
    private lateinit var dispatcher: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dispatcher.close()
    }

    // ─── load ────────────────────────────────────────────────────────

    @Test
    fun anAbsentDocumentLoadsTheFactoryDefaults() = runBlocking {
        val holder = SettingsState(FakeSettingsStore(), FakeAuthStore(), scope)

        holder.load()
        idle()

        val state = holder.state.value
        assertTrue(state.loaded)
        assertNull(state.error)
        assertEquals(8, state.agent.workerRequestConcurrency)
        assertTrue(state.agent.roles.isEmpty())
        assertTrue(state.graph.enabled)
        assertTrue(state.graph.rendering)
        assertEquals(DictationEngineId.DEEPGRAM, state.dictation.engine)
        assertEquals("en", state.dictation.language)
        assertTrue(state.providerKeys.none { it.present })
    }

    @Test
    fun anExistingDocumentProjectsEverySection() = runBlocking {
        val stored = """
            {
              "version": 1,
              "agent": {
                "workerRequestConcurrency": 3,
                "models": {
                  "researcher": {
                    "model": {"provider": "openai", "id": "o3"},
                    "thinkingLevel": "high"
                  }
                }
              },
              "graph": {"enabled": false, "rendering": false},
              "dictation": {"engine": "groq", "language": "fr"}
            }
        """.trimIndent()
        val holder = SettingsState(
            FakeSettingsStore(stored),
            FakeAuthStore(mapOf("OPENAI_API_KEY" to "sk-existing-0000000000")),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertEquals(3, state.agent.workerRequestConcurrency)
        val researcher = state.agent.role(BackgroundModelRole.RESEARCHER)
        assertEquals("openai", researcher.provider)
        assertEquals("o3", researcher.modelId)
        assertEquals("openai:o3", researcher.modelLabel)
        assertEquals(ThinkingLevel.HIGH, researcher.thinkingLevel)
        assertFalse(state.graph.enabled)
        assertFalse(state.graph.rendering)
        assertEquals(DictationEngineId.GROQ, state.dictation.engine)
        assertEquals("fr", state.dictation.language)
        val row = state.providerKeys.single { it.info.envVar == "OPENAI_API_KEY" }
        assertTrue(row.present)
        assertEquals("…0000 · ${"sk-existing-0000000000".length} chars", row.masked)
    }

    @Test
    fun aFailedSettingsReadKeepsDefaultsAndReportsIt() = runBlocking {
        val holder = SettingsState(
            FakeSettingsStore(readFailure = IllegalStateException("disk gone")),
            FakeAuthStore(),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertTrue(state.loaded)
        assertEquals(SETTINGS_LOAD_ERROR, state.error)
        assertEquals(8, state.agent.workerRequestConcurrency)
        assertTrue(state.graph.enabled)
    }

    // ─── keys ───────────────────────────────────────────────────────

    @Test
    fun aSavedKeyShowsOnlyAMaskedLineAndNeverTheSecret() = runBlocking {
        val secret = "sk-test-1234567890-abcd"
        val auth = FakeAuthStore()
        val holder = SettingsState(FakeSettingsStore(), auth, scope)
        holder.load()
        idle()

        assertTrue(holder.setProviderKey("OPENAI_API_KEY", secret))
        idle()

        val state = holder.state.value
        val row = state.providerKeys.single { it.info.envVar == "OPENAI_API_KEY" }
        assertTrue(row.present)
        assertEquals("…abcd · ${secret.length} chars", row.masked)
        assertEquals(row.masked, row.statusLine)
        // The secret is in the auth store, never in the state (or its text).
        assertEquals(secret, auth.vars["OPENAI_API_KEY"])
        assertFalse(state.providerKeys.any { it.masked?.contains(secret) == true })
        assertFalse(state.toString().contains(secret))
    }

    @Test
    fun removingAKeyClearsItsPresence() = runBlocking {
        val auth = FakeAuthStore(mapOf("OPENAI_API_KEY" to "sk-existing-0000000000"))
        val holder = SettingsState(FakeSettingsStore(), auth, scope)
        holder.load()
        idle()
        assertTrue(holder.state.value.providerKeys.single { it.info.envVar == "OPENAI_API_KEY" }.present)

        assertTrue(holder.removeProviderKey("OPENAI_API_KEY"))
        idle()

        val row = holder.state.value.providerKeys.single { it.info.envVar == "OPENAI_API_KEY" }
        assertFalse(row.present)
        assertNull(row.masked)
        assertEquals("not set", row.statusLine)
        assertNull(auth.vars["OPENAI_API_KEY"])
    }

    // ─── agent ──────────────────────────────────────────────────────

    @Test
    fun aRoleWritePreservesUnknownKeysEverywhere() = runBlocking {
        val stored = """
            {
              "version": 1,
              "agent": {
                "workerRequestConcurrency": 2,
                "unknownAgentFlag": "keep",
                "models": {
                  "researcher": {"thinkingLevel": "high", "extra": 7},
                  "auditor": {"model": {"provider": "openai", "id": "gpt-4o-mini"}}
                }
              },
              "mystery": {"nested": [1, 2]}
            }
        """.trimIndent()
        val settings = FakeSettingsStore(stored)
        val holder = SettingsState(settings, FakeAuthStore(), scope)
        holder.load()
        idle()

        assertTrue(holder.setRoleModel(BackgroundModelRole.RESEARCHER, "anthropic", "claude-x"))
        idle()

        val document = Json.parseToJsonElement(settings.document!!).jsonObject
        assertEquals(JsonPrimitive(1), document["version"])
        assertEquals(Json.parseToJsonElement(stored).jsonObject["mystery"], document["mystery"])
        val agent = document["agent"]!!.jsonObject
        assertEquals(JsonPrimitive("keep"), agent["unknownAgentFlag"])
        assertEquals(JsonPrimitive(2), agent["workerRequestConcurrency"])
        val models = agent["models"]!!.jsonObject
        val researcher = models["researcher"]!!.jsonObject
        assertEquals("high", researcher["thinkingLevel"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(7), researcher["extra"])
        val model = researcher["model"]!!.jsonObject
        assertEquals("anthropic", model["provider"]!!.jsonPrimitive.content)
        assertEquals("claude-x", model["id"]!!.jsonPrimitive.content)
        // The sibling role survives.
        assertTrue(models.containsKey("auditor"))
        // The visible state matches the write.
        assertEquals("anthropic:claude-x", holder.state.value.agent.role(BackgroundModelRole.RESEARCHER).modelLabel)
    }

    @Test
    fun aConcurrencyWritePreservesTheRestOfTheDocument() = runBlocking {
        val stored = """
            {"agent": {"unknownAgentFlag": true, "models": {"researcher": {"thinkingLevel": "low"}}}, "other": "keep"}
        """.trimIndent()
        val settings = FakeSettingsStore(stored)
        val holder = SettingsState(settings, FakeAuthStore(), scope)
        holder.load()
        idle()

        assertTrue(holder.setWorkerRequestConcurrency(6))
        idle()

        val document = Json.parseToJsonElement(settings.document!!).jsonObject
        assertEquals(JsonPrimitive("keep"), document["other"])
        val agent = document["agent"]!!.jsonObject
        assertEquals(JsonPrimitive(6), agent["workerRequestConcurrency"])
        assertEquals(JsonPrimitive(true), agent["unknownAgentFlag"])
        assertTrue(agent["models"]!!.jsonObject.containsKey("researcher"))
        assertEquals(6, holder.state.value.agent.workerRequestConcurrency)
    }

    @Test
    fun aNonPositiveConcurrencyIsRefusedWithoutAWrite() = runBlocking {
        val settings = FakeSettingsStore()
        val holder = SettingsState(settings, FakeAuthStore(), scope)
        holder.load()
        idle()

        assertFalse(holder.setWorkerRequestConcurrency(0))
        assertEquals(CONCURRENCY_ERROR, holder.state.value.error)
        assertTrue(settings.writes.isEmpty())
    }

    // ─── graph ─────────────────────────────────────────────────────

    @Test
    fun aGraphToggleMergesIntoTheStoredSection() = runBlocking {
        val stored = """{"graph": {"enabled": true, "rendering": true, "unknownGraphFlag": "keep"}}"""
        val settings = FakeSettingsStore(stored)
        val holder = SettingsState(settings, FakeAuthStore(), scope)
        holder.load()
        idle()

        holder.setGraphRendering(false)
        idle()

        val graph = Json.parseToJsonElement(settings.document!!).jsonObject["graph"]!!.jsonObject
        assertEquals(JsonPrimitive(false), graph["rendering"])
        assertEquals(JsonPrimitive(true), graph["enabled"])
        assertEquals(JsonPrimitive("keep"), graph["unknownGraphFlag"])
        assertFalse(holder.state.value.graph.rendering)
    }

    // ─── dictation ─────────────────────────────────────────────────

    @Test
    fun anUnknownDictationEngineIsRefusedAndAKnownOneMerges() = runBlocking {
        val stored = """{"dictation": {"engine": "deepgram", "unknownDictationFlag": true}}"""
        val settings = FakeSettingsStore(stored)
        val holder = SettingsState(settings, FakeAuthStore(), scope)
        holder.load()
        idle()

        assertFalse(holder.setDictationEngine("whisper"))
        assertEquals(DICTATION_ENGINE_ERROR, holder.state.value.error)
        assertTrue(settings.writes.isEmpty())

        assertTrue(holder.setDictationEngine("groq"))
        idle()

        val dictation = Json.parseToJsonElement(settings.document!!).jsonObject["dictation"]!!.jsonObject
        assertEquals("groq", dictation["engine"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(true), dictation["unknownDictationFlag"])
        assertEquals(DictationEngineId.GROQ, holder.state.value.dictation.engine)

        // Parakeet does not port to Android but stays readable/selectable.
        assertTrue(holder.setDictationEngine("parakeet"))
        idle()
        assertEquals(DictationEngineId.PARAKEET, holder.state.value.dictation.engine)
    }

    @Test
    fun aBlankDictationLanguageIsRefused() = runBlocking {
        val settings = FakeSettingsStore()
        val holder = SettingsState(settings, FakeAuthStore(), scope)
        holder.load()
        idle()

        assertFalse(holder.setDictationLanguage("   "))
        assertEquals(DICTATION_LANGUAGE_ERROR, holder.state.value.error)
        assertTrue(settings.writes.isEmpty())

        assertTrue(holder.setDictationLanguage("de"))
        idle()
        assertEquals("de", holder.state.value.dictation.language)
    }

    // ─── helpers ────────────────────────────────────────────────────

    /** Runs a queued task on the holder's dispatcher, after everything queued before it. */
    private suspend fun idle() {
        val marker = CompletableDeferred<Unit>()
        scope.launch { marker.complete(Unit) }
        withTimeout(5_000) { marker.await() }
    }

    /** The settings port over an in-memory document. */
    private class FakeSettingsStore(
        var document: String? = null,
        var readFailure: Exception? = null,
        var writeFailure: Exception? = null,
    ) : SettingsStore {
        val writes = mutableListOf<String>()

        override suspend fun readSettings(): UserSettings? {
            readFailure?.let { throw it }
            return document?.let(::UserSettings)
        }

        override suspend fun writeSettings(settings: UserSettings) {
            writeFailure?.let { throw it }
            writes += settings.text
            document = settings.text
        }
    }

    /** The auth port over an in-memory variable map. */
    private class FakeAuthStore(initial: Map<String, String> = emptyMap()) : AuthStore {
        val vars = LinkedHashMap(initial)
        var failure: Exception? = null

        override suspend fun authVars(): Map<String, String> {
            failure?.let { throw it }
            return vars.toMap()
        }

        override suspend fun setAuthVar(name: String, value: String) {
            failure?.let { throw it }
            vars[name] = value
        }

        override suspend fun deleteAuthVar(name: String) {
            failure?.let { throw it }
            vars.remove(name)
        }
    }
}
