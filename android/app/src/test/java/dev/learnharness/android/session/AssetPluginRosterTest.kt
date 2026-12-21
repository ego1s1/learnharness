package dev.learnharness.android.session

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [parsePluginRoster] as pure data: manifest fields, directory fallbacks,
 * malformed entries, duplicate ids, ordering and the empty roster. No
 * AssetManager, no Android runtime.
 */
class AssetPluginRosterTest {
    private fun manifest(id: String? = null, name: String? = null): String =
        buildJsonObject {
            if (id != null) put("id", id)
            if (name != null) put("name", name)
            put("apiVersion", 1)
        }.toString()

    private fun entry(directory: String, text: String): Pair<String, String> =
        "plugins/$directory/manifest.json" to text

    @Test
    fun validManifestsBecomeRecords() {
        val records = parsePluginRoster(
            listOf(
                entry("session-notes", manifest(id = "session-notes", name = "Session Notes")),
                entry("flashcards", manifest(id = "flashcards", name = "Flashcards")),
            ),
        )

        assertEquals(
            listOf(PluginRecord("flashcards", "Flashcards"), PluginRecord("session-notes", "Session Notes")),
            records,
        )
    }

    @Test
    fun aMissingNameFallsBackToThePrettifiedDirectory() {
        val records = parsePluginRoster(listOf(entry("session-notes", manifest(id = "session-notes"))))

        assertEquals(listOf(PluginRecord("session-notes", "Session Notes")), records)
    }

    @Test
    fun malformedManifestsAreSkippedSilently() {
        val records = parsePluginRoster(
            listOf(
                entry("broken", "{not json"),
                entry("array", "[]"),
                entry("flashcards", manifest(id = "flashcards", name = "Flashcards")),
            ),
        )

        assertEquals(listOf(PluginRecord("flashcards", "Flashcards")), records)
    }

    @Test
    fun duplicateIdsKeepTheFirstEntry() {
        val records = parsePluginRoster(
            listOf(
                entry("first", manifest(id = "shared", name = "First")),
                entry("second", manifest(id = "shared", name = "Second")),
            ),
        )

        assertEquals(listOf(PluginRecord("shared", "First")), records)
    }

    @Test
    fun recordsSortByName() {
        val records = parsePluginRoster(
            listOf(
                entry("zeta", manifest(id = "zeta", name = "Zeta")),
                entry("alpha", manifest(id = "alpha", name = "Alpha")),
                entry("mid", manifest(id = "mid", name = "Mid")),
            ),
        )

        assertEquals(listOf("Alpha", "Mid", "Zeta"), records.map { it.name })
    }

    @Test
    fun noAssetsMeansNoRecords() {
        assertTrue(parsePluginRoster(emptyList()).isEmpty())
    }
}
