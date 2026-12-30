package cobra.ui

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.reinterpret
import platform.CoreFoundation.CFRelease
import platform.CoreText.CTLineCreateWithAttributedString
import platform.CoreText.CTLineGetTypographicBounds
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSAttributedString
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.create
import platform.UIKit.NSFontAttributeName
import platform.UIKit.UIAccessibilityBoldTextStatusDidChangeNotification
import platform.UIKit.UIContentSizeCategoryAccessibilityExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UIFont
import platform.UIKit.UIFontDescriptorTraitsAttribute
import platform.UIKit.UIFontTextStyleBody
import platform.UIKit.UIFontTextStyleFootnote
import platform.UIKit.UIFontTextStyleHeadline
import platform.UIKit.UIFontTextStyleLargeTitle
import platform.UIKit.UIFontTextStyleSubheadline
import platform.UIKit.UIFontTextStyleTitle2
import platform.UIKit.UIFontWeightBlack
import platform.UIKit.UIFontWeightBold
import platform.UIKit.UIFontWeightHeavy
import platform.UIKit.UIFontWeightLight
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UIFontWeightRegular
import platform.UIKit.UIFontWeightSemibold
import platform.UIKit.UIFontWeightThin
import platform.UIKit.UIFontWeightTrait
import platform.UIKit.UIFontWeightUltraLight
import platform.UIKit.UILegibilityWeightBold
import platform.UIKit.UITraitCollection
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val PROSE = "Training starts at six and ends at eight"
private const val LABEL = "Session notes"
private const val CAPS_NUMS = "JIRA-1428 Q4 SUMMARY"

/** The role mapping, written out so that a wrong role in the library fails. */
private enum class Role(val textStyle: String?, val of: (CobraTypography) -> TextStyle) {
    LargeTitle(UIFontTextStyleLargeTitle, { it.largeTitle }),
    Title(UIFontTextStyleTitle2, { it.title }),
    Headline(UIFontTextStyleHeadline, { it.headline }),
    Body(UIFontTextStyleBody, { it.body }),
    Secondary(UIFontTextStyleSubheadline, { it.secondary }),
    Caption(UIFontTextStyleFootnote, { it.caption }),
}

@OptIn(ExperimentalForeignApi::class)
private fun uikitLineWidthPoints(text: String, font: UIFont): Double {
    val attr = NSAttributedString.create(
        string = text,
        attributes = mapOf(NSFontAttributeName to font),
    )
    val attrRef = CFBridgingRetain(attr) ?: error("CFBridgingRetain returned null for NSAttributedString")
    try {
        val line = CTLineCreateWithAttributedString(attrRef.reinterpret())
            ?: error("CTLineCreateWithAttributedString returned null")
        try {
            return CTLineGetTypographicBounds(line, null, null, null)
        } finally {
            CFRelease(line)
        }
    } finally {
        CFRelease(attrRef)
    }
}

private val TestUIKitWeights = listOf(
    UIFontWeightUltraLight,
    UIFontWeightThin,
    UIFontWeightLight,
    UIFontWeightRegular,
    UIFontWeightMedium,
    UIFontWeightSemibold,
    UIFontWeightBold,
    UIFontWeightHeavy,
    UIFontWeightBlack,
)

private fun uikitDescriptorWeight(font: UIFont): FontWeight {
    val traits = font.fontDescriptor.objectForKey(UIFontDescriptorTraitsAttribute) as? Map<*, *>
    val weight = (traits?.get(UIFontWeightTrait) as? NSNumber)?.doubleValue ?: UIFontWeightRegular
    return FontWeight(100 * (1 + TestUIKitWeights.indices.minBy { abs(TestUIKitWeights[it] - weight) }))
}

private fun TextLayoutResult.lineWidthPoints(): Double =
    (getLineRight(0) - getLineLeft(0)).toDouble() / layoutInput.density.density.toDouble()

private class DrawnText {
    val layouts = mutableMapOf<Role, TextLayoutResult>()
    var created = 0

    @Composable
    fun Content() {
        remember { ++created }
        Column(Modifier.width(200.dp).verticalScroll(rememberScrollState())) {
            for (role in Role.entries) {
                BasicText(
                    PROSE,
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

class CobraTypographyIosTest {
    private val default = UIContentSizeCategoryLarge!!
    private val xxxl = UIContentSizeCategoryExtraExtraExtraLarge!!
    private val largest = UIContentSizeCategoryAccessibilityExtraExtraExtraLarge!!

    @Test
    fun drawnTextHasTheSizeAndLineHeightOfUIKit() {
        for (category in listOf(default, xxxl, largest)) {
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
    fun drawnTextMatchesUIKitWidthAcrossDynamicTypeAndStrings() {
        val strings = listOf("PROSE" to PROSE, "LABEL" to LABEL, "CAPS" to CAPS_NUMS)
        for (category in listOf(default, xxxl, largest)) {
            val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(category)
            val layouts = mutableMapOf<String, TextLayoutResult>()
            composeWindow({
                CobraTheme {
                    Column(Modifier.horizontalScroll(rememberScrollState())) {
                        for (role in Role.entries) {
                            val style = role.of(CobraTheme.typography)
                            for ((name, text) in strings) {
                                BasicText(
                                    text,
                                    style = style,
                                    softWrap = false,
                                    maxLines = 1,
                                    onTextLayout = { layouts["${role.name}:$name"] = it },
                                )
                            }
                        }
                    }
                }
            }) {
                setTextSize(category)
                for ((name, text) in strings) {
                    var totalAbsError = 0.0
                    for (role in Role.entries) {
                        val font = UIFont.preferredFontForTextStyle(role.textStyle, compatibleWithTraitCollection = traits)
                        val uiWidth = uikitLineWidthPoints(text, font)
                        val composeWidth = layouts.getValue("${role.name}:$name").lineWidthPoints()
                        val err = abs(composeWidth - uiWidth)
                        totalAbsError += err
                        assertEquals(
                            uiWidth,
                            composeWidth,
                            1.0,
                            "$role $name width at $category (ui=$uiWidth, compose=$composeWidth)",
                        )
                    }
                    val avgAbsError = totalAbsError / Role.entries.size
                    assertTrue(
                        avgAbsError <= 0.5,
                        "$name average abs width error at $category was $avgAbsError pt (limit 0.5 pt)",
                    )
                }
            }
        }
    }

    @Test
    fun aFontScaleSetByTheAppDoesNotScaleTheTextAgain() {
        val drawn = DrawnText()
        val singleLineLayouts = mutableMapOf<Role, TextLayoutResult>()
        val content = @Composable {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.7f)) {
                CobraTheme {
                    drawn.Content()
                    Column(Modifier.horizontalScroll(rememberScrollState())) {
                        for (role in Role.entries) {
                            BasicText(
                                PROSE,
                                style = role.of(CobraTheme.typography),
                                softWrap = false,
                                maxLines = 1,
                                onTextLayout = { singleLineLayouts[role] = it },
                            )
                        }
                    }
                }
            }
        }
        composeWindow(content) {
            drawn.assertMatches(default)
            val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
            for (role in Role.entries) {
                val font = UIFont.preferredFontForTextStyle(role.textStyle, compatibleWithTraitCollection = traits)
                val uiWidth = uikitLineWidthPoints(PROSE, font)
                val composeWidth = singleLineLayouts.getValue(role).lineWidthPoints()
                assertEquals(uiWidth, composeWidth, 1.0, "$role width with overridden fontScale=1.7")
            }
        }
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
    fun theStylesSetNoColorAndResolveNativeTrackingAndOpticalFamily() {
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        val typography = resolveIosTypography(traits, fontScale = 1f)
        for (role in Role.entries) {
            val font = UIFont.preferredFontForTextStyle(role.textStyle, compatibleWithTraitCollection = traits)
            val expectedTracking = assertNotNull(resolveTrakDeltaPoints(font), "$role trak")
            val style = role.of(typography)
            assertEquals(Color.Unspecified, style.color, "$role color")
            if (role == Role.LargeTitle || role == Role.Title) {
                assertNotNull(style.fontFamily, "$role fontFamily")
            } else {
                assertNull(style.fontFamily, "$role fontFamily")
            }
            assertEquals(expectedTracking.toFloat(), style.letterSpacing.value, 0.001f, "$role letterSpacing")
        }
    }

    @Test
    fun copyBoldAndItalicMatchUIKitAndMultilingualFallbackDrawsRealGlyphs() {
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        val bodyFont = UIFont.preferredFontForTextStyle(UIFontTextStyleBody, compatibleWithTraitCollection = traits)
        val titleFont = UIFont.preferredFontForTextStyle(UIFontTextStyleTitle2, compatibleWithTraitCollection = traits)
        val bodyPt = bodyFont.pointSize
        val titlePt = titleFont.pointSize
        val layouts = mutableMapOf<String, TextLayoutResult>()
        val scripts = listOf(
            "emoji" to ("⚽️🏆🎯" to 3),
            "cjk" to ("日本語" to 3),
            "arabic" to ("مرحبا" to 5),
            "thai" to ("สวัสดี" to 4),
            "hebrew" to ("שלום" to 4),
        )

        composeWindow({
            CobraTheme {
                val body = CobraTheme.typography.body
                val title = CobraTheme.typography.title
                val bodyDefaultStyle = TextStyle(
                    fontSize = bodyPt.sp,
                    fontFamily = FontFamily.Default,
                    letterSpacing = body.letterSpacing,
                )
                val titleDefaultStyle = TextStyle(
                    fontSize = titlePt.sp,
                    fontFamily = FontFamily.Default,
                    letterSpacing = title.letterSpacing,
                )
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    BasicText(PROSE, style = body.copy(fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1, onTextLayout = { layouts["body:bold"] = it })
                    BasicText(PROSE, style = body.copy(fontStyle = FontStyle.Italic), softWrap = false, maxLines = 1, onTextLayout = { layouts["body:italic"] = it })
                    BasicText(PROSE, style = title.copy(fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1, onTextLayout = { layouts["title:bold"] = it })
                    BasicText(PROSE, style = title.copy(fontStyle = FontStyle.Italic), softWrap = false, maxLines = 1, onTextLayout = { layouts["title:italic"] = it })
                    for ((key, pair) in scripts) {
                        val (text, clusters) = pair
                        BasicText(text, style = body, softWrap = false, maxLines = 1, onTextLayout = { layouts["body:$key"] = it })
                        BasicText(text, style = bodyDefaultStyle, softWrap = false, maxLines = 1, onTextLayout = { layouts["body:$key:default"] = it })
                        BasicText(text, style = title, softWrap = false, maxLines = 1, onTextLayout = { layouts["title:$key"] = it })
                        BasicText(text, style = titleDefaultStyle, softWrap = false, maxLines = 1, onTextLayout = { layouts["title:$key:default"] = it })
                        BasicText("\u0378".repeat(clusters), style = title, softWrap = false, maxLines = 1, onTextLayout = { layouts["title:$key:notdef"] = it })
                    }
                }
            }
        }) {
            val uiBodyBold = uikitLineWidthPoints(PROSE, UIFont.systemFontOfSize(bodyPt, weight = UIFontWeightBold))
            val uiBodyItalic = uikitLineWidthPoints(PROSE, UIFont.italicSystemFontOfSize(bodyPt))
            assertEquals(uiBodyBold, layouts.getValue("body:bold").lineWidthPoints(), 1.0, "body bold copy width")
            assertEquals(uiBodyItalic, layouts.getValue("body:italic").lineWidthPoints(), 1.0, "body italic copy width")

            val uiTitleBold = uikitLineWidthPoints(PROSE, UIFont.systemFontOfSize(titlePt, weight = UIFontWeightBold))
            val uiTitleItalic = uikitLineWidthPoints(PROSE, UIFont.italicSystemFontOfSize(titlePt))
            assertEquals(uiTitleBold, layouts.getValue("title:bold").lineWidthPoints(), 1.0, "title bold copy width")
            assertEquals(uiTitleItalic, layouts.getValue("title:italic").lineWidthPoints(), 1.0, "title italic copy width")

            for ((key, _) in scripts) {
                val bodyWidth = layouts.getValue("body:$key").lineWidthPoints()
                val bodyDefaultWidth = layouts.getValue("body:$key:default").lineWidthPoints()
                assertEquals(bodyDefaultWidth, bodyWidth, 0.1, "$key body width vs FontFamily.Default")

                val titleWidth = layouts.getValue("title:$key").lineWidthPoints()
                val titleDefaultWidth = layouts.getValue("title:$key:default").lineWidthPoints()
                val titleNotdefWidth = layouts.getValue("title:$key:notdef").lineWidthPoints()
                assertTrue(titleWidth > 0.0, "$key title width must be positive")
                assertTrue(
                    abs(titleWidth - titleNotdefWidth) > 1.0,
                    "$key title width ($titleWidth) too close to .notdef ($titleNotdefWidth)",
                )
                assertEquals(
                    titleDefaultWidth,
                    titleWidth,
                    titleDefaultWidth * 0.15,
                    "$key title width vs FontFamily.Default (actual=$titleWidth, default=$titleDefaultWidth)",
                )
            }
        }
    }

    @Test
    fun resolvedTypographyIsCachedAndBypassedForCustomFontSources() {
        val largeTraits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        val xxxlTraits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(xxxl)
        val boldTraits = UITraitCollection.traitCollectionWithTraitsFromCollections(
            listOf(
                largeTraits,
                UITraitCollection.traitCollectionWithLegibilityWeight(UILegibilityWeightBold),
            ),
        )

        val first = resolveIosTypography(largeTraits, fontScale = 1f)
        val second = resolveIosTypography(largeTraits, fontScale = 1f)
        assertSame(first, second, "identical traits and fontScale must return the cached instance")

        val differentCategory = resolveIosTypography(xxxlTraits, fontScale = 1f)
        assertNotSame(first, differentCategory, "changing content size category must invalidate the cache")

        val differentLegibility = resolveIosTypography(boldTraits, fontScale = 1f)
        assertNotSame(first, differentLegibility, "changing legibilityWeight must invalidate the cache")

        val differentScale = resolveIosTypography(largeTraits, fontScale = 1.5f)
        assertNotSame(first, differentScale, "changing fontScale must invalidate the cache")

        val customSource = IosFontSource { _, _ -> UIFont.systemFontOfSize(17.0, weight = UIFontWeightRegular) }
        val customFirst = resolveIosTypography(largeTraits, fontScale = 1f, fonts = customSource)
        val customSecond = resolveIosTypography(largeTraits, fontScale = 1f, fonts = customSource)
        assertNotSame(customFirst, customSecond, "custom IosFontSource must bypass the cache")
    }

    @Test
    fun outsideAThemeTheStylesMatchUIKitAtTheDefaultTextSize() {
        val layouts = mutableMapOf<Role, TextLayoutResult>()
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        composeWindow({
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                for (role in Role.entries) {
                    BasicText(
                        PROSE,
                        style = role.of(CobraTheme.typography),
                        softWrap = false,
                        maxLines = 1,
                        onTextLayout = { layouts[role] = it },
                    )
                }
            }
        }) {
            setTextSize(default)
            for (role in Role.entries) {
                val font = UIFont.preferredFontForTextStyle(role.textStyle, compatibleWithTraitCollection = traits)
                val layout = layouts.getValue(role)
                val density = layout.layoutInput.density
                val points = with(density) { layout.layoutInput.style.fontSize.toPx() } / density.density
                val height = (layout.getLineBottom(0) - layout.getLineTop(0)) / density.density
                val uiWidth = uikitLineWidthPoints(PROSE, font)
                assertEquals(font.pointSize, points.toDouble(), 0.5, "$role size outside theme")
                assertEquals(font.lineHeight, height.toDouble(), 0.5, "$role line height outside theme")
                assertEquals(
                    uikitDescriptorWeight(font),
                    layout.layoutInput.style.fontWeight,
                    "$role weight outside theme",
                )
                assertEquals(uiWidth, layout.lineWidthPoints(), 1.0, "$role width outside theme")
            }
        }
    }
}
