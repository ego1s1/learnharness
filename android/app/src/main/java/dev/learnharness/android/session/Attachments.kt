package dev.learnharness.android.session

import dev.learnharness.core.ports.ImageSnapshot as StorageImageSnapshot
import learnharness.contracts.ImageMimeType
import learnharness.contracts.ImageSnapshot
import learnharness.contracts.LhImageBlock
import learnharness.contracts.LhTextBlock
import learnharness.contracts.LhUserBlocks
import java.util.Base64
import java.util.Locale

/**
 * The attachments slice: turn picked image bytes into a storable
 * [ImageSnapshot], and build the learner content blocks a send carries.
 *
 * Pure JVM by design: bytes come through the [ByteSource] seam and headers are
 * parsed by hand, so the whole path is unit-testable without Android's
 * BitmapFactory. The desktop learner-image pipeline
 * (`src/agent/tools/learner-image.ts`, `learner-image-dimensions.ts`, and
 * `nativeInlineImageContent` in `src/core/native-messages.ts`) is the source
 * for the limits, the header geometry and the block order.
 */

/** The bytes of one picked image. The Android wiring reads a content URI;
 *  tests pass a literal array. */
fun interface ByteSource {
    fun read(): ByteArray
}

/** The formats the desktop learner-image path recognizes, by magic bytes. */
enum class ImageFormat(val mimeType: String) {
    PNG("image/png"),
    JPEG("image/jpeg"),
    WEBP("image/webp"),
    GIF("image/gif");

    /**
     * The snapshot mime for this format, or null when the record contract
     * ([ImageMimeType]) cannot store it. The contract keeps only PNG and JPEG
     * (the desktop normalizer's output); WebP and GIF are still detected so a
     * refusal can name what was picked.
     */
    val snapshotMimeType: ImageMimeType?
        get() = when (this) {
            PNG -> ImageMimeType.PNG
            JPEG -> ImageMimeType.JPEG
            WEBP, GIF -> null
        }

    companion object {
        /** The format for a declared mime, ignoring parameters and case. */
        fun fromMimeType(mimeType: String): ImageFormat? {
            val base = mimeType.substringBefore(';').trim().lowercase()
            return entries.firstOrNull { it.mimeType == base }
        }
    }
}

/** The desktop learner-image limits (`learner-image-dimensions.ts`). */
object AttachmentLimits {
    /** 25 MiB of source bytes. */
    const val MAX_BYTES: Int = 25 * 1024 * 1024

    /** 16 megapixels. */
    const val MAX_PIXELS: Long = 16_000_000L

    /** 8192 pixels per side. */
    const val MAX_SIDE: Int = 8192
}

/** Header geometry: what the image declares before any pixels are decoded. */
data class ImageDimensions(val width: Int, val height: Int)

/** Why a picked image was not attached. Typed so the composer can phrase it. */
sealed interface AttachmentRefusal {
    /** One-line, already-phrased explanation. */
    val message: String

    /** The source bytes exceed [limit]. */
    data class TooLarge(val bytes: Int, val limit: Int = AttachmentLimits.MAX_BYTES) : AttachmentRefusal {
        override val message: String
            get() = "Image is ${mib(bytes)} MiB; the limit is ${mib(limit)} MiB"
    }

    /** The bytes are not a recognized image, or a recognized one the record
     *  contract cannot store ([format] is null when nothing was recognized). */
    data class UnsupportedFormat(val format: ImageFormat?) : AttachmentRefusal {
        override val message: String
            get() = when (format) {
                null -> "Not a supported image (png, jpeg, webp, gif)"
                else -> "${format.mimeType} images are not supported yet; attach a png or jpeg"
            }
    }

    /** The declared geometry is empty or over the desktop limits. */
    data class TooManyPixels(val dimensions: ImageDimensions) : AttachmentRefusal {
        override val message: String
            get() = "Image is ${dimensions.width}x${dimensions.height}; " +
                "the limit is 16 megapixels and 8192 pixels per side"
    }

    /** The header could not be read (truncated, malformed, or a read error). */
    data class Unreadable(val reason: String) : AttachmentRefusal {
        override val message: String
            get() = "Could not read the image: $reason"
    }
}

private fun mib(bytes: Int): String =
    String.format(Locale.ROOT, "%.1f", bytes / (1024.0 * 1024.0))

/** One prepare outcome: the snapshot to keep, or the typed reason it was refused. */
sealed interface AttachmentResult {
    data class Accepted(val snapshot: ImageSnapshot) : AttachmentResult

    data class Refused(val refusal: AttachmentRefusal) : AttachmentResult
}

/**
 * Reads [source] once and, when the bytes are a supported image within the
 * limits, returns the base64 [ImageSnapshot] with its header geometry.
 *
 * The order mirrors the desktop: size guard, mime sniff, contract support,
 * geometry, pixel guard. Every failure is a typed [AttachmentRefusal]; nothing
 * is thrown for bad input.
 */
fun prepareAttachment(source: ByteSource): AttachmentResult {
    val bytes = try {
        source.read()
    } catch (error: Exception) {
        return AttachmentResult.Refused(AttachmentRefusal.Unreadable(error.message ?: error.javaClass.simpleName))
    }
    if (bytes.size > AttachmentLimits.MAX_BYTES) {
        return AttachmentResult.Refused(AttachmentRefusal.TooLarge(bytes.size))
    }
    val format = sniffImageFormat(bytes)
        ?: return AttachmentResult.Refused(AttachmentRefusal.UnsupportedFormat(null))
    val mimeType = format.snapshotMimeType
        ?: return AttachmentResult.Refused(AttachmentRefusal.UnsupportedFormat(format))
    val dimensions = imageDimensions(bytes, format)
        ?: return AttachmentResult.Refused(AttachmentRefusal.Unreadable("could not read ${format.mimeType} dimensions"))
    if (!dimensions.withinLimits()) {
        return AttachmentResult.Refused(AttachmentRefusal.TooManyPixels(dimensions))
    }
    return AttachmentResult.Accepted(
        ImageSnapshot(
            mimeType = mimeType,
            data = Base64.getEncoder().encodeToString(bytes),
            width = dimensions.width,
            height = dimensions.height,
        ),
    )
}

private fun ImageDimensions.withinLimits(): Boolean =
    width > 0 && height > 0 &&
        width <= AttachmentLimits.MAX_SIDE && height <= AttachmentLimits.MAX_SIDE &&
        width.toLong() * height <= AttachmentLimits.MAX_PIXELS

/**
 * The learner's send as native blocks, mirroring `nativeInlineImageContent`:
 * the text block first (only when non-empty), then one image block per
 * attachment, in order.
 */
fun learnerContentBlocks(text: String, images: List<ImageSnapshot>): LhUserBlocks =
    LhUserBlocks(
        buildList {
            if (text.isNotEmpty()) add(LhTextBlock(text))
            images.forEach { add(LhImageBlock(data = it.data, mimeType = it.mimeType.wire)) }
        },
    )

/** SHA-256 identity the store requires: hex digest of decoded bytes. */
fun ImageSnapshot.snapshotId(): String {
    val bytes = Base64.getDecoder().decode(data)
    return java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}

/** The storage view of a prepared snapshot (`ChatStore.saveImageSnapshot`). */
fun ImageSnapshot.toStorageSnapshot(): StorageImageSnapshot =
    StorageImageSnapshot(mimeType = mimeType.wire, data = data, width = width, height = height)

/**
 * A stored user image block as a snapshot the transcript can draw, or null
 * when the block cannot be represented: unknown or unstorable mime, empty or
 * malformed base64, or an unreadable header.
 */
fun LhImageBlock.toSnapshotOrNull(): ImageSnapshot? {
    val format = ImageFormat.fromMimeType(mimeType) ?: return null
    val snapshotMime = format.snapshotMimeType ?: return null
    if (data.isBlank()) return null
    val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    val dimensions = imageDimensions(bytes, format) ?: return null
    return ImageSnapshot(mimeType = snapshotMime, data = data, width = dimensions.width, height = dimensions.height)
}

// ─── header parsing ─────────────────────────────────────────────────────────

private val PNG_SIGNATURE =
    byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)

/** The format of [bytes] by magic bytes, or null when it is none of the four. */
fun sniffImageFormat(bytes: ByteArray): ImageFormat? = when {
    bytes.startsWith(PNG_SIGNATURE) -> ImageFormat.PNG
    bytes.size >= 3 && bytes.u8(0) == 0xff && bytes.u8(1) == 0xd8 && bytes.u8(2) == 0xff &&
        (bytes.size < 4 || bytes.u8(3) != 0xf7) -> ImageFormat.JPEG
    bytes.asciiAt(0, "GIF87a") || bytes.asciiAt(0, "GIF89a") -> ImageFormat.GIF
    bytes.asciiAt(0, "RIFF") && bytes.asciiAt(8, "WEBP") -> ImageFormat.WEBP
    else -> null
}

/**
 * The declared width and height from the header, or null when the header is
 * truncated or malformed. Never allocates a decoded pixel buffer.
 */
fun imageDimensions(bytes: ByteArray, format: ImageFormat): ImageDimensions? = when (format) {
    ImageFormat.PNG -> pngDimensions(bytes)
    ImageFormat.JPEG -> jpegDimensions(bytes)
    ImageFormat.GIF -> gifDimensions(bytes)
    ImageFormat.WEBP -> webpDimensions(bytes)
}

private fun pngDimensions(b: ByteArray): ImageDimensions? {
    if (b.size < 24) return null
    // IHDR must be the first chunk: length 13, then the type.
    if (b.u32be(8) != 13L || !b.asciiAt(12, "IHDR")) return null
    return dimensions(b.u32be(16).toInt(), b.u32be(20).toInt())
}

private val JPEG_SOF_MARKERS =
    setOf(0xc0, 0xc1, 0xc2, 0xc3, 0xc5, 0xc6, 0xc7, 0xc9, 0xca, 0xcb, 0xcd, 0xce, 0xcf)

private fun jpegDimensions(b: ByteArray): ImageDimensions? {
    var at = 2
    while (at < b.size) {
        if (b.u8(at++) != 0xff) return null
        while (at < b.size && b.u8(at) == 0xff) at++
        if (at >= b.size) return null
        val marker = b.u8(at++)
        // Start of scan / end of image: no frame header before them.
        if (marker == 0xda || marker == 0xd9) return null
        if (at + 1 >= b.size) return null
        val length = b.u16be(at)
        if (length < 2 || at + length > b.size) return null
        if (marker in JPEG_SOF_MARKERS) {
            if (length < 8) return null
            // Segment: length, precision, height (2), width (2).
            return dimensions(b.u16be(at + 5), b.u16be(at + 3))
        }
        at += length
    }
    return null
}

private fun gifDimensions(b: ByteArray): ImageDimensions? {
    if (b.size < 10) return null
    // The logical screen descriptor: width then height, little-endian.
    return dimensions(b.u16le(6), b.u16le(8))
}

private fun webpDimensions(b: ByteArray): ImageDimensions? {
    if (b.size < 12) return null
    val end = b.u32le(4) + 8
    if (end > b.size.toLong()) return null
    var at = 12
    while (at + 8 <= end) {
        val size = b.u32le(at + 4)
        val start = at + 8
        if (start + size > end) return null
        when {
            b.asciiAt(at, "VP8X") && size >= 10 ->
                return dimensions(1 + b.u24le(start + 4), 1 + b.u24le(start + 7))

            b.asciiAt(at, "VP8 ") && size >= 10 ->
                return dimensions(b.u16le(start + 6) and 0x3fff, b.u16le(start + 8) and 0x3fff)

            b.asciiAt(at, "VP8L") && size >= 5 && b.u8(start) == 0x2f -> {
                val bits = b.u32le(start + 1)
                return dimensions(
                    (bits and 0x3fff).toInt() + 1,
                    ((bits shr 14) and 0x3fff).toInt() + 1,
                )
            }
        }
        // Chunks are padded to an even length.
        at = (start + size + size % 2).toInt()
    }
    return null
}

/** Geometry that is worth carrying: empty sides are not a picture. */
private fun dimensions(width: Int, height: Int): ImageDimensions? =
    if (width > 0 && height > 0) ImageDimensions(width, height) else null

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

private fun ByteArray.asciiAt(offset: Int, text: String): Boolean {
    if (offset < 0 || offset + text.length > size) return false
    return text.indices.all { u8(offset + it) == text[it].code }
}

private fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xff

private fun ByteArray.u16be(at: Int): Int = (u8(at) shl 8) or u8(at + 1)

private fun ByteArray.u16le(at: Int): Int = u8(at) or (u8(at + 1) shl 8)

private fun ByteArray.u24le(at: Int): Int = u8(at) or (u8(at + 1) shl 8) or (u8(at + 2) shl 16)

private fun ByteArray.u32be(at: Int): Long =
    (u8(at).toLong() shl 24) or (u8(at + 1).toLong() shl 16) or
        (u8(at + 2).toLong() shl 8) or u8(at + 3).toLong()

private fun ByteArray.u32le(at: Int): Long =
    u8(at).toLong() or (u8(at + 1).toLong() shl 8) or
        (u8(at + 2).toLong() shl 16) or (u8(at + 3).toLong() shl 24)
