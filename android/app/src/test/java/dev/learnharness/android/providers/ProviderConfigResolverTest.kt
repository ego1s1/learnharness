package dev.learnharness.android.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Key/endpoint resolution against the auth map. Every credential here is a
 * synthetic fixture; nothing reads the environment.
 */
class ProviderConfigResolverTest {

    private val resolver = ProviderConfigResolver()
    private val openAiKey = "sk-test-0123456789abcdef"

    // ─── key resolution ──────────────────────────────────────────────────

    @Test
    fun resolvesTheProviderEnvVarAndEndpoint() {
        val resolved = resolver.resolve("openai", mapOf("OPENAI_API_KEY" to openAiKey))
            as ProviderConfigResult.Resolved

        assertEquals("openai", resolved.providerId)
        assertEquals("OPENAI_API_KEY", resolved.envVar)
        assertEquals(openAiKey, resolved.apiKey)
        assertEquals("https://api.openai.com/v1", resolved.baseUrl)
    }

    @Test
    fun aMissingKeyIsAResultNotAnException() {
        assertEquals(
            ProviderConfigResult.MissingKey("openai", "OPENAI_API_KEY"),
            resolver.resolve("openai", emptyMap()),
        )
    }

    @Test
    fun aBlankValueCountsAsMissing() {
        assertEquals(
            ProviderConfigResult.MissingKey("openrouter", "OPENROUTER_API_KEY"),
            resolver.resolve("openrouter", mapOf("OPENROUTER_API_KEY" to "   ")),
        )
    }

    @Test
    fun unrelatedAuthEntriesDoNotSatisfyAProvider() {
        val result = resolver.resolve(
            "deepseek",
            mapOf("OPENAI_API_KEY" to openAiKey, "TAVILY_API_KEY" to "tvly-test-fixture"),
        )
        assertEquals(ProviderConfigResult.MissingKey("deepseek", "DEEPSEEK_API_KEY"), result)
    }

    @Test
    fun theLegacyEnvVarIsAFallback() {
        val resolved = resolver.resolve(
            "qwen-token-plan-individual",
            mapOf("QWEN_TOKEN_PLAN_API_KEY" to "qwen-legacy-fixture"),
            // No endpoint is known for this provider yet; the override keeps
            // this test about the key fallback alone.
            baseUrlOverride = "https://qwen.example/v1",
        ) as ProviderConfigResult.Resolved

        assertEquals("QWEN_TOKEN_PLAN_API_KEY", resolved.envVar)
        assertEquals("qwen-legacy-fixture", resolved.apiKey)
    }

    @Test
    fun thePrimaryEnvVarWinsOverTheLegacyOne() {
        val resolved = resolver.resolve(
            "qwen-token-plan-individual",
            mapOf(
                "QWEN_TOKEN_PLAN_INDIVIDUAL_API_KEY" to "qwen-primary-fixture",
                "QWEN_TOKEN_PLAN_API_KEY" to "qwen-legacy-fixture",
            ),
            baseUrlOverride = "https://qwen.example/v1",
        ) as ProviderConfigResult.Resolved

        assertEquals("QWEN_TOKEN_PLAN_INDIVIDUAL_API_KEY", resolved.envVar)
        assertEquals("qwen-primary-fixture", resolved.apiKey)
    }

    @Test
    fun anUnknownProviderIsNamedInTheResult() {
        assertEquals(
            ProviderConfigResult.UnknownProvider("no-such-provider"),
            resolver.resolve("no-such-provider", mapOf("OPENAI_API_KEY" to openAiKey)),
        )
    }

    @Test
    fun aKnownKeyWithoutAnEndpointDoesNotGuessAUrl() {
        assertEquals(
            ProviderConfigResult.NoBaseUrl("together"),
            resolver.resolve("together", mapOf("TOGETHER_API_KEY" to "together-fixture-key")),
        )
    }

    // ─── base URL resolution ────────────────────────────────────────────

    @Test
    fun anOverrideWinsAndIsNormalized() {
        val resolved = resolver.resolve(
            "openai",
            mapOf("OPENAI_API_KEY" to openAiKey),
            baseUrlOverride = "  https://proxy.example/v1/  ",
        ) as ProviderConfigResult.Resolved
        assertEquals("https://proxy.example/v1", resolved.baseUrl)
    }

    @Test
    fun theTableEntryIsUsedWithoutAnOverride() {
        val resolved = resolver.resolve(
            "openrouter",
            mapOf("OPENROUTER_API_KEY" to "sk-or-test-fixture"),
        ) as ProviderConfigResult.Resolved
        assertEquals("https://openrouter.ai/api/v1", resolved.baseUrl)
    }

    @Test
    fun theCustomEndpointRequiresACallerSuppliedBaseUrl() {
        val auth = mapOf("CUSTOM_OPENAI_API_KEY" to "custom-fixture-key")

        assertEquals(
            ProviderConfigResult.NoBaseUrl("custom"),
            resolver.resolve("custom", auth),
        )

        val resolved = resolver.resolve("custom", auth, "http://10.0.2.2:8080/v1")
            as ProviderConfigResult.Resolved
        assertEquals("http://10.0.2.2:8080/v1", resolved.baseUrl)
        assertEquals("CUSTOM_OPENAI_API_KEY", resolved.envVar)
    }

    @Test
    fun aBlankOverrideFallsBackToTheTableEntry() {
        val resolved = resolver.resolve(
            "openai",
            mapOf("OPENAI_API_KEY" to openAiKey),
            baseUrlOverride = "   ",
        ) as ProviderConfigResult.Resolved
        assertEquals("https://api.openai.com/v1", resolved.baseUrl)
    }

    @Test
    fun aNonHttpOverrideIsReportedNotThrown() {
        assertEquals(
            ProviderConfigResult.NoBaseUrl("openai", "proxy.example/v1"),
            resolver.resolve(
                "openai",
                mapOf("OPENAI_API_KEY" to openAiKey),
                baseUrlOverride = "proxy.example/v1",
            ),
        )
    }

    // ─── credential hygiene ─────────────────────────────────────────────

    @Test
    fun theResolvedSummaryRedactsTheKey() {
        val resolved = resolver.resolve("openai", mapOf("OPENAI_API_KEY" to openAiKey))
            as ProviderConfigResult.Resolved
        val printed = resolved.toString()

        assertTrue(printed.contains("[redacted]"))
        assertFalse(printed.contains(openAiKey))
    }
}
