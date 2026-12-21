package dev.learnharness.android.providers

import dev.learnharness.core.ports.AuthStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import learnharness.contracts.ServerEvent
import learnharness.providers.catalog.ModelInfo
import learnharness.providers.catalog.OpenAiModelCatalogClient
import learnharness.providers.events.ProviderEventMapper
import learnharness.providers.events.ProviderNotification
import learnharness.providers.openai.ChatCompletionRequest
import learnharness.providers.openai.OkHttpTransport
import learnharness.providers.openai.OpenAiChatClient
import learnharness.providers.openai.OpenAiConfig
import okhttp3.OkHttpClient

/**
 * Builds OpenAI-compatible chat and catalog clients for one resolved provider.
 *
 * The key is resolved once per [connect] and held privately by
 * [ProviderConnection.Ready]; it is never a field of a request and never
 * printed. The [OkHttpClient] is caller-owned so the app can share one pool
 * (and tests can inject a fake interceptor chain).
 */
class ChatProviderFactory(
	private val resolver: ProviderConfigResolver = ProviderConfigResolver(),
	private val httpClient: OkHttpClient = OkHttpClient(),
) {
	/**
	 * Resolve [providerId] and wire both clients, or report why not.
	 * Never throws for a missing key or unknown provider.
	 */
	fun connect(
		providerId: String,
		authVars: Map<String, String>,
		baseUrlOverride: String? = null,
	): ProviderConnection =
		when (val resolved = resolver.resolve(providerId, authVars, baseUrlOverride)) {
			is ProviderConfigResult.Resolved -> {
				val config = OpenAiConfig(resolved.baseUrl)
				ProviderConnection.Ready(
					providerId = resolved.providerId,
					baseUrl = resolved.baseUrl,
					envVar = resolved.envVar,
					apiKey = resolved.apiKey,
					chatClient = OpenAiChatClient(OkHttpTransport(config, httpClient)),
					catalogClient = OpenAiModelCatalogClient(config, httpClient),
				)
			}
			else -> ProviderConnection.Unavailable(providerId, resolved)
		}

	/** The port-flavored overload: read the auth map through [AuthStore]. */
	suspend fun connect(
		providerId: String,
		auth: AuthStore,
		baseUrlOverride: String? = null,
	): ProviderConnection = connect(providerId, auth.authVars(), baseUrlOverride)
}

/** Result of [ChatProviderFactory.connect]. */
sealed interface ProviderConnection {
	val providerId: String

	/** A usable provider: both clients are wired to the resolved endpoint. */
	class Ready internal constructor(
		override val providerId: String,
		val baseUrl: String,
		/** The env-var name the key came from. */
		val envVar: String,
		private val apiKey: String,
		val chatClient: OpenAiChatClient,
		val catalogClient: OpenAiModelCatalogClient,
	) : ProviderConnection {
		/** Never print the credential. */
		override fun toString(): String =
			"Ready(providerId=$providerId, baseUrl=$baseUrl, envVar=$envVar)"

		/**
		 * One chat turn as app events.
		 *
		 * The provider stream is first decoded into provider-level events by
		 * [OpenAiChatClient], then folded into the notification vocabulary by
		 * the existing [ProviderEventMapper] (one mapper instance per turn),
		 * then bridged into the PR-2 contracts events the UI and bus consume.
		 * Backlog: the mapper collapses a failed stream into `turn-settled`;
		 * the failure text itself is not part of the app vocabulary.
		 */
		fun stream(request: ChatCompletionRequest, chatId: String): Flow<ServerEvent> = flow {
			// One mapper per COLLECTION, not per flow object: the flow is cold
			// and may be collected again (retry, preview), and the mapper is a
			// one-turn state machine that settles forever after the first run.
			val mapper = ProviderEventMapper(chatId)
			chatClient.stream(request, apiKey).collect { event ->
				for (notification in mapper.map(event)) emit(notification.toServerEvent())
			}
		}

		/** `GET /models` with the same resolved key and endpoint. */
		suspend fun catalog(): List<ModelInfo> = catalogClient.fetch(apiKey)
	}

	/** No client was built; [reason] says exactly why. */
	data class Unavailable(
		override val providerId: String,
		val reason: ProviderConfigResult,
	) : ProviderConnection
}

/**
 * The app-vocabulary bridge: the provider mapper speaks its own mirror of
 * `src/core/events.ts`; `learnharness.contracts.ServerEventType` is the app's
 * single copy, so the two are joined here in one exhaustively-checked place.
 */
private fun ProviderNotification.toServerEvent(): ServerEvent = when (this) {
	is ProviderNotification.TurnStarted -> ServerEvent.TurnStarted(chatId)
	is ProviderNotification.TurnSettled -> ServerEvent.TurnSettled(chatId)
	is ProviderNotification.RecordChanged -> ServerEvent.RecordChanged(chatId)
	is ProviderNotification.JobsChanged -> ServerEvent.JobsChanged(chatId)
}
