package dev.learnharness.android.session

import com.learnharness.android.ui.mapping.toTranscriptRow
import com.learnharness.android.ui.model.TranscriptRow
import learnharness.contracts.ImageMimeType
import learnharness.contracts.ImageSnapshot
import learnharness.contracts.LhContentBlock
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhUserBlocks
import learnharness.contracts.LhUserMessage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * The attachments slice: magic-byte sniffing, header geometry, base64
 * snapshots, the typed refusals, block building, and the transcript mapping
 * that turns stored image blocks into drawable snapshots.
 *
 * Every image is a hand-built header; nothing decodes pixels, so the whole
 * suite is plain JVM (no Robolectric, no BitmapFactory).
 */
class AttachmentsTest {

    // ─── sniffing ───────────────────────────────────────────────────────

    @Test
    fun sniffingRecognizesEachFormat() {
        assertEquals(ImageFormat.PNG, sniffImageFormat(png()))
        assertEquals(ImageFormat.JPEG, sniffImageFormat(jpeg()))
        assertEquals(ImageFormat.GIF, sniffImageFormat(gif()))
        assertEquals(ImageFormat.WEBP, sniffImageFormat(webp()))
    }

    @Test
    fun sniffingRejectsUnknownBytes() {
        assertNull(sniffImageFormat(ByteArray(0)))
        assertNull(sniffImageFormat(byteArrayOf(1, 2, 3, 4)))
        // 0xff 0xd8 0xff 0xf7 is JPEG-LS, which the desktop sniffer excludes.
        assertNull(sniffImageFormat(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xf7.toByte())))
    }

    // ─── header geometry ────────────────────────────────────────────────

    @Test
    fun dimensionsComeFromEachHeader() {
        assertEquals(ImageDimensions(640, 480), imageDimensions(png(640, 480), ImageFormat.PNG))
        assertEquals(ImageDimensions(640, 480), imageDimensions(jpeg(640, 480), ImageFormat.JPEG))
        assertEquals(ImageDimensions(320, 200), imageDimensions(gif(320, 200), ImageFormat.GIF))
        assertEquals(ImageDimensions(800, 600), imageDimensions(webp(800, 600), ImageFormat.WEBP))
    }

    @Test
    fun truncatedHeadersHaveNoDimensions() {
        assertNull(imageDimensions(png().copyOf(10), ImageFormat.PNG))
        assertNull(imageDimensions(jpeg().copyOf(3), ImageFormat.JPEG))
        assertNull(imageDimensions(gif().copyOf(8), ImageFormat.GIF))
        assertNull(imageDimensions(webp().copyOf(14), ImageFormat.WEBP))
    }

    // ─── preparation ───────────────────────────────────────────────────

    @Test
    fun preparedPngRoundTripsThroughBase64() {
        val bytes = png(12, 34)

        val accepted = prepareAttachment(ByteSource { bytes }) as AttachmentResult.Accepted

        assertEquals(ImageMimeType.PNG, accepted.snapshot.mimeType)
        assertEquals(12, accepted.snapshot.width)
        assertEquals(34, accepted.snapshot.height)
        assertArrayEquals(bytes, Base64.getDecoder().decode(accepted.snapshot.data))
    }

    @Test
    fun preparedJpegKeepsItsMime() {
        val accepted = prepareAttachment(ByteSource { jpeg() }) as AttachmentResult.Accepted

        assertEquals(ImageMimeType.JPEG, accepted.snapshot.mimeType)
        assertEquals(640, accepted.snapshot.width)
        assertEquals(480, accepted.snapshot.height)
    }

    @Test
    fun oversizeSourceIsRefusedWithItsSize() {
        val bytes = ByteArray(AttachmentLimits.MAX_BYTES + 1)

        val refused = prepareAttachment(ByteSource { bytes }) as AttachmentResult.Refused
        val tooLarge = refused.refusal as AttachmentRefusal.TooLarge

        assertEquals(bytes.size, tooLarge.bytes)
        assertEquals(AttachmentLimits.MAX_BYTES, tooLarge.limit)
    }

    @Test
    fun webpAndGifAreDetectedThenRefused() {
        val cases = listOf(webp() to ImageFormat.WEBP, gif() to ImageFormat.GIF)

        for ((bytes, format) in cases) {
            val refused = prepareAttachment(ByteSource { bytes }) as AttachmentResult.Refused
            assertEquals(AttachmentRefusal.UnsupportedFormat(format), refused.refusal)
        }
    }

    @Test
    fun unrecognizedBytesAreRefused() {
        val refused = prepareAttachment(ByteSource { byteArrayOf(1, 2, 3) }) as AttachmentResult.Refused

        assertEquals(AttachmentRefusal.UnsupportedFormat(null), refused.refusal)
    }

    @Test
    fun truncatedPngIsUnreadable() {
        val refused = prepareAttachment(ByteSource { png().copyOf(10) }) as AttachmentResult.Refused

        assertTrue(refused.refusal is AttachmentRefusal.Unreadable)
    }

    @Test
    fun aThrowingSourceIsUnreadable() {
        val refused = prepareAttachment(ByteSource { throw IllegalStateException("gone") }) as AttachmentResult.Refused

        assertEquals("gone", (refused.refusal as AttachmentRefusal.Unreadable).reason)
    }

    // ─── content blocks ────────────────────────────────────────────────

    @Test
    fun contentBlocksPutTextFirstThenImagesInOrder() {
        val first = snapshot(png(), ImageMimeType.PNG)
        val second = snapshot(jpeg(), ImageMimeType.JPEG)

        val content = learnerContentBlocks("look at these", listOf(first, second))

        assertEquals(
            listOf(
                LhTextBlock("look at these"),
                LhImageBlock(data = first.data, mimeType = "image/png"),
                LhImageBlock(data = second.data, mimeType = "image/jpeg"),
            ),
            content.blocks,
        )
    }

    @Test
    fun contentBlocksOmitEmptyText() {
        val image = snapshot(png(), ImageMimeType.PNG)

        assertEquals(
            listOf(LhImageBlock(data = image.data, mimeType = "image/png")),
            learnerContentBlocks("", listOf(image)).blocks,
        )
    }

    // ─── storage view ──────────────────────────────────────────────────

    @Test
    fun storageSnapshotUsesTheWireMime() {
        val stored = ImageSnapshot(ImageMimeType.JPEG, "aGk=", 2, 3).toStorageSnapshot()

        assertEquals("image/jpeg", stored.mimeType)
        assertEquals("aGk=", stored.data)
        assertEquals(2, stored.width)
        assertEquals(3, stored.height)
    }

    // ─── stored blocks -> transcript snapshots ─────────────────────────

    @Test
    fun storedImageBlockMapsToASnapshotWithGeometry() {
        val bytes = png(20, 10)

        val snapshot = LhImageBlock(data = Base64.getEncoder().encodeToString(bytes), mimeType = "image/png")
            .toSnapshotOrNull()

        assertEquals(ImageMimeType.PNG, snapshot?.mimeType)
        assertEquals(20, snapshot?.width)
        assertEquals(10, snapshot?.height)
    }

    @Test
    fun storedImageBlockWithoutUsableDataMapsToNull() {
        assertNull(LhImageBlock(data = "", mimeType = "image/png").toSnapshotOrNull())
        // "hi" decodes, but it is not a PNG header.
        assertNull(LhImageBlock(data = "aGk=", mimeType = "image/png").toSnapshotOrNull())
        assertNull(LhImageBlock(data = "not base64!", mimeType = "image/png").toSnapshotOrNull())
        assertNull(
            LhImageBlock(data = Base64.getEncoder().encodeToString(gif()), mimeType = "image/gif")
                .toSnapshotOrNull(),
        )
    }

    // ─── transcript mapping: images vs count ──────────────────────────

    @Test
    fun userRowCarriesDrawableImagesAndTheirCount() {
        val pngData = Base64.getEncoder().encodeToString(png(30, 20))

        val row = userMessage(LhTextBlock("look"), LhImageBlock(data = pngData, mimeType = "image/png"))

        assertEquals("look", row.text)
        assertEquals(1, row.imageCount)
        assertEquals(1, row.images.size)
        assertEquals(ImageMimeType.PNG, row.images.single().mimeType)
        assertEquals(30, row.images.single().width)
        assertEquals(20, row.images.single().height)
    }

    @Test
    fun userRowWithoutImageDataKeepsTheBlockCount() {
        val row = userMessage(
            LhImageBlock(data = "", mimeType = "image/png"),
            LhImageBlock(data = "", mimeType = "image/jpeg"),
        )

        assertTrue(row.images.isEmpty())
        assertEquals(2, row.imageCount)
    }

    @Test
    fun userRowKeepsUnstorableFormatsOnTheCountLine() {
        val gifData = Base64.getEncoder().encodeToString(gif())

        val row = userMessage(LhImageBlock(data = gifData, mimeType = "image/gif"))

        assertTrue(row.images.isEmpty())
        assertEquals(1, row.imageCount)
    }

    // ─── helpers ──────────────────────────────────────────────────────

    private fun userMessage(vararg blocks: LhContentBlock): TranscriptRow.User =
        LhUserMessage(id = "u1", content = LhUserBlocks(blocks.toList()), timestamp = 1L)
            .toTranscriptRow() as TranscriptRow.User

    private fun snapshot(bytes: ByteArray, mime: ImageMimeType, width: Int = 1, height: Int = 1) =
        ImageSnapshot(mime, Base64.getEncoder().encodeToString(bytes), width, height)

    /** A 33-byte PNG header: signature, IHDR (13), geometry, CRC placeholder. */
    private fun png(width: Int = 640, height: Int = 480): ByteArray =
        byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) +
            be32(13) + "IHDR".toByteArray(Charsets.US_ASCII) +
            be32(width) + be32(height) +
            byteArrayOf(8, 6, 0, 0, 0) + be32(0)

    /** A minimal JPEG: SOI then one SOF0 segment carrying the geometry. */
    private fun jpeg(width: Int = 640, height: Int = 480): ByteArray =
        byteArrayOf(
            0xff.toByte(), 0xd8.toByte(),
            0xff.toByte(), 0xc0.toByte(), 0x00, 0x0b,
            0x08,
            (height ushr 8).toByte(), height.toByte(),
            (width ushr 8).toByte(), width.toByte(),
            0x01, 0x01, 0x11, 0x00,
        )

    /** A GIF logical screen descriptor plus the trailer. */
    private fun gif(width: Int = 320, height: Int = 200): ByteArray =
        "GIF89a".toByteArray(Charsets.US_ASCII) + le16(width) + le16(height) +
            byteArrayOf(0, 0, 0, 0x3b)

    /** A WebP file whose first chunk is VP8X (the extended header). */
    private fun webp(width: Int = 640, height: Int = 480): ByteArray {
        val chunk = "VP8X".toByteArray(Charsets.US_ASCII) + le32(10) + ByteArray(4) +
            le24(width - 1) + le24(height - 1)
        val body = "WEBP".toByteArray(Charsets.US_ASCII) + chunk
        return "RIFF".toByteArray(Charsets.US_ASCII) + le32(body.size) + body
    }

    private fun be32(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte(),
    )

    private fun le16(value: Int): ByteArray = byteArrayOf(value.toByte(), (value ushr 8).toByte())

    private fun le24(value: Int): ByteArray =
        byteArrayOf(value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte())

    private fun le32(value: Int): ByteArray = byteArrayOf(
        value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte(),
    )
}
