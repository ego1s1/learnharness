package learnharness.providers.catalog

import learnharness.providers.json.JsonParseException
import learnharness.providers.json.JsonValue
import learnharness.providers.json.asArray
import learnharness.providers.json.asLong
import learnharness.providers.json.asString
import learnharness.providers.json.get
import learnharness.providers.json.parseJson

/** One selectable model from `GET /models`. */
data class ModelInfo(
    val id: String,
    val ownedBy: String? = null,
    val created: Long? = null,
    val objectType: String? = null,
)

/**
 * Parsed model catalog.
 *
 * Accepted shapes, because "OpenAI-compatible" providers differ here:
 *
 * - `{"object":"list","data":[{"id":...}, ...]}` (OpenAI, xAI, most gateways)
 * - `{"models":[{"id":...}, ...]}` (Ollama-style gateways)
 * - a bare array `[{"id":...}, ...]`
 * - a single model object `{"id":..., "object":"model"}`
 * - entries that are plain strings, `["model-a","model-b"]`
 *
 * Entries without a non-blank id are skipped, and duplicate ids collapse to
 * their first occurrence (a picker must not show the same model twice).
 * Unknown fields on an entry are ignored.
 */
data class ModelCatalog(val models: List<ModelInfo>) {
    companion object {
        fun parse(text: String): ModelCatalog = parse(parseJson(text))

        fun parse(root: JsonValue): ModelCatalog {
            val raw: List<JsonValue> = when (root) {
                is JsonValue.Arr -> root.items
                is JsonValue.Obj -> when {
                    root["data"] is JsonValue.Arr -> root["data"].asArray().orEmpty()
                    root["models"] is JsonValue.Arr -> root["models"].asArray().orEmpty()
                    root["data"] != null -> listOf(root["data"]!!)
                    root["models"] != null -> listOf(root["models"]!!)
                    root["id"] != null -> listOf(root)
                    else -> emptyList()
                }
                else -> throw JsonParseException("model catalog must be an object or array")
            }
            val models = raw.mapNotNull(::modelOf).distinctBy { it.id }
            return ModelCatalog(models)
        }

        private fun modelOf(entry: JsonValue): ModelInfo? {
            if (entry is JsonValue.Str) {
                return entry.value.takeIf { it.isNotBlank() }?.let { ModelInfo(it) }
            }
            if (entry !is JsonValue.Obj) return null
            val id = entry["id"].asString()?.takeIf { it.isNotBlank() } ?: return null
            return ModelInfo(
                id = id,
                ownedBy = entry["owned_by"].asString(),
                created = entry["created"].asLong(),
                objectType = entry["object"].asString(),
            )
        }
    }
}
