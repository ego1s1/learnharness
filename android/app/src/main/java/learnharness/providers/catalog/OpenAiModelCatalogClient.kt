package learnharness.providers.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import learnharness.providers.openai.OpenAiConfig
import learnharness.providers.openai.ProviderHttpException
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches `GET /models`. The API key is a per-call parameter, held only in the
 * local request; this class persists nothing.
 *
 * Suspending and IO-dispatched because Android must never block its main
 * thread on a socket.
 */
class OpenAiModelCatalogClient(
    private val config: OpenAiConfig = OpenAiConfig(),
    private val client: OkHttpClient = OkHttpClient(),
) {
    suspend fun fetch(apiKey: String): List<ModelInfo> = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) { "apiKey must not be blank" }
        val request = Request.Builder()
            .url(config.modelsUrl)
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ProviderHttpException(response.code, body)
            ModelCatalog.parse(body).models
        }
    }
}
