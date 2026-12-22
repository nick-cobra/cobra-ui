package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIAccessibilityBoldTextStatusDidChangeNotification
import platform.UIKit.UIContentSizeCategoryAccessibilityExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UIFont
import platform.UIKit.UIFontTextStyleBody
import platform.UIKit.UIFontTextStyleFootnote
import platform.UIKit.UIFontTextStyleHeadline
import platform.UIKit.UIFontTextStyleLargeTitle
import platform.UIKit.UIFontTextStyleSubheadline
import platform.UIKit.UIFontTextStyleTitle2
import platform.UIKit.UIFontWeightBold
import platform.UIKit.UIFontWeightRegular
import platform.UIKit.UITraitCollection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The role mapping, written out so that a wrong role in the library fails. */
private enum class Role(val textStyle: String?, val of: (CobraTypography) -> TextStyle) {
    LargeTitle(UIFontTextStyleLargeTitle, { it.largeTitle }),
    Title(UIFontTextStyleTitle2, { it.title }),
    Headline(UIFontTextStyleHeadline, { it.headline }),
    Body(UIFontTextStyleBody, { it.body }),
    Secondary(UIFontTextStyleSubheadline, { it.secondary }),
    Caption(UIFontTextStyleFootnote, { it.caption }),
}

private class DrawnText {
    val layouts = mutableMapOf<Role, TextLayoutResult>()
    var created = 0

    @Composable
    fun Content() {
        remember { ++created }
        Column(Modifier.width(200.dp).verticalScroll(rememberScrollState())) {
            for (role in Role.entries) {
                BasicText(
                    "Training starts at six and ends at eight",
                    style = role.of(CobraTheme.typography),
                    onTextLayout = { layouts[role] = it },
                )
            }
        }
    }

    fun weights() = Role.entries.map { layouts.getValue(it).layoutInput.style.fontWeight }

    fun assertMatches(category: String) {
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(category)
        for (role in Role.entries) {
            val font = UIFont.preferredFontForTextStyle(role.textStyle, compatibleWithTraitCollection = traits)
            val layout = layouts.getValue(role)
            val density = layout.layoutInput.density
            val points = with(density) { layout.layoutInput.style.fontSize.toPx() } / density.density
            val lines = layout.lineCount
            assertTrue(lines > 1, "$role at $category has one line")
            // Compose rounds the edges of a line down to whole pixels, so measure all of them together.
            val height = (layout.getLineBottom(lines - 1) - layout.getLineTop(0)) / lines / density.density
            assertEquals(font.pointSize, points.toDouble(), 0.5, "$role size at $category")
            assertEquals(font.lineHeight, height.toDouble(), 0.5, "$role line height at $category")
        }
    }
}

@OptIn(ExperimentalTestApi::class)
class CobraTypographyIosTest {
    private val default = UIContentSizeCategoryLarge!!
    private val largest = UIContentSizeCategoryAccessibilityExtraExtraExtraLarge!!

    @Test
    fun drawnTextHasTheSizeAndLineHeightOfUIKit() {
        for (category in listOf(default, UIContentSizeCategoryExtraExtraExtraLarge!!, largest)) {
            val drawn = DrawnText()
            composeWindow({ CobraTheme { drawn.Content() } }) {
                setTextSize(category)
                drawn.assertMatches(category)
                val fontScale = drawn.layouts.getValue(Role.Body).layoutInput.density.fontScale
                // Otherwise this test could not see a size that is scaled twice.
                if (category != default) assertTrue(fontScale > 1.2f, "Compose's font scale is $fontScale at $category")
            }
        }
    }

    @Test
    fun aFontScaleSetByTheAppDoesNotScaleTheTextAgain() {
        val drawn = DrawnText()
        val content = @Composable {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.7f)) {
                CobraTheme { drawn.Content() }
            }
        }
        composeWindow(content) { drawn.assertMatches(default) }
    }

    @Test
    fun aNewTextSizeChangesTheOpenScreenAndKeepsItsState() {
        val drawn = DrawnText()
        composeWindow({ CobraTheme { drawn.Content() } }) {
            for (category in listOf(default, largest, default)) {
                setTextSize(category)
                drawn.assertMatches(category)
            }
            assertEquals(1, drawn.created)
        }
    }

    @Test
    fun turningBoldTextOnChangesTheOpenScreenAndKeepsItsState() {
        // Not Compose state, so only the notification can tell the theme about the new fonts.
        var weight = UIFontWeightRegular
        val fonts = IosFontSource { _, _ -> UIFont.systemFontOfSize(17.0, weight = weight) }
        val drawn = DrawnText()
        val content = @Composable {
            CompositionLocalProvider(LocalIosFontSource provides fonts) { CobraTheme { drawn.Content() } }
        }
        composeWindow(content) {
            assertEquals(Role.entries.map { FontWeight.Normal }, drawn.weights())
            weight = UIFontWeightBold
            settle()
            assertEquals(Role.entries.map { FontWeight.Normal }, drawn.weights())

            NSNotificationCenter.defaultCenter.postNotificationName(
                aName = UIAccessibilityBoldTextStatusDidChangeNotification,
                `object` = null,
            )
            settle()

            assertEquals(Role.entries.map { FontWeight.Bold }, drawn.weights())
            assertEquals(1, drawn.created)
        }
    }

    @Test
    fun eachStyleHasTheWeightOfItsOwnFont() {
        for (bold in Role.entries) {
            val fonts = IosFontSource { textStyle, _ ->
                UIFont.systemFontOfSize(17.0, weight = if (textStyle == bold.textStyle) UIFontWeightBold else UIFontWeightRegular)
            }
            val typography = resolveIosTypography(UITraitCollection(), fontScale = 1f, fonts)
            for (role in Role.entries) {
                val expected = if (role == bold) FontWeight.Bold else FontWeight.Normal
                assertEquals(expected, role.of(typography).fontWeight, "$role while $bold is bold")
            }
        }
    }

    @Test
    fun theStylesSetNoColorFamilyOrLetterSpacing() {
        val typography = resolveIosTypography(UITraitCollection(), fontScale = 1f)
        for (role in Role.entries) {
            val style = role.of(typography)
            assertEquals(Color.Unspecified, style.color, "$role")
            assertEquals(null, style.fontFamily, "$role")
            assertEquals(TextUnit.Unspecified, style.letterSpacing, "$role")
        }
    }

    @Test
    fun outsideAThemeTheStylesAreThoseOfTheDefaultTextSize() = runComposeUiTest {
        var fallback: CobraTypography? = null
        setContent { fallback = CobraTheme.typography }
        waitForIdle()

        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        val expected = resolveIosTypography(traits, fontScale = 1f)
        for (role in Role.entries) {
            val style = role.of(assertNotNull(fallback))
            assertEquals(role.of(expected).fontSize.value, style.fontSize.value, 0.05f, "$role")
            assertEquals(role.of(expected).lineHeight.value, style.lineHeight.value, 0.05f, "$role")
            assertEquals(role.of(expected).fontWeight, style.fontWeight, "$role")
        }
    }
}
