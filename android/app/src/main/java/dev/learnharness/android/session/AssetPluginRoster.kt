package dev.learnharness.android.session

import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

/**
 * The production [PluginRecordSource]: the plugin bundles staged under
 * `assets/plugins/<id>/` in the APK.
 *
 * Each subdirectory is one plugin and carries a `manifest.json` in the desktop
 * shape (`src/core/plugins.ts`). A [PluginRecord] takes its id and name from the
 * manifest's `id` and `name`; a missing field falls back to the directory name
 * (prettified for the name). Entries whose manifest cannot be read or is not a
 * JSON object are skipped silently - one broken bundle must not hide the rest
 * of the roster.
 *
 * Asset reads are dispatched off the main thread because the settings holder
 * loads the roster from its main-thread scope.
 */
class AssetPluginRoster(
    private val assetManager: AssetManager,
) : PluginRecordSource {
    override suspend fun installedPlugins(): List<PluginRecord> = withContext(Dispatchers.IO) {
        parsePluginRoster(pluginManifestAssets())
    }

    /** Every readable `plugins/<id>/manifest.json` as (manifest path, text). */
    private fun pluginManifestAssets(): List<Pair<String, String>> {
        val directories = try {
            assetManager.list(PLUGINS_ASSET_DIR)
        } catch (_: IOException) {
            return emptyList()
        } ?: return emptyList()
        return directories.mapNotNull { directory ->
            val path = "$PLUGINS_ASSET_DIR/$directory/$MANIFEST_FILE"
            val text = try {
                assetManager.open(path).bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                return@mapNotNull null
            }
            path to text
        }
    }

    private companion object {
        const val PLUGINS_ASSET_DIR = "plugins"
        const val MANIFEST_FILE = "manifest.json"
    }
}

/**
 * Parses (manifest path, manifest text) pairs into the roster.
 *
 * Pure, so JVM tests exercise every rule without an [AssetManager]. [path] is
 * the manifest's asset path and the plugin directory is the segment before the
 * file name. Ids de-duplicate in input order (the first entry wins) and the
 * result is sorted by display name.
 */
internal fun parsePluginRoster(
    manifests: List<Pair<String, String>>,
    json: Json = Json,
): List<PluginRecord> {
    val seenIds = HashSet<String>()
    val records = ArrayList<PluginRecord>(manifests.size)
    for ((path, text) in manifests) {
        val directory = pluginDirectoryName(path)
        if (directory.isEmpty()) continue
        val manifest = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: SerializationException) {
            null
        } ?: continue
        val id = manifest.stringField("id") ?: directory
        if (!seenIds.add(id)) continue
        records += PluginRecord(id = id, name = manifest.stringField("name") ?: prettifyPluginId(directory))
    }
    return records.sortedBy { it.name }
}

/** `plugins/session-notes/manifest.json` -> `session-notes`. */
internal fun pluginDirectoryName(path: String): String =
    path.substringBeforeLast('/').substringAfterLast('/')

/** `session-notes` -> `Session Notes`; a blank id stays as it was. */
internal fun prettifyPluginId(id: String): String =
    id.split('-', '_', '.', ' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
        .ifEmpty { id }

/** A non-blank string field, or null for a missing, blank or non-string value. */
private fun JsonObject.stringField(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
