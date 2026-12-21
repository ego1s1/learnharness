package dev.learnharness.android.session

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Voice dictation for the Android port (parity rows 12 and 24), the phone
 * counterpart of `components/dictation.tsx` and `components/dictation-engines.ts`.
 *
 * The desktop streams recorded audio to a server-side engine (Deepgram,
 * Parakeet, OpenAI, Groq, a custom endpoint). Android has no STT engine of its
 * own, and no sherpa-onnx port is planned, so the on-device path is the
 * platform [android.speech.SpeechRecognizer]. This file is the whole seam,
 * kept free of Compose so it unit-tests on the JVM:
 *
 * - [RecognizerEngine] is the engine interface: start / stop / destroy plus the
 *   interim, final and error callbacks ([RecognizerCallbacks]). Tests script a
 *   fake; production wraps the platform recognizer.
 * - [DictationState] is the state machine every surface observes: the
 *   [DictationState.status] flow (idle, listening, processing, error with its
 *   mapped message, unavailable), the live [DictationState.transcript] flow
 *   (newest interim hypothesis, then the final text), and the
 *   [DictationState.finals] flow the composer appends from (one value per
 *   finalized utterance, delivered exactly once).
 * - [AndroidSpeechRecognizer] is the production adapter, guarded by
 *   [SpeechRecognizer.isRecognitionAvailable].
 *
 * Desktop phase mapping: `useDictation`'s idle/connecting/recording/stopping
 * collapse onto [DictationStatus.Idle] / [DictationStatus.Listening] /
 * [DictationStatus.Processing]; a recognizer error is the desktop `error`
 * string; a device without a recognition service is
 * [DictationStatus.Unavailable] (the desktop's "engine not set up" line).
 * The desktop's audio meter has no phone equivalent here: the live interim
 * text is the feedback.
 */

/**
 * One dictation engine: the seam [DictationState] drives and tests fake.
 *
 * The state machine owns the lifecycle and guarantees the call order
 * (start, then stop or an engine-terminal result, then the next start), so an
 * implementation needs no lifecycle of its own beyond that contract. Callbacks
 * may arrive on any thread; [DictationState]'s flows are thread-safe.
 */
interface RecognizerEngine {
    /** Begins one recognition attempt; results arrive through [callbacks]. */
    fun start(callbacks: RecognizerCallbacks)

    /** Finishes the attempt: the engine should deliver one final result or an error. */
    fun stop()

    /** Releases platform resources. No callback arrives after this. */
    fun destroy()
}

/**
 * The events of one recognition attempt.
 *
 * [onInterim] carries the newest full hypothesis (the platform's partial
 * results are cumulative snapshots, not deltas), [onFinal] the recognized
 * utterance at most once per attempt, and [onError] a normalized failure.
 */
interface RecognizerCallbacks {
    /** The newest hypothesis for the utterance; replaces the previous one. */
    fun onInterim(text: String)

    /** The recognized utterance, delivered at most once per attempt. */
    fun onFinal(text: String)

    /** The attempt failed; [failure] is already normalized off the platform. */
    fun onError(failure: DictationFailure)
}

/**
 * Why a recognition attempt failed, normalized off the platform error codes.
 * [message] is the line the dictation bar shows.
 */
enum class DictationFailure(val message: String) {
    NO_MATCH("No speech was recognized."),
    NETWORK("Network error while recognizing speech."),
    PERMISSION_DENIED("Microphone permission denied."),
    AUDIO("Could not capture audio."),
    BUSY("Speech recognition is busy. Try again."),
    SERVER("Speech recognition server error."),
    CLIENT("Speech recognition failed."),
    TIMEOUT("Speech recognition timed out."),
    UNAVAILABLE("Speech recognition is not available on this device."),
}

/**
 * The dictation bar's state. The desktop equivalent is the pair of
 * `Dictation.phase` and `Dictation.error`; the phone keeps the failure's kind
 * inside the error state so a permission refusal stays distinguishable from a
 * generic failure and from [Unavailable].
 */
sealed interface DictationStatus {
    /** No attempt runs; the mic is ready. */
    data object Idle : DictationStatus

    /** The recognizer runs and may deliver interim hypotheses. */
    data object Listening : DictationStatus

    /** Stop was requested; the final result is owed. */
    data object Processing : DictationStatus

    /**
     * The attempt failed with the mapped [failure]. Permission refusal is its
     * own error value, not [Unavailable]: the device can recognize speech,
     * retrying is just pointless until the grant.
     */
    data class Error(val failure: DictationFailure) : DictationStatus {
        /** The line the bar shows (`Dictation.error` on desktop). */
        val message: String get() = failure.message

        /** True when the failure is the microphone permission refusal. */
        val permissionDenied: Boolean get() = failure == DictationFailure.PERMISSION_DENIED
    }

    /** No recognition service on this device; starting cannot succeed. */
    data object Unavailable : DictationStatus
}

/**
 * The dictation state machine over one [RecognizerEngine].
 *
 * One attempt recognizes one utterance: [start] begins it, [stop] asks for the
 * final result ([DictationStatus.Processing]), and the engine's final or error
 * settles it back to [DictationStatus.Idle] or a failure state. Interim
 * hypotheses replace each other in [transcript]; the final text is published
 * once on [finals] and a duplicate engine final is dropped. [retry] clears a
 * failure and starts again; [destroy] is terminal.
 *
 * No scope is needed: the engine's callbacks update thread-safe flows in
 * place, so the holder works from the platform main thread and from a JVM
 * test alike.
 */
class DictationState(private val engine: RecognizerEngine) {
    private val _status = MutableStateFlow<DictationStatus>(DictationStatus.Idle)

    /** The bar's state. */
    val status: StateFlow<DictationStatus> = _status.asStateFlow()

    private val _transcript = MutableStateFlow("")

    /** The live text of the current attempt: the newest interim, then the final. */
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    private val finalChannel = Channel<String>(Channel.UNLIMITED)

    /**
     * Finalized utterances, one value each, delivered to exactly one collector
     * (the composer's append). Buffered until collected, so a final that lands
     * before the consumer subscribes is not lost.
     */
    val finals: Flow<String> = finalChannel.receiveAsFlow()

    private var destroyed = false

    private val callbacks = object : RecognizerCallbacks {
        override fun onInterim(text: String) {
            if (_status.value != DictationStatus.Listening) return
            _transcript.value = text.trim()
        }

        override fun onFinal(text: String) {
            val current = _status.value
            if (current != DictationStatus.Listening && current != DictationStatus.Processing) return
            // Settle first: a duplicate final (or a late interim) is then
            // rejected by the guard above instead of being emitted twice.
            _status.value = DictationStatus.Idle
            val finalText = text.trim()
            _transcript.value = finalText
            if (finalText.isNotEmpty()) finalChannel.trySend(finalText)
        }

        override fun onError(failure: DictationFailure) {
            val current = _status.value
            if (current != DictationStatus.Listening && current != DictationStatus.Processing) return
            _status.value = if (failure == DictationFailure.UNAVAILABLE) {
                DictationStatus.Unavailable
            } else {
                DictationStatus.Error(failure)
            }
        }
    }

    /** Begins an attempt; no-op while one runs or after [destroy]. */
    fun start() {
        if (destroyed) return
        val current = _status.value
        if (current == DictationStatus.Listening || current == DictationStatus.Processing) return
        _transcript.value = ""
        _status.value = DictationStatus.Listening
        try {
            engine.start(callbacks)
        } catch (_: RuntimeException) {
            // A broken engine must not crash the composer.
            _status.value = DictationStatus.Error(DictationFailure.CLIENT)
        }
    }

    /** Asks for the final result; no-op unless listening. */
    fun stop() {
        if (_status.value != DictationStatus.Listening) return
        _status.value = DictationStatus.Processing
        engine.stop()
    }

    /** Clears a failure state and starts a fresh attempt (the bar's Retry). */
    fun retry() {
        val current = _status.value
        if (current !is DictationStatus.Error && current != DictationStatus.Unavailable) return
        _status.value = DictationStatus.Idle
        start()
    }

    /** Releases the engine. Terminal: no attempt starts afterwards. */
    fun destroy() {
        if (destroyed) return
        destroyed = true
        engine.destroy()
        _status.value = DictationStatus.Idle
        _transcript.value = ""
        finalChannel.close()
    }
}

/**
 * The production [RecognizerEngine]: Android's on-device [SpeechRecognizer].
 *
 * Guarded by [SpeechRecognizer.isRecognitionAvailable]: without a recognition
 * service the attempt reports [DictationFailure.UNAVAILABLE] (the state shows
 * [DictationStatus.Unavailable]) instead of crashing. The microphone
 * permission is checked before the service starts and reported as
 * [DictationFailure.PERMISSION_DENIED]; the platform's
 * `ERROR_INSUFFICIENT_PERMISSIONS` maps to the same value.
 *
 * Main-thread confined like the platform class: construct and drive it from
 * the UI thread. [language] is the BCP-47 hint the desktop dictation setting
 * stores (`en` is the factory default).
 */
class AndroidSpeechRecognizer(
    context: Context,
    private val language: String = "en",
) : RecognizerEngine {
    private val appContext: Context = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    private var callbacks: RecognizerCallbacks? = null

    override fun start(callbacks: RecognizerCallbacks) {
        this.callbacks = callbacks
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            callbacks.onError(DictationFailure.UNAVAILABLE)
            return
        }
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            callbacks.onError(DictationFailure.PERMISSION_DENIED)
            return
        }
        val recognizer = recognizer ?: SpeechRecognizer.createSpeechRecognizer(appContext).also {
            it.setRecognitionListener(listener)
            this.recognizer = it
        }
        recognizer.startListening(recognizerIntent())
    }

    override fun stop() {
        recognizer?.stopListening()
    }

    override fun destroy() {
        callbacks = null
        recognizer?.destroy()
        recognizer = null
    }

    private fun recognizerIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    private val listener = object : RecognitionListener {
        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.bestTranscript() ?: return
            callbacks?.onInterim(text)
        }

        override fun onResults(results: Bundle?) {
            val text = results?.bestTranscript()
            if (text == null) callbacks?.onError(DictationFailure.NO_MATCH) else callbacks?.onFinal(text)
        }

        override fun onError(error: Int) {
            callbacks?.onError(mapRecognizerError(error))
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

/** The first (best) hypothesis in a recognizer bundle, trimmed to non-blank. */
private fun Bundle.bestTranscript(): String? =
    getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        ?.firstOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

/**
 * Platform `SpeechRecognizer.ERROR_*` code to the seam's failure. The
 * constants are plain ints, so this stays a pure function the unit tests pin.
 * Codes this slice does not know (newer language errors included) fall back to
 * [DictationFailure.CLIENT].
 */
internal fun mapRecognizerError(error: Int): DictationFailure = when (error) {
    SpeechRecognizer.ERROR_NO_MATCH -> DictationFailure.NO_MATCH
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> DictationFailure.TIMEOUT
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> DictationFailure.NETWORK
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> DictationFailure.PERMISSION_DENIED
    SpeechRecognizer.ERROR_AUDIO -> DictationFailure.AUDIO
    SpeechRecognizer.ERROR_SERVER -> DictationFailure.SERVER
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> DictationFailure.BUSY
    else -> DictationFailure.CLIENT
}
