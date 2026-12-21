package dev.learnharness.android.session

import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DictationState over a fake [RecognizerEngine] - no microphone, no platform
 * recognizer. The platform error map is pinned against the
 * `SpeechRecognizer.ERROR_*` constants, which are compile-time ints and safe
 * to name in a JVM test.
 */
class DictationStateTest {
    /** The production seam with scripted callbacks: tests call it like a recognizer. */
    private class FakeEngine : RecognizerEngine {
        var callbacks: RecognizerCallbacks? = null
        var starts = 0
        var stops = 0
        var destroys = 0

        override fun start(callbacks: RecognizerCallbacks) {
            starts++
            this.callbacks = callbacks
        }

        override fun stop() {
            stops++
        }

        override fun destroy() {
            destroys++
            callbacks = null
        }

        fun interim(text: String) = checkNotNull(callbacks).onInterim(text)

        fun final(text: String) = checkNotNull(callbacks).onFinal(text)

        fun error(failure: DictationFailure) = checkNotNull(callbacks).onError(failure)
    }

    // ─── lifecycle ─────────────────────────────────────────────────────

    @Test
    fun startBeginsListeningAndStopWaitsForTheFinal() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        assertEquals(DictationStatus.Idle, state.status.value)

        state.start()
        assertEquals(DictationStatus.Listening, state.status.value)
        assertEquals(1, engine.starts)

        state.start()
        assertEquals("a second start while listening is ignored", 1, engine.starts)

        state.stop()
        assertEquals(DictationStatus.Processing, state.status.value)
        assertEquals(1, engine.stops)

        state.stop()
        assertEquals("a second stop while finishing is ignored", 1, engine.stops)

        engine.final("hello")
        assertEquals(DictationStatus.Idle, state.status.value)
    }

    @Test
    fun stopIsIgnoredWhenIdle() {
        val engine = FakeEngine()
        val state = DictationState(engine)

        state.stop()

        assertEquals(0, engine.stops)
        assertEquals(DictationStatus.Idle, state.status.value)
    }

    @Test
    fun aNewAttemptStartsFromACleanTranscript() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        engine.interim("old words")
        engine.final("old words")

        state.start()

        assertEquals(DictationStatus.Listening, state.status.value)
        assertEquals("", state.transcript.value)
        assertEquals(2, engine.starts)
    }

    // ─── interim and final results ─────────────────────────────────────

    @Test
    fun interimHypothesesReplaceEachOtherInTheLiveTranscript() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.interim("hel")
        assertEquals("hel", state.transcript.value)

        // The platform's partials are cumulative snapshots: the newest
        // replaces the older one, it is never concatenated onto it.
        engine.interim("hello")
        assertEquals("hello", state.transcript.value)

        engine.final("hello world")
        assertEquals("hello world", state.transcript.value)
    }

    @Test
    fun aLateInterimAfterStopIsIgnored() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        engine.interim("hello")
        state.stop()

        engine.interim("hello there")

        assertEquals("hello", state.transcript.value)
    }

    @Test
    fun theFinalEmitsOncePerUtterance() = runBlocking {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.final("hello")
        engine.final("hello again")

        assertEquals("hello", withTimeout(1_000) { state.finals.first() })
        assertNull(
            "the duplicate final is dropped",
            withTimeoutOrNull(100) { state.finals.first() },
        )
        assertEquals("hello", state.transcript.value)
    }

    @Test
    fun aFinalIsKeptForALateCollector() = runBlocking {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        engine.final("buffered words")

        // The channel buffers, so a consumer that subscribes afterwards still
        // gets the utterance exactly once.
        assertEquals("buffered words", withTimeout(1_000) { state.finals.first() })
    }

    @Test
    fun anEmptyFinalEndsTheAttemptWithoutEmitting() = runBlocking {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.final("   ")

        assertEquals(DictationStatus.Idle, state.status.value)
        assertEquals("", state.transcript.value)
        assertNull(withTimeoutOrNull(100) { state.finals.first() })
    }

    // ─── error mapping ────────────────────────────────────────────────

    @Test
    fun noMatchMapsToItsMessage() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.error(DictationFailure.NO_MATCH)

        val status = state.status.value as DictationStatus.Error
        assertEquals(DictationFailure.NO_MATCH, status.failure)
        assertEquals("No speech was recognized.", status.message)
        assertFalse(status.permissionDenied)
    }

    @Test
    fun networkMapsToItsMessage() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.error(DictationFailure.NETWORK)

        val status = state.status.value as DictationStatus.Error
        assertEquals(DictationFailure.NETWORK, status.failure)
        assertEquals("Network error while recognizing speech.", status.message)
    }

    @Test
    fun permissionDeniedIsItsOwnErrorStateNotUnavailable() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.error(DictationFailure.PERMISSION_DENIED)

        val status = state.status.value as DictationStatus.Error
        assertTrue(status.permissionDenied)
        assertEquals("Microphone permission denied.", status.message)
        assertTrue(
            "a permission refusal is not the no-match state",
            status != DictationStatus.Error(DictationFailure.NO_MATCH),
        )
    }

    @Test
    fun anErrorWhileFinishingStillLands() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        state.stop()

        engine.error(DictationFailure.TIMEOUT)

        assertEquals(
            DictationStatus.Error(DictationFailure.TIMEOUT),
            state.status.value,
        )
    }

    @Test
    fun theUnavailableEngineIsItsOwnState() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        engine.error(DictationFailure.UNAVAILABLE)

        assertEquals(DictationStatus.Unavailable, state.status.value)
    }

    @Test
    fun anEngineThatCannotRecognizeAtStartReportsUnavailable() {
        val engine = object : RecognizerEngine {
            override fun start(callbacks: RecognizerCallbacks) =
                callbacks.onError(DictationFailure.UNAVAILABLE)

            override fun stop() = Unit

            override fun destroy() = Unit
        }
        val state = DictationState(engine)

        state.start()

        assertEquals(DictationStatus.Unavailable, state.status.value)
    }

    // ─── retry and teardown ──────────────────────────────────────────

    @Test
    fun retryClearsTheErrorAndStartsANewAttempt() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        engine.error(DictationFailure.NO_MATCH)

        state.retry()

        assertEquals(DictationStatus.Listening, state.status.value)
        assertEquals(2, engine.starts)
        assertEquals("", state.transcript.value)
    }

    @Test
    fun retryFromUnavailableTriesAgain() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        engine.error(DictationFailure.UNAVAILABLE)

        state.retry()

        assertEquals(DictationStatus.Listening, state.status.value)
        assertEquals(2, engine.starts)
    }

    @Test
    fun destroyIsTerminal() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()

        state.destroy()
        assertEquals(1, engine.destroys)
        assertEquals(DictationStatus.Idle, state.status.value)

        state.start()
        assertEquals("no attempt starts after destroy", 1, engine.starts)

        state.destroy()
        assertEquals("destroy runs once", 1, engine.destroys)
    }

    @Test
    fun aCallbackAfterDestroyIsIgnored() {
        val engine = FakeEngine()
        val state = DictationState(engine)
        state.start()
        val callbacks = checkNotNull(engine.callbacks)

        state.destroy()
        callbacks.onFinal("late words")

        assertEquals(DictationStatus.Idle, state.status.value)
        assertEquals("", state.transcript.value)
    }

    // ─── the platform error map ───────────────────────────────────────

    @Test
    fun platformErrorsMapToTheSeamFailures() {
        assertEquals(DictationFailure.NO_MATCH, mapRecognizerError(SpeechRecognizer.ERROR_NO_MATCH))
        assertEquals(DictationFailure.NETWORK, mapRecognizerError(SpeechRecognizer.ERROR_NETWORK))
        assertEquals(DictationFailure.NETWORK, mapRecognizerError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT))
        assertEquals(
            DictationFailure.PERMISSION_DENIED,
            mapRecognizerError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS),
        )
        assertEquals(DictationFailure.AUDIO, mapRecognizerError(SpeechRecognizer.ERROR_AUDIO))
        assertEquals(DictationFailure.SERVER, mapRecognizerError(SpeechRecognizer.ERROR_SERVER))
        assertEquals(DictationFailure.BUSY, mapRecognizerError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertEquals(DictationFailure.CLIENT, mapRecognizerError(SpeechRecognizer.ERROR_CLIENT))
        assertEquals(DictationFailure.TIMEOUT, mapRecognizerError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals("unknown codes stay generic", DictationFailure.CLIENT, mapRecognizerError(-99))
    }
}
