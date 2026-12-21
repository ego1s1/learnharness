package dev.learnharness.android.session

import dev.learnharness.android.providers.ProviderConfigResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import learnharness.contracts.ChatSettings
import learnharness.contracts.ModelRef
import learnharness.contracts.ThinkingLevel
import learnharness.providers.catalog.ModelInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * ModelPickerState against a scripted [ModelCatalogSource] - no HTTP, no
 * factory clients. The scope is one dispatcher thread, the same confinement
 * the production holder gets from the main thread.
 */
class ModelPickerStateTest {
    private lateinit var dispatcher: ExecutorCoroutineDispatcher
    private lateinit var scope: CoroutineScope

    private val alpha = ModelInfo("alpha")
    private val beta = ModelInfo("beta", ownedBy = "vendor")
    private val zeta = ModelInfo("zeta")

    @Before
    fun setUp() {
        dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        scope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After
    fun tearDown() {
        scope.cancel()
        dispatcher.close()
    }

    // ─── catalog states ────────────────────────────────────────────────

    @Test
    fun readyDedupesSortsAndKeepsTheStoredSelection() = runBlocking {
        val source = FakeCatalogSource {
            ModelCatalogResult.Models(
                listOf(zeta, alpha, zeta.copy(ownedBy = "duplicate"), ModelInfo("   "), beta),
            )
        }
        val picker = picker(source, initialSettings = ChatSettings(model = ModelRef(PROVIDER, "zeta")))

        picker.load()

        val ui = picker.state.await { it.catalog is ModelCatalogState.Ready }
        assertEquals(listOf("alpha", "beta", "zeta"), ui.models.map { it.id })
        // First occurrence wins: the duplicate's owner never replaces it.
        assertNull(ui.models.single { it.id == "zeta" }.ownedBy)
        assertEquals(ModelRef(PROVIDER, "zeta"), ui.selection)
        assertTrue(ui.isSelected(zeta))
        assertFalse(ui.isSelected(alpha))
        assertEquals(listOf(PROVIDER), source.calls)
    }

    @Test
    fun anEmptyCatalogIsReadyAndDrawsNoGroups() = runBlocking {
        val picker = picker(FakeCatalogSource { ModelCatalogResult.Models(emptyList()) })

        picker.load()

        val ui = picker.state.await { it.catalog is ModelCatalogState.Ready }
        assertTrue(ui.models.isEmpty())
        assertTrue(ui.groups.isEmpty())
    }

    @Test
    fun unavailableCarriesTheProviderReasonAndKeepsTheSelection() = runBlocking {
        val reason = ProviderConfigResult.MissingKey(PROVIDER, "OPENAI_API_KEY")
        val picker = picker(
            FakeCatalogSource { ModelCatalogResult.Unavailable(reason) },
            initialSettings = ChatSettings(model = ModelRef(PROVIDER, "alpha")),
        )

        picker.load()

        val ui = picker.state.await { it.catalog is ModelCatalogState.Unavailable }
        val unavailable = ui.catalog as ModelCatalogState.Unavailable
        assertEquals(reason, unavailable.reason)
        assertTrue(unavailable.message.contains("OPENAI_API_KEY"))
        assertEquals(ModelRef(PROVIDER, "alpha"), ui.selection)
    }

    @Test
    fun anUnknownProviderIsUnavailableWithItsOwnReason() = runBlocking {
        val reason = ProviderConfigResult.UnknownProvider("no-such-provider")
        val picker = picker(FakeCatalogSource { ModelCatalogResult.Unavailable(reason) })

        picker.load()

        val ui = picker.state.await { it.catalog is ModelCatalogState.Unavailable }
        assertEquals(reason, (ui.catalog as ModelCatalogState.Unavailable).reason)
    }

    @Test
    fun aThrownLoadBecomesFailedWithItsMessage() = runBlocking {
        val picker = picker(FakeCatalogSource { throw IllegalStateException("catalog exploded") })

        picker.load()

        val ui = picker.state.await { it.catalog is ModelCatalogState.Failed }
        assertEquals("catalog exploded", (ui.catalog as ModelCatalogState.Failed).message)
    }

    // ─── search and grouping ──────────────────────────────────────────

    @Test
    fun theQueryFiltersByFuzzyMatchOverIdAndOwner() = runBlocking {
        val picker = picker(FakeCatalogSource { ModelCatalogResult.Models(listOf(alpha, beta, zeta)) })
        picker.load()
        picker.state.await { it.catalog is ModelCatalogState.Ready }

        picker.setQuery("bet")

        assertEquals(listOf("beta"), picker.state.value.visibleModels.map { it.id })

        picker.setQuery("ven")

        assertEquals(listOf("beta"), picker.state.value.visibleModels.map { it.id })

        picker.setQuery("no-such-model")

        assertTrue(picker.state.value.visibleModels.isEmpty())
        // A no-match search is not an error: the catalog stays loaded.
        assertTrue(picker.state.value.catalog is ModelCatalogState.Ready)
    }

    @Test
    fun groupsSortOwnersAlphabeticallyWithUnownedLast() = runBlocking {
        val picker = picker(FakeCatalogSource {
            ModelCatalogResult.Models(
                listOf(
                    ModelInfo("z-unowned"),
                    ModelInfo("z-vendor", ownedBy = "zeta-vendor"),
                    ModelInfo("a-vendor", ownedBy = "alpha-vendor"),
                ),
            )
        })
        picker.load()

        val ui = picker.state.await { it.catalog is ModelCatalogState.Ready }

        assertEquals(listOf("alpha-vendor", "zeta-vendor", UNOWNED_GROUP_LABEL), ui.groups.map { it.label })
        assertEquals(listOf("z-unowned"), ui.groups.last().models.map { it.id })
    }

    // ─── selection persistence ────────────────────────────────────────

    @Test
    fun aPickSavesTheModelIdInChatSettingsAndKeepsTheThinkingLevel() = runBlocking {
        val saved = CompletableDeferred<ChatSettings>()
        val picker = ModelPickerState(
            providerId = PROVIDER,
            catalogSource = FakeCatalogSource { ModelCatalogResult.Models(listOf(alpha, beta)) },
            initialSettings = ChatSettings(thinkingLevel = ThinkingLevel.HIGH),
            persistSettings = { saved.complete(it) },
            scope = scope,
        )
        picker.load()
        picker.state.await { it.catalog is ModelCatalogState.Ready }

        picker.select("beta")

        val settings = withTimeout(5_000) { saved.await() }
        assertEquals(ModelRef(PROVIDER, "beta"), settings.model)
        assertEquals("beta", settings.model?.id)
        assertEquals(ThinkingLevel.HIGH, settings.thinkingLevel)
        assertEquals(ModelRef(PROVIDER, "beta"), picker.state.value.selection)
    }

    @Test
    fun aFailedSaveSurfacesInStateAndKeepsThePick() = runBlocking {
        val attempted = CompletableDeferred<ChatSettings>()
        val picker = ModelPickerState(
            providerId = PROVIDER,
            catalogSource = FakeCatalogSource { ModelCatalogResult.Models(listOf(alpha, beta)) },
            persistSettings = {
                attempted.complete(it)
                throw IllegalStateException("disk full")
            },
            scope = scope,
        )
        picker.load()
        picker.state.await { it.catalog is ModelCatalogState.Ready }

        picker.select("beta")

        withTimeout(5_000) { attempted.await() }
        val ui = picker.state.await { it.saveError != null }
        assertEquals("disk full", ui.saveError)
        assertEquals(ModelRef(PROVIDER, "beta"), ui.selection)
    }

    // ─── helpers ─────────────────────────────────────────────────────

    private fun picker(
        source: ModelCatalogSource,
        initialSettings: ChatSettings? = null,
    ): ModelPickerState = ModelPickerState(
        providerId = PROVIDER,
        catalogSource = source,
        initialSettings = initialSettings,
        scope = scope,
    )

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withTimeout(5_000) { first(predicate) }

    private class FakeCatalogSource(
        private val result: suspend (String) -> ModelCatalogResult,
    ) : ModelCatalogSource {
        val calls = mutableListOf<String>()

        override suspend fun load(providerId: String): ModelCatalogResult {
            calls += providerId
            return result(providerId)
        }
    }

    private companion object {
        const val PROVIDER = "openai"
    }
}
