package cobra.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccentForegroundTest {
    @Test
    fun everyAppAccentGetsAReadableForeground() {
        val steps = (0..255 step 5).toList()
        for (red in steps) for (green in steps) for (blue in steps) {
            val accent = Color(red, green, blue)
            val contrast = contrast(accent, accentForeground(accent, platformAccent = Color.Blue))
            assertTrue(contrast >= 4.5f, "($red, $green, $blue) has $contrast:1")
        }
    }

    @Test
    fun theMoreReadableForegroundIsChosenWhereBlackAndWhiteAreNearlyEqual() {
        val justDarker = Color(0xFF008750)
        assertTrue(contrast(justDarker, Color.White) > contrast(justDarker, Color.Black))
        assertEquals(Color.White, accentForeground(justDarker, platformAccent = Color.Blue))
        val justLighter = Color(0xFF008850)
        assertTrue(contrast(justLighter, Color.Black) > contrast(justLighter, Color.White))
        assertEquals(Color.Black, accentForeground(justLighter, platformAccent = Color.Blue))
    }

    @Test
    fun aTranslucentAppAccentIsJudgedWithoutItsAlpha() {
        assertEquals(Color.Black, accentForeground(Color(0x33FF9500), platformAccent = Color.Blue))
        assertEquals(Color.White, accentForeground(Color(0x330052CC), platformAccent = Color.Blue))
    }

    @Test
    fun aPlatformAccentOfMediumBrightnessKeepsItsWhiteForeground() {
        assertEquals(Color.White, accentForeground(appAccent = null, platformAccent = Color(0xFFFF9500)))
        assertEquals(Color.Black, accentForeground(appAccent = null, platformAccent = Color(0xFFD0BCFF)))
    }

    private fun contrast(first: Color, second: Color): Float {
        val (dark, light) = listOf(first.luminance(), second.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }
}
