package dev.learnharness.android.plugins

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/**
 * Host side of the QuickJS sandbox bridge.
 *
 * The native engine installs `__lhFsRead`, `__lhFsWrite`, `__lhFsExists`,
 * `__lhFsDelete`, `__lhSha256Hex` and `__lhRandomUUID` as globals and forwards
 * each call to the matching static method here. Every path is resolved against
 * the sandbox root set by [configure]: absolute paths, `..` segments and
 * symlinks that leave the root are rejected, and a missing root rejects
 * everything.
 *
 * Failures are reported through the return value (`null`/`false`), never as
 * exceptions, because the JNI bridge turns a thrown exception into the same
 * fallback and clears it. The methods are `@JvmStatic` because the native side
 * looks them up with `GetStaticMethodID` on this object's class.
 */
object PluginFsHost {
    @Volatile
    private var sandboxRoot: File? = null

    /** Points the sandbox at [root]; a later call replaces the previous root. */
    fun configure(root: File) {
        sandboxRoot = root.absoluteFile
    }

    /** Reads a UTF-8 text file, or returns `null` when it is missing or unreadable. */
    @JvmStatic
    fun read(path: String): String? {
        val file = resolve(path) ?: return null
        return try {
            if (file.isFile) file.readText(Charsets.UTF_8) else null
        } catch (_: IOException) {
            null
        }
    }

    /** Writes UTF-8 text, creating parent directories, and reports success. */
    @JvmStatic
    fun write(path: String, text: String): Boolean {
        val file = resolve(path) ?: return false
        return try {
            file.parentFile?.mkdirs()
            file.writeText(text, Charsets.UTF_8)
            true
        } catch (_: IOException) {
            false
        }
    }

    /** Whether the path exists inside the sandbox. */
    @JvmStatic
    fun exists(path: String): Boolean = resolve(path)?.exists() == true

    /** Deletes a file or empty directory, reporting whether anything was removed. */
    @JvmStatic
    fun delete(path: String): Boolean {
        val file = resolve(path) ?: return false
        return try {
            file.delete()
        } catch (_: SecurityException) {
            false
        }
    }

    /** Lowercase hex SHA-256 of the UTF-8 bytes of [text]. */
    @JvmStatic
    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> (byte.toInt() and 0xFF).toString(16).padStart(2, '0') }

    /** A random RFC 4122 version 4 UUID in canonical form. */
    @JvmStatic
    fun randomUUID(): String = UUID.randomUUID().toString()

    /**
     * Maps [path] to a canonical file under the sandbox root, or returns `null`
     * when the sandbox is unconfigured, the path is absolute, contains a `..`
     * segment, names the root itself, or resolves (through `..` or a symlink)
     * outside the root.
     */
    private fun resolve(path: String): File? {
        val root = sandboxRoot ?: return null
        if (path.isEmpty()) return null

        val relative = File(path)
        if (relative.isAbsolute) return null
        if (path.split('/', '\\').any { it == ".." }) return null

        val canonicalRoot = try {
            root.canonicalFile
        } catch (_: IOException) {
            return null
        }
        val candidate = try {
            File(canonicalRoot, path).canonicalFile
        } catch (_: IOException) {
            return null
        }
        if (candidate == canonicalRoot) return null
        if (!candidate.path.startsWith(canonicalRoot.path + File.separator)) return null
        return candidate
    }
}
