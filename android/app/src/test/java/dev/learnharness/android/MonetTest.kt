package dev.learnharness.android

import androidx.compose.ui.graphics.Color
import com.learnharness.android.ui.theme.hueDegrees
import com.learnharness.android.ui.theme.monetColors
import org.junit.Assert.assertTrue
import org.junit.Test

class MonetTest {
    @Test
    fun blueSeedStaysBlue() {
        val seed = Color(0xFF3B82F6)
        val hue = hueDegrees(seed)
        assertTrue("expected blue hue near 210, got $hue", hue in 190f..235f)

        val scheme = monetColors(seed)
        assertTrue(
            "primary should be blue-dominant",
            scheme.lhAccent.blue > scheme.lhAccent.red &&
                scheme.lhAccent.blue >= scheme.lhAccent.green,
        )
        assertTrue(
            "background should carry a blue tint",
            scheme.background.blue >= scheme.background.red,
        )
    }
}
