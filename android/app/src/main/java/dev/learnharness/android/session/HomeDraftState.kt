package dev.learnharness.android.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import learnharness.contracts.ChatKind
import java.text.BreakIterator

/**
 * The new-session draft on home (parity row 18), the Android counterpart of
 * the desktop graph composer (`components/home.tsx:219-305`) and the
 * sessionless draft view (`components/new-session.tsx`):
 *
 * - one topic text,
 * - the teach | practice switch (teach is the default),
 * - the send rule: a non-blank topic, exactly the desktop's
 *   `canSend = !!topic.trim()` (attachments and dictation are later slices),
 * - and the handover a send performs: a session is created only on the first
 *   send, titled from the draft, and the draft text becomes its opening
 *   message (`components/start-session.ts`; the text travels separately from
 *   the URL through `components/opening-prompt.ts`).
 *
 * Plain data only: the composer renders this snapshot and reports intent
 * through callbacks, and [HomeDraftSubmitter] is the creation seam the later
 * wiring implements over `ChatStore.createChat` plus the opening message.
 */

/** The desktop's title cap (`TITLE_MAX_CHARS`, src/core/contracts/graph.ts). */
const val TITLE_MAX_CHARS: Int = 72

/** Whitespace as the desktop's `\s+` sees it in the common case. */
private val WHITESPACE = Regex("\\s+")

/** The ellipsis the desktop appends to a truncated title. */
private const val ELLIPSIS = "\u2026"

/**
 * Derive a short session title from the learner's draft, the desktop's
 * `titleFromPrompt` (src/core/contracts/graph.ts:349) applied to the draft's
 * first line:
 *
 * - whitespace collapses to single spaces and the ends trim;
 * - at or under [TITLE_MAX_CHARS] the line passes through untouched;
 * - over the cap the cut snaps to the last word boundary at or under the cap;
 * - one word longer than the cap splits at the cap, between whole characters
 *   (never inside a surrogate pair or a joined emoji), and a first character
 *   already over the cap leaves "" for the caller's default title.
 */
fun titleFromPrompt(prompt: String): String {
    val oneLine = prompt.replace(WHITESPACE, " ").trim()
    if (oneLine.length <= TITLE_MAX_CHARS) return oneLine
    // The last space among the first TITLE_MAX_CHARS characters; the cut sits
    // before it so no trailing space rides into the title.
    var cut = -1
    for (i in TITLE_MAX_CHARS downTo 1) {
        if (oneLine[i - 1] == ' ') {
            cut = i - 1
            break
        }
    }
    if (cut < 0) {
        // One long word: no boundary exists under the cap - split it, keeping
        // whole grapheme clusters (the JVM stand-in for Intl.Segmenter).
        val boundary = BreakIterator.getCharacterInstance().apply { setText(oneLine) }
        val head = StringBuilder()
        var start = boundary.first()
        var end = boundary.next()
        while (end != BreakIterator.DONE) {
            val segment = oneLine.substring(start, end)
            if (head.length + segment.length > TITLE_MAX_CHARS) break
            head.append(segment)
            start = end
            end = boundary.next()
        }
        return if (head.isEmpty()) "" else "$head$ELLIPSIS"
    }
    return oneLine.substring(0, cut) + ELLIPSIS
}

/**
 * One home-draft send: the session's title and kind plus the text that becomes
 * its first learner message. Mirrors the desktop creation body
 * (`{ title, kind? }` in `components/start-session.ts`) with the opening text
 * carried alongside instead of stashed in sessionStorage.
 */
data class HomeDraftSubmission(
    val title: String,
    val kind: ChatKind,
    val openingText: String,
)

/**
 * The creation seam: one send, implemented later by the session wiring over
 * `ChatStore.createChat(title, kind)` and the opening learner message. Tests
 * script it; the draft itself never touches storage.
 */
fun interface HomeDraftSubmitter {
    suspend fun submit(submission: HomeDraftSubmission)
}

/**
 * The home draft's whole visible state.
 *
 * [canSubmit] is the desktop's send rule. [title] is [titleFromPrompt] over the
 * first non-blank line of [topic] (the desktop derives the title from the sent
 * text, `app/api/chats/route.ts:29`). [submission] is null while the draft is
 * blank; otherwise it carries the trimmed opening text exactly as the desktop
 * stashes it (`body.title`, `components/start-session.ts:41`).
 */
data class HomeDraftState(
    val topic: String = "",
    val kind: ChatKind = ChatKind.TEACH,
) {
    /** The desktop `canSend`: a non-blank topic (dictation counts there). */
    val canSubmit: Boolean get() = topic.isNotBlank()

    /** The session title the send would create. */
    val title: String get() = titleFromPrompt(firstLine(topic))

    /** The triple a send hands over, or null when the draft is blank. */
    fun submission(): HomeDraftSubmission? =
        if (!canSubmit) null
        else HomeDraftSubmission(title = title, kind = kind, openingText = topic.trim())

    /**
     * Hands the send to [submitter] and returns what was sent, or null when
     * the draft is blank (the seam is never called then).
     */
    suspend fun submit(submitter: HomeDraftSubmitter): HomeDraftSubmission? {
        val submission = submission() ?: return null
        submitter.submit(submission)
        return submission
    }

    private fun firstLine(text: String): String =
        text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
}

/**
 * The draft's persistence shape, one JSON text for later wiring into the
 * settings document or a saved-instance bundle:
 *
 * ```
 * {"topic":"What is a monad?","kind":"teach"}
 * ```
 *
 * [decode] is lenient - malformed text, a missing field, or an unknown kind
 * reads as the default draft (teach, empty topic) - so a stale or newer
 * document never breaks the home surface.
 */
object HomeDraftJson {
    /** Top-level key the draft would take in the settings document. */
    const val KEY: String = "homeDraft"

    private const val TOPIC = "topic"
    private const val KIND = "kind"

    fun encode(state: HomeDraftState): String = buildJsonObject {
        put(TOPIC, state.topic)
        put(KIND, state.kind.wire)
    }.toString()

    fun decode(text: String?): HomeDraftState {
        if (text.isNullOrBlank()) return HomeDraftState()
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return HomeDraftState()
        val topic = root.string(TOPIC) ?: ""
        val kind = ChatKind.fromWire(root.string(KIND)) ?: ChatKind.TEACH
        return HomeDraftState(topic = topic, kind = kind)
    }

    /** A string member, or null when absent or not a string. */
    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
