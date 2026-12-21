package com.learnharness.android.ui.model

/**
 * Composer state, mirroring `components/composer.tsx`: a draft, the busy
 * flag, the send gate, and the attach strip. The desktop `enterAction`
 * precedence is kept in [ComposerState.action]: while a turn runs, typed
 * text makes the button a send (steer); an empty composer makes it stop.
 *
 * Plain data: the text field reports every edit through `onValueChange` and
 * the screen is a pure function of this state.
 */

/** The default placeholder for an active session. */
const val COMPOSER_PLACEHOLDER = "Ask, answer, or steer the lesson…"

/** What the composer's trailing button does right now. */
enum class ComposerAction {
    /** Send (or steer) the draft. */
    SEND,

    /** Stop the running turn (empty composer while busy). */
    STOP,

    /** Nothing to submit and nothing to stop. */
    NONE,
}

/** One pending attachment chip above the field. */
data class ComposerAttachment(val id: String, val label: String)

data class ComposerState(
    val value: String = "",
    /** A conversation turn is in flight. */
    val busy: Boolean = false,
    /** The session accepts submissions (false while compaction holds the gate). */
    val sendAllowed: Boolean = true,
    /** Session creation locks the composer until navigation or refusal. */
    val starting: Boolean = false,
    val attachments: List<ComposerAttachment> = emptyList(),
    val placeholder: String = COMPOSER_PLACEHOLDER,
) {
    /** Desktop `canSend`: non-blank text, or a pending attachment. */
    val canSend: Boolean get() = value.isNotBlank() || attachments.isNotEmpty()

    /** The desktop `enterAction` fold, minus dictation and practice-next. */
    val action: ComposerAction
        get() = when {
            busy && !canSend -> ComposerAction.STOP
            canSend && sendAllowed -> ComposerAction.SEND
            else -> ComposerAction.NONE
        }
}
