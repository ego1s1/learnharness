package dev.learnharness.android.providers

/**
 * Provider key and endpoint resolution for the Android port.
 *
 * The desktop app identifies model providers by pi-ai's provider id and keeps
 * their credentials in one flat auth map `{ENV_VAR: value}` (`auth.json`;
 * `src/store/auth.ts`). Android stores the same map behind the AuthStore port,
 * so resolution here is a pure lookup by the SAME env-var names pi-ai reads,
 * mirroring `src/core/auth-keys.ts` (`AUTH_PROVIDER_KEYS`). A provider that
 * shares one env var with a sibling keeps its own row, and the Qwen Token Plan
 * rows keep their old shared key as a fallback.
 *
 * Base URLs are filled only where this tree has evidence (the source is named
 * beside each entry). A provider whose key resolves but whose endpoint is not
 * known yet reports [ProviderConfigResult.NoBaseUrl] instead of guessing a
 * URL; callers may pass an explicit override (custom endpoints do exactly
 * that). Missing keys are a result, never an exception.
 */
data class ProviderEndpoint(
	val id: String,
	val envVar: String,
	val legacyEnvVar: String? = null,
	/** OpenAI-compatible root, no trailing slash. Null until known. */
	val baseUrl: String? = null,
)

/**
 * The pi-ai provider table as this build understands it.
 *
 * Every env-var name is copied from `src/core/auth-keys.ts`; keep the two in
 * lockstep when pi-ai adds or renames a provider key. Endpoint evidence:
 *
 * - openai: `OpenAiConfig`'s default (`learnharness/providers/openai/Transport.kt`)
 * - openrouter: `tests/provider-neutral-agents.test.ts` (`/api/v1/chat/completions`)
 * - groq: `src/server/batch-stt.ts` (`/openai/v1/audio/transcriptions`)
 * - deepseek: `src/server/search.ts` (`/v1/tools/search`)
 * - xai: `tests/remote-model-catalog.test.ts` (`https://api.x.ai/v1`)
 * - baseten: `tests/remote-model-catalog.test.ts` (`https://inference.baseten.co/v1`)
 * - opencode-go: `tests/provider-neutral-agents.test.ts` (`/inference/go/openai/v1/chat/completions`)
 *
 * The custom endpoint is not a pi-ai built-in: its key env var is
 * `CUSTOM_OPENAI_API_KEY` (`src/core/auth-keys.ts`) and its base URL always
 * comes from the caller because it is user-configured.
 */
val PROVIDER_ENDPOINTS: List<ProviderEndpoint> = listOf(
	ProviderEndpoint("ant-ling", "ANT_LING_API_KEY"),
	ProviderEndpoint("anthropic", "ANTHROPIC_API_KEY"),
	ProviderEndpoint("baseten", "BASETEN_API_KEY", baseUrl = "https://inference.baseten.co/v1"),
	ProviderEndpoint("cerebras", "CEREBRAS_API_KEY"),
	ProviderEndpoint("custom", "CUSTOM_OPENAI_API_KEY"),
	ProviderEndpoint("deepseek", "DEEPSEEK_API_KEY", baseUrl = "https://api.deepseek.com/v1"),
	ProviderEndpoint("fireworks", "FIREWORKS_API_KEY"),
	ProviderEndpoint("google", "GEMINI_API_KEY"),
	ProviderEndpoint("groq", "GROQ_API_KEY", baseUrl = "https://api.groq.com/openai/v1"),
	ProviderEndpoint("huggingface", "HF_TOKEN"),
	ProviderEndpoint("kimi-coding", "KIMI_API_KEY"),
	ProviderEndpoint("meta", "META_API_KEY"),
	ProviderEndpoint("minimax", "MINIMAX_API_KEY"),
	ProviderEndpoint("minimax-cn", "MINIMAX_CN_API_KEY"),
	ProviderEndpoint("mistral", "MISTRAL_API_KEY"),
	ProviderEndpoint("moonshotai", "MOONSHOT_API_KEY"),
	ProviderEndpoint("moonshotai-cn", "MOONSHOT_API_KEY"),
	ProviderEndpoint("nvidia", "NVIDIA_API_KEY"),
	ProviderEndpoint("openai", "OPENAI_API_KEY", baseUrl = "https://api.openai.com/v1"),
	ProviderEndpoint("opencode", "OPENCODE_API_KEY"),
	ProviderEndpoint("opencode-go", "OPENCODE_API_KEY", baseUrl = "https://opencode.ai/inference/go/openai/v1"),
	ProviderEndpoint("openrouter", "OPENROUTER_API_KEY", baseUrl = "https://openrouter.ai/api/v1"),
	ProviderEndpoint("qwen-token-plan", "QWEN_TOKEN_PLAN_TEAM_API_KEY", legacyEnvVar = "QWEN_TOKEN_PLAN_API_KEY"),
	ProviderEndpoint("qwen-token-plan-cn", "QWEN_TOKEN_PLAN_TEAM_CN_API_KEY", legacyEnvVar = "QWEN_TOKEN_PLAN_CN_API_KEY"),
	ProviderEndpoint("qwen-token-plan-individual", "QWEN_TOKEN_PLAN_INDIVIDUAL_API_KEY", legacyEnvVar = "QWEN_TOKEN_PLAN_API_KEY"),
	ProviderEndpoint("qwen-token-plan-individual-cn", "QWEN_TOKEN_PLAN_INDIVIDUAL_CN_API_KEY", legacyEnvVar = "QWEN_TOKEN_PLAN_CN_API_KEY"),
	ProviderEndpoint("radius", "RADIUS_API_KEY"),
	ProviderEndpoint("together", "TOGETHER_API_KEY"),
	ProviderEndpoint("typesafe", "TYPESAFE_API_KEY"),
	ProviderEndpoint("vercel-ai-gateway", "AI_GATEWAY_API_KEY"),
	ProviderEndpoint("xai", "XAI_API_KEY", baseUrl = "https://api.x.ai/v1"),
	ProviderEndpoint("xiaomi", "XIAOMI_API_KEY"),
	ProviderEndpoint("xiaomi-token-plan-ams", "XIAOMI_TOKEN_PLAN_AMS_API_KEY"),
	ProviderEndpoint("xiaomi-token-plan-cn", "XIAOMI_TOKEN_PLAN_CN_API_KEY"),
	ProviderEndpoint("xiaomi-token-plan-sgp", "XIAOMI_TOKEN_PLAN_SGP_API_KEY"),
	ProviderEndpoint("zai", "ZAI_API_KEY"),
	ProviderEndpoint("zai-coding-cn", "ZAI_CODING_CN_API_KEY"),
)

/** What resolving one provider produced. Credentials appear only in [Resolved]. */
sealed interface ProviderConfigResult {
	/** Key and endpoint both known; ready to build a client. */
	data class Resolved(
		val providerId: String,
		/** The env-var name the key actually came from (legacy fallback included). */
		val envVar: String,
		val baseUrl: String,
		val apiKey: String,
	) : ProviderConfigResult {
		/** Never print the credential. */
		override fun toString(): String =
			"Resolved(providerId=$providerId, envVar=$envVar, baseUrl=$baseUrl, apiKey=[redacted])"
	}

	/** The provider is known but neither its key nor its legacy key is set. */
	data class MissingKey(val providerId: String, val envVar: String) : ProviderConfigResult

	/** The key may be present, but this build has no endpoint for the provider.
	 *  [supplied] is the rejected override, when one was given. */
	data class NoBaseUrl(val providerId: String, val supplied: String? = null) : ProviderConfigResult

	/** No provider with this id exists in [PROVIDER_ENDPOINTS]. */
	data class UnknownProvider(val providerId: String) : ProviderConfigResult
}

/** Pure resolution over the auth map; holds no credential between calls. */
class ProviderConfigResolver(
	endpoints: List<ProviderEndpoint> = PROVIDER_ENDPOINTS,
) {
	private val byId: Map<String, ProviderEndpoint> = endpoints.associateBy { it.id }

	/**
	 * Resolve [providerId] against the flat auth map.
	 *
	 * [baseUrlOverride] wins over the table when it is a non-blank http(s) URL
	 * (the custom endpoint's only source). Trailing slashes are dropped so
	 * `OpenAiConfig` never builds a double slash.
	 */
	fun resolve(
		providerId: String,
		authVars: Map<String, String>,
		baseUrlOverride: String? = null,
	): ProviderConfigResult {
		val endpoint = byId[providerId] ?: return ProviderConfigResult.UnknownProvider(providerId)
		val primary = authVars[endpoint.envVar]?.takeIf { it.isNotBlank() }
		val legacyPair = endpoint.legacyEnvVar?.let { name ->
			authVars[name]?.takeIf { it.isNotBlank() }?.let { name to it }
		}
		val (envVar, apiKey) = when {
			primary != null -> endpoint.envVar to primary
			legacyPair != null -> legacyPair
			else -> return ProviderConfigResult.MissingKey(providerId, endpoint.envVar)
		}
		// A blank override means "no override", not "use the empty URL".
		val override = normalizeBaseUrl(baseUrlOverride)
		val baseUrl = override ?: endpoint.baseUrl ?: return ProviderConfigResult.NoBaseUrl(providerId)
		if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
			return ProviderConfigResult.NoBaseUrl(providerId, baseUrl)
		}
		return ProviderConfigResult.Resolved(providerId, envVar, baseUrl, apiKey)
	}
}

private fun normalizeBaseUrl(raw: String?): String? {
	val trimmed = raw?.trim()?.trimEnd('/') ?: return null
	return trimmed.takeIf { it.isNotEmpty() }
}
