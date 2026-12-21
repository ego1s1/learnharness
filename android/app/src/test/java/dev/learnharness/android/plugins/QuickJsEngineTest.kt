package dev.learnharness.android.plugins

import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM contract test for [QuickJsEngine].
 *
 * `libquickjs.so` is an Android arm64 library, so this test never calls
 * [QuickJsEngine.eval] or [QuickJsEngine.nativeVersion]: the JVM has nothing to
 * load and the call would fail with UnsatisfiedLinkError. It inspects the
 * compiled API shape instead, which is the part the Kotlin wrapper owns.
 */
class QuickJsEngineTest {
    private val engineClass = QuickJsEngine::class.java

    @Test
    fun `eval takes a String and returns a String`() {
        val eval = engineClass.getDeclaredMethod("eval", String::class.java)

        assertEquals(String::class.java, eval.returnType)
        assertTrue("eval declares no checked exceptions", eval.exceptionTypes.isEmpty())
    }

    @Test
    fun `nativeVersion takes no arguments and returns a String`() {
        val version = engineClass.getDeclaredMethod("nativeVersion")

        assertEquals(String::class.java, version.returnType)
        assertEquals(0, version.parameterCount)
        assertTrue(
            "nativeVersion declares no checked exceptions",
            version.exceptionTypes.isEmpty(),
        )
    }

    @Test
    fun `engine is a Kotlin object`() {
        val instance = engineClass.getDeclaredField("INSTANCE")

        assertTrue(Modifier.isStatic(instance.modifiers))
        assertTrue(Modifier.isPublic(instance.modifiers))
    }

    @Test
    fun `engine lives in the plugins package`() {
        assertEquals("dev.learnharness.android.plugins", engineClass.packageName)
    }
}
