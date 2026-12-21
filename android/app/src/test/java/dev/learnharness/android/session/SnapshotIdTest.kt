package dev.learnharness.android.session

import learnharness.contracts.ImageMimeType
import learnharness.contracts.ImageSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotIdTest {
    @Test
    fun snapshotIdIsSha256OfDecodedBytes() {
        val snapshot = ImageSnapshot(
            mimeType = ImageMimeType.PNG,
            data = "aGVsbG8=", // "hello"
            width = 1,
            height = 1,
        )
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            snapshot.snapshotId(),
        )
        assertTrue(Regex("^[a-f0-9]{64}$").matches(snapshot.snapshotId()))
    }
}
