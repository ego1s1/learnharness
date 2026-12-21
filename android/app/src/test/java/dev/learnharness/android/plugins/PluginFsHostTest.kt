package dev.learnharness.android.plugins

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * JVM tests for the sandbox filesystem host. They run against real temporary
 * directories; the native bridge is not involved.
 */
class PluginFsHostTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var root: File

    @Before
    fun setUp() {
        root = temporary.newFolder("sandbox")
        PluginFsHost.configure(root)
    }

    @Test
    fun writeThenReadRoundTripsUtf8AndCreatesParents() {
        assertTrue(PluginFsHost.write("notes/héllo.txt", "héllo ✓\nsecond line"))

        assertEquals("héllo ✓\nsecond line", PluginFsHost.read("notes/héllo.txt"))
        assertTrue(root.resolve("notes/héllo.txt").isFile)
    }

    @Test
    fun readOfAMissingPathIsNull() {
        assertNull(PluginFsHost.read("missing.txt"))
    }

    @Test
    fun writeOverwritesAndReadOfADirectoryIsNull() {
        assertTrue(PluginFsHost.write("file.txt", "first"))
        assertTrue(PluginFsHost.write("file.txt", "second"))
        assertEquals("second", PluginFsHost.read("file.txt"))

        assertTrue(root.resolve("folder").mkdirs())
        assertNull(PluginFsHost.read("folder"))
    }

    @Test
    fun absolutePathsAreRejected() {
        val outside = temporary.newFile("outside.txt")

        assertNull(PluginFsHost.read(outside.absolutePath))
        assertFalse(PluginFsHost.write(outside.absolutePath, "clobbered"))
        assertFalse(PluginFsHost.exists(outside.absolutePath))
        assertFalse(PluginFsHost.delete(outside.absolutePath))
        assertEquals("", outside.readText())
    }

    @Test
    fun parentTraversalIsRejected() {
        val outside = temporary.newFile("outside.txt")

        assertNull(PluginFsHost.read("../outside.txt"))
        assertFalse(PluginFsHost.write("../escaped.txt", "x"))
        assertFalse(PluginFsHost.exists("../outside.txt"))
        assertFalse(PluginFsHost.delete("../outside.txt"))

        assertTrue(outside.isFile)
        assertFalse(temporary.root.resolve("escaped.txt").exists())
    }

    @Test
    fun nestedTraversalIsRejected() {
        val outside = temporary.newFile("outside.txt")

        assertNull(PluginFsHost.read("nested/../../outside.txt"))
        assertFalse(PluginFsHost.write("nested/../../escaped.txt", "x"))
        assertTrue(outside.isFile)
        assertFalse(temporary.root.resolve("escaped.txt").exists())
    }

    @Test
    fun sandboxRootItselfIsNotAddressable() {
        assertNull(PluginFsHost.read(""))
        assertNull(PluginFsHost.read("."))
        assertFalse(PluginFsHost.delete(""))
        assertTrue(root.isDirectory)
    }

    @Test
    fun existsDeleteAndDeleteOfMissing() {
        assertTrue(PluginFsHost.write("gone.txt", "x"))
        assertTrue(PluginFsHost.exists("gone.txt"))

        assertTrue(PluginFsHost.delete("gone.txt"))
        assertFalse(PluginFsHost.exists("gone.txt"))
        assertFalse(PluginFsHost.delete("gone.txt"))
    }

    @Test
    fun sha256MatchesKnownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            PluginFsHost.sha256Hex(""),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            PluginFsHost.sha256Hex("abc"),
        )
        // UTF-8, not UTF-16: "é" is the two bytes c3 a9.
        assertEquals(
            "4a99557e4033c3539de2eb65472017cad5f9557f7a0625a09f1c3f6e2ba69c4c",
            PluginFsHost.sha256Hex("é"),
        )
    }

    @Test
    fun uuidHasCanonicalV4ShapeAndVaries() {
        val uuid = PluginFsHost.randomUUID()

        assertTrue(
            "unexpected UUID shape: $uuid",
            uuid.matches(
                Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"),
            ),
        )
        assertNotEquals(uuid, PluginFsHost.randomUUID())
    }
}
