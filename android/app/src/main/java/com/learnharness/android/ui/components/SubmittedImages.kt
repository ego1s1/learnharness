package com.learnharness.android.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.learnharness.android.ui.design.LhRadius
import com.learnharness.android.ui.design.LhSpacing
import com.learnharness.android.ui.design.LhType
import com.learnharness.android.ui.design.lhPalette
import com.learnharness.android.ui.design.uiStyle
import learnharness.contracts.ImageSnapshot
import java.util.Base64

/**
 * Submitted learner images (`components/submitted-images.tsx`): the decoded
 * pictures in a wrap row, or the count line when there is nothing to draw.
 *
 * The desktop caps a preview at five lines of prose
 * (`calc(var(--lh-prose-size) * var(--lh-prose-leading) * 5)`); the phone's
 * prose line is [LhType.lgLine] (23.2sp), so the cap is 116dp here.
 *
 * A saved raster can pass every shape check and still not decode (a corrupt
 * base64 payload, a format this device's BitmapFactory does not know), so a
 * failed decode falls back exactly like an empty list.
 */
@Composable
fun SubmittedImages(
    images: List<ImageSnapshot>,
    modifier: Modifier = Modifier,
    imageCount: Int = images.size,
) {
    val decoded = images.mapNotNull { image -> rememberDecoded(image) }
    if (decoded.isEmpty()) {
        if (imageCount > 0) {
            LhText(
                text = if (imageCount == 1) "[image attached]" else "[$imageCount images attached]",
                modifier = modifier,
                style = uiStyle(LhType.xs, lhPalette().mutedForeground),
            )
        }
        return
    }
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(LhSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(LhSpacing.x2),
    ) {
        decoded.forEachIndexed { index, bitmap ->
            Image(
                bitmap = bitmap,
                contentDescription = "Submitted image ${index + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .heightIn(max = SubmittedImageSize)
                    .widthIn(max = SubmittedImageSize)
                    .clip(RoundedCornerShape(LhRadius.md)),
            )
        }
    }
}

/** Five prose lines: 23.2sp * 5, the desktop preview cap. */
private val SubmittedImageSize = 116.dp

@Composable
private fun rememberDecoded(image: ImageSnapshot): ImageBitmap? =
    remember(image.mimeType, image.data) { decode(image) }

private fun decode(image: ImageSnapshot): ImageBitmap? {
    val bytes = runCatching { Base64.getDecoder().decode(image.data) }.getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}
