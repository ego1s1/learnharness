package dev.learnharness.android.persistence

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

/** Read-only access to tests/fixtures/golden-data (real user data). */
object GoldenFixtures {
    val root: File by lazy {
        val configured = System.getProperty("learnharness.goldenDataDir")
        val dir = if (configured != null) {
            File(configured)
        } else {
            var candidate = File(System.getProperty("user.dir") ?: ".")
            while (!File(candidate, "tests/fixtures/golden-data").isDirectory) {
                candidate = candidate.parentFile ?: break
            }
            File(candidate, "tests/fixtures/golden-data")
        }
        check(dir.isDirectory) { "golden fixture directory not found: $dir" }
        dir
    }

    fun settingsText(): String = File(root, "settings.json").readText()

    fun settings(): JsonObject = Json.parseToJsonElement(settingsText()).jsonObject

    fun chatFiles(): List<File> =
        File(root, "chats").listFiles().orEmpty()
            .filter { it.isFile && it.extension == "json" }
            .sortedBy { it.name }

    fun chat(name: String): JsonObject {
        val file = chatFiles().firstOrNull { it.name == "$name.json" }
            ?: error("no golden chat fixture named $name")
        return Json.parseToJsonElement(file.readText()).jsonObject
    }
}
