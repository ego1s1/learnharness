package dev.learnharness.android.session

import kotlinx.coroutines.runBlocking
import learnharness.contracts.ChatKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HomeDraftState] and its title port: the desktop send rule
 * (`components/home.tsx`: `canSend = !!topic.trim()`), the smart truncation
 * (`titleFromPrompt`, src/core/contracts/graph.ts:349) and the draft's JSON
 * shape. Pure data - no Compose, no Room.
 */
class HomeDraftStateTest {

    // ─── the send rule ────────────────────────────────────────────────

    @Test
    fun aBlankTopicCannotSubmit() {
        for (topic in listOf("", "   ", "\n\t ", " \r\n ")) {
            val draft = HomeDraftState(topic = topic)

            assertFalse("blank refused: ${topic.replace("\n", "\\n")}", draft.canSubmit)
            assertNull(draft.submission())
        }
    }

    @Test
    fun aNonBlankTopicSubmitsItsTrimmedTextAsTheOpening() {
        val draft = HomeDraftState(topic = "  What is entropy?  ")

        assertTrue(draft.canSubmit)
        val submission = checkNotNull(draft.submission())
        assertEquals("What is entropy?", submission.openingText)
        assertEquals("What is entropy?", submission.title)
    }

    // ─── title derivation (the desktop titleFromPrompt) ──────────────

    @Test
    fun aShortPromptPassesThroughWithWhitespaceCollapsed() {
        assertEquals("Relational databases", titleFromPrompt("Relational databases"))
        assertEquals("line one line two tabbed", titleFromPrompt("line one\nline two\ttabbed"))
    }

    @Test
    fun exactlyAtTheCapIsUnchanged() {
        val exact = "a".repeat(TITLE_MAX_CHARS)

        assertEquals(exact, titleFromPrompt(exact))
    }

    @Test
    fun overTheCapSnapsToTheLastWordBoundary() {
        val joined = listOf(
            "teach", "me", "the", "relational", "model", "and", "its",
            "information", "principle", "underlying", "everything", "please",
        ).joinToString(" ")
        assertTrue("the prompt must exceed the cap", joined.length > TITLE_MAX_CHARS)

        val title = titleFromPrompt(joined)

        assertTrue(title.endsWith("\u2026"))
        val kept = title.dropLast(1)
        assertTrue(joined.startsWith(kept))
        assertTrue(kept.length <= TITLE_MAX_CHARS)
        assertEquals("the cut dropped a whole word", ' ', joined[kept.length])
        assertFalse("no trailing space before the ellipsis", kept.endsWith(" "))
    }

    @Test
    fun aBoundaryExactlyAtTheCapIsACleanCut() {
        val first = "b".repeat(TITLE_MAX_CHARS)

        assertEquals("$first\u2026", titleFromPrompt("$first then more words after it"))
    }

    @Test
    fun oneWordLongerThanTheCapSplitsAtTheCap() {
        val giant = "x".repeat(TITLE_MAX_CHARS + 30)

        assertEquals("${"x".repeat(TITLE_MAX_CHARS)}\u2026", titleFromPrompt(giant))
    }

    @Test
    fun aLongWordSplitsBetweenWholeCharacters() {
        assertEquals(
            "a${"\uD83D\uDE00".repeat(35)}\u2026",
            titleFromPrompt("a" + "\uD83D\uDE00".repeat(40)),
        )
        // One family emoji is one character of 11 UTF-16 units: six fit, the
        // seventh does not, and the last whole one is dropped.
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67\u200D\uD83D\uDC66"
        assertEquals("${family.repeat(6)}\u2026", titleFromPrompt(family.repeat(10)))
    }

    @Test
    fun aFirstCharacterLongerThanTheCapLeavesAnEmptyTitle() {
        assertEquals("", titleFromPrompt("a${"\u0301".repeat(TITLE_MAX_CHARS + 10)}"))
    }

    @Test
    fun theDraftTitleReadsTheFirstNonBlankLine() {
        assertEquals("Line one", HomeDraftState(topic = "Line one\nLine two").title)
        assertEquals("Hello", HomeDraftState(topic = "\n\n  Hello  \nworld").title)
        assertEquals("", HomeDraftState(topic = "").title)
    }

    // ─── the teach | practice switch ─────────────────────────────────

    @Test
    fun kindDefaultsToTeachAndSwitchesToPractice() {
        val draft = HomeDraftState(topic = "Derive the chain rule")
        assertEquals(ChatKind.TEACH, draft.kind)

        val practice = draft.copy(kind = ChatKind.PRACTICE)

        assertEquals(ChatKind.PRACTICE, practice.kind)
        assertEquals(ChatKind.PRACTICE, checkNotNull(practice.submission()).kind)
        assertEquals(ChatKind.TEACH, checkNotNull(draft.submission()).kind)
    }

    // ─── persistence shape ───────────────────────────────────────────

    @Test
    fun theJsonShapeIsTopicAndKind() {
        assertEquals(
            """{"topic":"Teach me vectors","kind":"practice"}""",
            HomeDraftJson.encode(HomeDraftState("Teach me vectors", ChatKind.PRACTICE)),
        )
    }

    @Test
    fun jsonRoundTripsTheWholeDraft() {
        val draft = HomeDraftState(
            topic = "  What is \"entropy\"?\nSecond line \uD83D\uDE00  ",
            kind = ChatKind.PRACTICE,
        )

        assertEquals(draft, HomeDraftJson.decode(HomeDraftJson.encode(draft)))
    }

    @Test
    fun malformedJsonReadsTheDefaultDraft() {
        for (text in listOf(null, "", "   ", "not json", "[]", "42", """{"topic":5}""")) {
            assertEquals("input: $text", HomeDraftState(), HomeDraftJson.decode(text))
        }
    }

    @Test
    fun anUnknownKindFallsBackToTeach() {
        val draft = HomeDraftJson.decode("""{"topic":"Limits","kind":"sideways"}""")

        assertEquals(HomeDraftState(topic = "Limits", kind = ChatKind.TEACH), draft)
    }

    // ─── the submit seam ─────────────────────────────────────────────

    @Test
    fun theSubmitSeamReceivesTitleKindAndOpeningText() = runBlocking {
        val seen = mutableListOf<HomeDraftSubmission>()
        val draft = HomeDraftState(topic = "  How do vectors add?\nExplain.  ", kind = ChatKind.PRACTICE)

        val sent = draft.submit(HomeDraftSubmitter { seen += it })

        assertEquals(1, seen.size)
        assertEquals("How do vectors add?", seen.single().title)
        assertEquals(ChatKind.PRACTICE, seen.single().kind)
        assertEquals("How do vectors add?\nExplain.", seen.single().openingText)
        assertEquals(seen.single(), sent)
    }

    @Test
    fun aBlankDraftNeverCallsTheSeam() = runBlocking {
        var calls = 0

        val sent = HomeDraftState(topic = " \n\t ").submit(HomeDraftSubmitter { calls++ })

        assertEquals(0, calls)
        assertNull(sent)
    }
}
