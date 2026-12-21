package dev.learnharness.android.session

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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * [ExtraSettingsState] over fake [SettingsStore] / [PluginRecordSource] seams -
 * no Room, no plugin host. The scope is one dispatcher thread, the same
 * confinement the production holder gets from the main thread.
 */
class ExtraSettingsStateTest {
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
    fun anAbsentDocumentLoadsTheDefaults() = runBlocking {
        val holder = ExtraSettingsState(
            FakeSettingsStore(),
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertTrue(state.loaded)
        assertNull(state.error)
        assertEquals(ANDROID_SHORTCUTS.size, state.shortcuts.size)
        assertTrue(state.shortcuts.all { it.enabled })
        assertEquals(ANDROID_SHORTCUTS.map { it.action }, state.shortcuts.map { it.action })
        val plugin = state.plugins.single()
        assertEquals("plugin.a", plugin.id)
        assertEquals("Alpha", plugin.name)
        assertFalse(plugin.enabled)
    }

    @Test
    fun anExistingDocumentProjectsTheToggles() = runBlocking {
        val stored = """
            {
              "keyboard": {"disabled": {"new-session": true, "toggle-dictation": false}},
              "plugins": {"enabled": {"plugin.a": true, "plugin.gone": true}}
            }
        """.trimIndent()
        val holder = ExtraSettingsState(
            FakeSettingsStore(stored),
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"), PluginRecord("plugin.b", "Beta"))),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertFalse(state.shortcuts.single { it.action == "new-session" }.enabled)
        // A stored false is not the disable override: only true disables.
        assertTrue(state.shortcuts.single { it.action == "toggle-dictation" }.enabled)
        assertTrue(state.shortcuts.filter { it.action != "new-session" }.all { it.enabled })
        assertTrue(state.plugins.single { it.id == "plugin.a" }.enabled)
        assertFalse(state.plugins.single { it.id == "plugin.b" }.enabled)
        // A flag for a plugin that is not installed has no row.
        assertEquals(2, state.plugins.size)
    }

    @Test
    fun aMalformedDocumentFallsBackToTheDefaults() = runBlocking {
        val settings = FakeSettingsStore("this is not json")
        val holder = ExtraSettingsState(
            settings,
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertTrue(state.loaded)
        // Like SettingsState: an unreadable document is defaults, not an error.
        assertNull(state.error)
        assertTrue(state.shortcuts.all { it.enabled })
        assertFalse(state.plugins.single().enabled)
        // The next write starts from an empty document instead of the garbage.
        assertTrue(holder.setShortcutEnabled("new-session", false))
        idle()
        assertEquals(
            Json.parseToJsonElement("""{"keyboard":{"disabled":{"new-session":true}}}"""),
            Json.parseToJsonElement(settings.document!!),
        )
    }

    @Test
    fun aNonObjectOrStructurallyWrongDocumentFallsBackToTheDefaults() = runBlocking {
        val holder = ExtraSettingsState(
            FakeSettingsStore("""[1, 2]"""),
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))),
            scope,
        )
        holder.load()
        idle()
        assertTrue(holder.state.value.shortcuts.all { it.enabled })

        val wrongShapes = FakeSettingsStore("""{"keyboard": "nope", "plugins": 7}""")
        val second = ExtraSettingsState(wrongShapes, FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))), scope)
        second.load()
        idle()
        assertTrue(second.state.value.shortcuts.all { it.enabled })
        assertFalse(second.state.value.plugins.single().enabled)
    }

    @Test
    fun aNonBooleanStoredFlagFallsBackToTheDefault() = runBlocking {
        val stored = """
            {"keyboard": {"disabled": {"new-session": "yes"}},
             "plugins": {"enabled": {"plugin.a": 1}}}
        """.trimIndent()
        val holder = ExtraSettingsState(
            FakeSettingsStore(stored),
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))),
            scope,
        )
        holder.load()
        idle()
        assertTrue(holder.state.value.shortcuts.all { it.enabled })
        assertFalse(holder.state.value.plugins.single().enabled)
    }

    @Test
    fun aPluginListFailureKeepsTheShortcutsAndReportsIt() = runBlocking {
        val stored = """{"keyboard": {"disabled": {"new-session": true}}}"""
        val holder = ExtraSettingsState(
            FakeSettingsStore(stored),
            FakePluginSource(failure = IllegalStateException("no roster")),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertTrue(state.loaded)
        assertEquals(PLUGIN_LIST_ERROR, state.error)
        assertTrue(state.plugins.isEmpty())
        assertFalse(state.shortcuts.single { it.action == "new-session" }.enabled)
    }

    @Test
    fun aFailedSettingsReadStillListsPluginsAndReportsIt() = runBlocking {
        val holder = ExtraSettingsState(
            FakeSettingsStore(readFailure = IllegalStateException("disk gone")),
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))),
            scope,
        )

        holder.load()
        idle()

        val state = holder.state.value
        assertEquals(SETTINGS_LOAD_ERROR, state.error)
        assertTrue(state.shortcuts.all { it.enabled })
        assertEquals(listOf("plugin.a"), state.plugins.map { it.id })
    }

    // ─── shortcut toggles ───────────────────────────────────────────

    @Test
    fun aShortcutTogglePreservesUnknownKeysEverywhere() = runBlocking {
        val stored = """
            {
              "version": 1,
              "keyboard": {"disabled": {"new-session": true}, "unknownKeyboardFlag": "keep"},
              "plugins": {"enabled": {"plugin.a": true}, "unknownPluginKey": [1]},
              "mystery": {"nested": true}
            }
        """.trimIndent()
        val settings = FakeSettingsStore(stored)
        val holder = ExtraSettingsState(settings, FakePluginSource(), scope)
        holder.load()
        idle()

        assertTrue(holder.setShortcutEnabled("toggle-dictation", false))
        idle()

        val document = Json.parseToJsonElement(settings.document!!).jsonObject
        assertEquals(JsonPrimitive(1), document["version"])
        assertEquals(Json.parseToJsonElement(stored).jsonObject["mystery"], document["mystery"])
        val keyboard = document["keyboard"]!!.jsonObject
        assertEquals(JsonPrimitive("keep"), keyboard["unknownKeyboardFlag"])
        val disabled = keyboard["disabled"]!!.jsonObject
        assertEquals(JsonPrimitive(true), disabled["toggle-dictation"])
        assertEquals(JsonPrimitive(true), disabled["new-session"])
        // The plugins section was not touched by a keyboard write.
        assertEquals(
            Json.parseToJsonElement(stored).jsonObject["plugins"],
            document["plugins"],
        )
        assertFalse(holder.state.value.shortcuts.single { it.action == "toggle-dictation" }.enabled)
    }

    @Test
    fun reEnablingAShortcutRemovesOnlyItsOverride() = runBlocking {
        val stored = """{"keyboard": {"disabled": {"new-session": true}, "unknownKeyboardFlag": "keep"}}"""
        val settings = FakeSettingsStore(stored)
        val holder = ExtraSettingsState(settings, FakePluginSource(), scope)
        holder.load()
        idle()

        assertTrue(holder.setShortcutEnabled("toggle-dictation", false))
        idle()
        assertTrue(holder.setShortcutEnabled("toggle-dictation", true))
        idle()

        val document = Json.parseToJsonElement(settings.document!!).jsonObject
        val keyboard = document["keyboard"]!!.jsonObject
        assertEquals(JsonPrimitive("keep"), keyboard["unknownKeyboardFlag"])
        assertEquals(
            Json.parseToJsonElement("""{"new-session":true}"""),
            keyboard["disabled"],
        )
        assertEquals(2, settings.writes.size)
    }

    @Test
    fun anEmptyOverridePrunesTheSectionAndAnUnknownShortcutIsRefused() = runBlocking {
        val settings = FakeSettingsStore()
        val holder = ExtraSettingsState(settings, FakePluginSource(), scope)
        holder.load()
        idle()

        assertFalse(holder.setShortcutEnabled("no-such-action", false))
        assertEquals(SHORTCUT_UNKNOWN_ERROR, holder.state.value.error)
        assertTrue(settings.writes.isEmpty())

        holder.clearError()
        assertNull(holder.state.value.error)
        assertTrue(holder.setShortcutEnabled("new-session", false))
        idle()
        assertTrue(holder.setShortcutEnabled("new-session", true))
        idle()
        // Back to the untouched document: the overrides-only discipline.
        assertEquals("{}", settings.document)
    }

    // ─── plugin toggles ────────────────────────────────────────────

    @Test
    fun aPluginTogglePreservesUnknownKeysAndKeepsExplicitFalse() = runBlocking {
        val stored = """
            {
              "plugins": {"enabled": {"plugin.a": false, "plugin.gone": true}, "unknownPluginKey": "keep"},
              "keyboard": {"disabled": {"new-session": true}},
              "other": 5
            }
        """.trimIndent()
        val settings = FakeSettingsStore(stored)
        val holder = ExtraSettingsState(
            settings,
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"), PluginRecord("plugin.b", "Beta"))),
            scope,
        )
        holder.load()
        idle()

        assertTrue(holder.setPluginEnabled("plugin.a", true))
        idle()
        var document = Json.parseToJsonElement(settings.document!!).jsonObject
        var plugins = document["plugins"]!!.jsonObject
        var enabled = plugins["enabled"]!!.jsonObject
        assertEquals(JsonPrimitive(true), enabled["plugin.a"])
        assertEquals(JsonPrimitive(true), enabled["plugin.gone"])
        assertEquals(JsonPrimitive("keep"), plugins["unknownPluginKey"])
        assertEquals(Json.parseToJsonElement(stored).jsonObject["keyboard"], document["keyboard"])
        assertEquals(JsonPrimitive(5), document["other"])
        assertTrue(holder.state.value.plugins.single { it.id == "plugin.a" }.enabled)

        assertTrue(holder.setPluginEnabled("plugin.a", false))
        idle()
        document = Json.parseToJsonElement(settings.document!!).jsonObject
        plugins = document["plugins"]!!.jsonObject
        enabled = plugins["enabled"]!!.jsonObject
        // Explicit false is stored (the desktop plugins-state map does the same).
        assertEquals(JsonPrimitive(false), enabled["plugin.a"])
        assertEquals(JsonPrimitive(true), enabled["plugin.gone"])
        assertFalse(holder.state.value.plugins.single { it.id == "plugin.a" }.enabled)
    }

    @Test
    fun anUnknownPluginIsRefusedWithoutAWrite() = runBlocking {
        val settings = FakeSettingsStore()
        val holder = ExtraSettingsState(
            settings,
            FakePluginSource(listOf(PluginRecord("plugin.a", "Alpha"))),
            scope,
        )
        holder.load()
        idle()

        assertFalse(holder.setPluginEnabled("plugin.zzz", true))
        assertEquals(PLUGIN_UNKNOWN_ERROR, holder.state.value.error)
        assertTrue(settings.writes.isEmpty())
    }

    // ─── save failures ─────────────────────────────────────────────

    @Test
    fun aFailedSaveReportsTheErrorAndKeepsTheVisibleValue() = runBlocking {
        val settings = FakeSettingsStore(writeFailure = IllegalStateException("read-only store"))
        val holder = ExtraSettingsState(settings, FakePluginSource(), scope)
        holder.load()
        idle()

        assertTrue(holder.setShortcutEnabled("new-session", false))
        idle()

        assertEquals(SETTINGS_SAVE_ERROR, holder.state.value.error)
        assertFalse(holder.state.value.shortcuts.single { it.action == "new-session" }.enabled)
        assertNull(settings.document)
        assertTrue(settings.writes.isEmpty())
    }

    // ─── catalog and display ──────────────────────────────────────

    @Test
    fun theCatalogMirrorsTheDesktopRegistrySubset() {
        assertEquals(
            listOf(
                "toggle-dictation" to "mod+d",
                "open-settings" to "mod+,",
                "toggle-sidebar" to "mod+b",
                "sessions-search" to "mod+shift+f",
                "new-session" to "mod+n",
            ),
            ANDROID_SHORTCUTS.map { it.action to it.binding },
        )
        assertEquals("Toggle sessions sidebar", ANDROID_SHORTCUTS.single { it.action == "toggle-sidebar" }.label)
        assertTrue(ANDROID_SHORTCUTS.all { it.scope == "global" })
    }

    @Test
    fun formatShortcutRendersTheRegistryChords() {
        assertEquals("Ctrl+Shift+F", formatShortcut("mod+shift+f"))
        assertEquals("Ctrl+,", formatShortcut("mod+,"))
        assertEquals("Ctrl+D", formatShortcut("mod+d"))
        assertEquals("↓", formatShortcut("arrowdown"))
        assertEquals("Unbound", formatShortcut(""))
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

    /** The plugin roster seam over an in-memory list. */
    private class FakePluginSource(
        private val records: List<PluginRecord> = emptyList(),
        private val failure: Exception? = null,
    ) : PluginRecordSource {
        override suspend fun installedPlugins(): List<PluginRecord> {
            failure?.let { throw it }
            return records
        }
    }
}
