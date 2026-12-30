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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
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
import platform.UIKit.UIFontTextStyleCallout
import platform.UIKit.UIFontTextStyleCaption2
import platform.UIKit.UIFontTextStyleFootnote
import platform.UIKit.UIFontTextStyleHeadline
import platform.UIKit.UIFontTextStyleLargeTitle
import platform.UIKit.UIFontTextStyleSubheadline
import platform.UIKit.UIFontTextStyleTitle1
import platform.UIKit.UIFontTextStyleTitle2
import platform.UIKit.UIFontTextStyleTitle3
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
import kotlin.test.assertFalse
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
    Title1(UIFontTextStyleTitle1, { it.title1 }),
    Title(UIFontTextStyleTitle2, { it.title }),
    Title3(UIFontTextStyleTitle3, { it.title3 }),
    Headline(UIFontTextStyleHeadline, { it.headline }),
    Body(UIFontTextStyleBody, { it.body }),
    Callout(UIFontTextStyleCallout, { it.callout }),
    Secondary(UIFontTextStyleSubheadline, { it.secondary }),
    Caption(UIFontTextStyleFootnote, { it.caption }),
    Caption2(UIFontTextStyleCaption2, { it.caption2 }),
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
        Column(Modifier.width(160.dp).verticalScroll(rememberScrollState())) {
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
            if (role == Role.LargeTitle || role == Role.Title1 || role == Role.Title || role == Role.Title3) {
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
            setTextSize(default)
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
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        for (overrideFontScale in listOf(null, 1.7f)) {
            val layouts = mutableMapOf<Role, TextLayoutResult>()
            val label = if (overrideFontScale == null) "default fontScale" else "fontScale=$overrideFontScale"
            composeWindow({
                val content = @Composable {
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
                }
                if (overrideFontScale == null) {
                    content()
                } else {
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density, fontScale = overrideFontScale),
                    ) {
                        content()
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
                    assertEquals(font.pointSize, points.toDouble(), 0.5, "$role size outside theme ($label)")
                    assertEquals(font.lineHeight, height.toDouble(), 0.5, "$role line height outside theme ($label)")
                    assertEquals(
                        uikitDescriptorWeight(font),
                        layout.layoutInput.style.fontWeight,
                        "$role weight outside theme ($label)",
                    )
                    assertEquals(uiWidth, layout.lineWidthPoints(), 1.0, "$role width outside theme ($label)")
                }
            }
        }
    }

    @Test
    fun concurrentTypographyAndOpticalFamilyResolutionsReturnSameInstance() = runBlocking {
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        val typographyGate = CompletableDeferred<Unit>()
        val typographyTasks = List(8) {
            async(Dispatchers.Default) {
                typographyGate.await()
                resolveIosTypography(traits, fontScale = 1.37f)
            }
        }
        typographyGate.complete(Unit)
        val typographyResults = typographyTasks.awaitAll()
        for (result in typographyResults) {
            assertSame(typographyResults.first(), result, "concurrent typography lookups must return the same instance")
        }

        val familyGate = CompletableDeferred<Unit>()
        val familyTasks = List(8) {
            async(Dispatchers.Default) {
                familyGate.await()
                resolveSfProOpticalFamily(37.25f).first
            }
        }
        familyGate.complete(Unit)
        val familyResults = familyTasks.awaitAll()
        for (result in familyResults) {
            assertSame(familyResults.first(), result, "concurrent optical family lookups must return the same instance")
        }
    }

    @Test
    fun parseTrakDeltaPointsRejectsMalformedTablesAndSelectsExactTrackZero() {
        fun buildTrakBytes(
            version: Int = 0x00010000,
            format: Int = 0,
            horizOffset: Int = 12,
            vertOffset: Int = 0,
            reserved: Int = 0,
            tracks: List<Pair<Int, ShortArray>> = listOf(0 to shortArrayOf(-40, 20)),
            sizes: List<Double> = listOf(10.0, 20.0),
            sizeTableOffsetOverride: Int? = null,
            valOffsetOverride: Int? = null,
            nameIndexOverride: Int? = null,
        ): ByteArray {
            val nTracks = tracks.size
            val nSizes = sizes.size
            val entriesEnd = 12 + 8 + nTracks * 8
            val sizeTableOffset = sizeTableOffsetOverride ?: entriesEnd
            val firstValOffset = valOffsetOverride ?: (entriesEnd + nSizes * 4)
            val totalSize = maxOf(
                entriesEnd,
                sizeTableOffset + nSizes * 4,
                firstValOffset + nTracks * nSizes * 2,
                64,
            )
            val out = ByteArray(totalSize)
            fun putU16(o: Int, v: Int) {
                out[o] = ((v ushr 8) and 0xFF).toByte()
                out[o + 1] = (v and 0xFF).toByte()
            }
            fun putI32(o: Int, v: Int) {
                out[o] = ((v ushr 24) and 0xFF).toByte()
                out[o + 1] = ((v ushr 16) and 0xFF).toByte()
                out[o + 2] = ((v ushr 8) and 0xFF).toByte()
                out[o + 3] = (v and 0xFF).toByte()
            }
            putI32(0, version)
            putU16(4, format)
            putU16(6, horizOffset)
            putU16(8, vertOffset)
            putU16(10, reserved)
            if (horizOffset in 12..(totalSize - 8)) {
                putU16(horizOffset, nTracks)
                putU16(horizOffset + 2, nSizes)
                putI32(horizOffset + 4, sizeTableOffset)
                if (sizeTableOffsetOverride == null || sizeTableOffset >= entriesEnd) {
                    for ((i, size) in sizes.withIndex()) {
                        val off = sizeTableOffset + i * 4
                        if (off in 0..(totalSize - 4)) {
                            putI32(off, (size * 65536.0).toInt())
                        }
                    }
                }
                for ((t, entry) in tracks.withIndex()) {
                    val (trackRaw, vals) = entry
                    val entryOff = horizOffset + 8 + t * 8
                    val valOff = valOffsetOverride ?: (firstValOffset + t * nSizes * 2)
                    if (entryOff in 0..(totalSize - 8)) {
                        putI32(entryOff, trackRaw)
                        putU16(entryOff + 4, nameIndexOverride ?: (256 + t))
                        putU16(entryOff + 6, valOff)
                    }
                    if (valOffsetOverride == null || valOff >= entriesEnd) {
                        for ((s, v) in vals.withIndex()) {
                            val vo = valOff + s * 2
                            if (vo in 0..(totalSize - 2)) {
                                putU16(vo, v.toInt())
                            }
                        }
                    }
                }
            }
            return out
        }

        val valid = buildTrakBytes()
        val delta = assertNotNull(parseTrakDeltaPoints(valid, pointSize = 15.0, unitsPerEm = 2048.0))
        // Linear interpolation between -40 and +20 at 15 pt gives -10 FUnits.
        assertEquals(-10.0 * 15.0 / 2048.0, delta, 1e-9, "valid interpolated delta")

        assertNull(parseTrakDeltaPoints(buildTrakBytes(version = 0x00020000), 15.0, 2048.0), "wrong version")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(format = 1), 15.0, 2048.0), "wrong format")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(reserved = 1), 15.0, 2048.0), "nonzero reserved")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(horizOffset = 0), 15.0, 2048.0), "zero horizOffset")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(horizOffset = 8), 15.0, 2048.0), "horizOffset inside header")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(vertOffset = 4), 15.0, 2048.0), "vertOffset inside header")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(sizeTableOffsetOverride = 0), 15.0, 2048.0), "zero sizeTableOffset")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(sizeTableOffsetOverride = 12), 15.0, 2048.0), "sizeTable overlaps TrackData")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(valOffsetOverride = 0), 15.0, 2048.0), "zero value offset")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(valOffsetOverride = 12), 15.0, 2048.0), "value offset overlaps TrackData")
        assertNull(
            parseTrakDeltaPoints(buildTrakBytes(valOffsetOverride = 12 + 8 + 8), 15.0, 2048.0),
            "value offset overlaps sizeTable",
        )
        assertNull(parseTrakDeltaPoints(buildTrakBytes(sizes = listOf(12.0, 12.0)), 15.0, 2048.0), "duplicate sizes")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(sizes = listOf(17.0, 12.0)), 15.0, 2048.0), "decreasing sizes")

        // Tiny nonzero negative track (-1/65536 = -0.00001526) before exact track 0 must be skipped.
        val nearZero = buildTrakBytes(
            tracks = listOf(
                -1 to shortArrayOf(-500, -500),
                0 to shortArrayOf(-40, -40),
            ),
        )
        val exactDelta = assertNotNull(parseTrakDeltaPoints(nearZero, pointSize = 15.0, unitsPerEm = 2048.0))
        assertEquals(-40.0 * 15.0 / 2048.0, exactDelta, 1e-9, "must select exact track 0 instead of -1/65536")

        // A valid track 0 followed by a later horizontal track with an out-of-bounds value offset must fail.
        val badLaterTrack = buildTrakBytes(
            tracks = listOf(
                0 to shortArrayOf(-40, -40),
                1 to shortArrayOf(10, 10),
            ),
        ).also { bytes ->
            val secondEntryOff = 12 + 8 + 8
            val badValOff = bytes.size + 4
            bytes[secondEntryOff + 6] = ((badValOff ushr 8) and 0xFF).toByte()
            bytes[secondEntryOff + 7] = (badValOff and 0xFF).toByte()
        }
        assertNull(
            parseTrakDeltaPoints(badLaterTrack, pointSize = 15.0, unitsPerEm = 2048.0),
            "later horizontal track with out-of-bounds value offset",
        )

        // A vertical TrackData header that fits in the table but whose declared entries extend past EOF must fail.
        val truncatedVert = buildTrakBytes(vertOffset = 56).also { bytes ->
            // At offset 56, an 8-byte header fits in 64 bytes, but nTracks=1 needs 8 more bytes (to offset 72).
            bytes[56] = 0
            bytes[57] = 1
            bytes[58] = 0
            bytes[59] = 1
            bytes[60] = 0
            bytes[61] = 0
            bytes[62] = 0
            bytes[63] = 56
        }
        assertNull(
            parseTrakDeltaPoints(truncatedVert, pointSize = 15.0, unitsPerEm = 2048.0),
            "vertical TrackData whose declared entries extend past EOF",
        )

        // Out-of-order track records (0 followed by -65536) violate AAT ascending track order.
        val outOfOrderTracks = buildTrakBytes(
            tracks = listOf(
                0 to shortArrayOf(-40, -40),
                -65536 to shortArrayOf(10, 10),
            ),
        )
        assertNull(
            parseTrakDeltaPoints(outOfOrderTracks, pointSize = 15.0, unitsPerEm = 2048.0),
            "out-of-order track records",
        )

        // A horizontal track value array overlapping the vertical TrackData header must be rejected.
        val crossRegionOverlap = ByteArray(64).also { bytes ->
            fun putU16(o: Int, v: Int) {
                bytes[o] = ((v ushr 8) and 0xFF).toByte()
                bytes[o + 1] = (v and 0xFF).toByte()
            }
            fun putI32(o: Int, v: Int) {
                bytes[o] = ((v ushr 24) and 0xFF).toByte()
                bytes[o + 1] = ((v ushr 16) and 0xFF).toByte()
                bytes[o + 2] = ((v ushr 8) and 0xFF).toByte()
                bytes[o + 3] = (v and 0xFF).toByte()
            }
            // Header: version 1.0, format 0, horizOffset=12, vertOffset=32, reserved=0.
            putI32(0, 0x00010000)
            putU16(4, 0)
            putU16(6, 12)
            putU16(8, 32)
            putU16(10, 0)
            // Horiz TrackData at [12, 28): nTracks=1, nSizes=1, sizeTableOffset=28 ([28, 32)).
            putU16(12, 1)
            putU16(14, 1)
            putI32(16, 28)
            // Horiz entry 0: track 0, valOff=32 (overlaps vert TrackData header!).
            putI32(20, 0)
            putU16(24, 256)
            putU16(26, 32)
            // Horiz size table [28, 32): 12.0 pt.
            putI32(28, 12 * 65536)
            // Vert TrackData at [32, 48): nTracks=1, nSizes=1, sizeTableOffset=48 ([48, 52)), valOff=52 ([52, 54)).
            putU16(32, 1)
            putU16(34, 1)
            putI32(36, 48)
            putI32(40, 0)
            putU16(44, 257)
            putU16(46, 52)
            putI32(48, 12 * 65536)
            putU16(52, 0)
        }
        assertNull(
            parseTrakDeltaPoints(crossRegionOverlap, pointSize = 15.0, unitsPerEm = 2048.0),
            "horizontal value array overlapping vertical TrackData header",
        )

        assertNull(parseTrakDeltaPoints(buildTrakBytes(nameIndexOverride = 255), 15.0, 2048.0), "horiz nameIndex <= 255")
        assertNull(parseTrakDeltaPoints(buildTrakBytes(nameIndexOverride = 32768), 15.0, 2048.0), "horiz nameIndex >= 32768")

        // Valid disjoint horizontal + vertical tables except vertical track nameIndex is 0 (outside 256..32767).
        val badVertNameIndex = ByteArray(64).also { bytes ->
            fun putU16(o: Int, v: Int) {
                bytes[o] = ((v ushr 8) and 0xFF).toByte()
                bytes[o + 1] = (v and 0xFF).toByte()
            }
            fun putI32(o: Int, v: Int) {
                bytes[o] = ((v ushr 24) and 0xFF).toByte()
                bytes[o + 1] = ((v ushr 16) and 0xFF).toByte()
                bytes[o + 2] = ((v ushr 8) and 0xFF).toByte()
                bytes[o + 3] = (v and 0xFF).toByte()
            }
            putI32(0, 0x00010000)
            putU16(4, 0)
            putU16(6, 12)
            putU16(8, 34)
            putU16(10, 0)
            // Horiz TrackData [12, 28), sizeTable [28, 32), values [32, 34).
            putU16(12, 1)
            putU16(14, 1)
            putI32(16, 28)
            putI32(20, 0)
            putU16(24, 256)
            putU16(26, 32)
            putI32(28, 12 * 65536)
            putU16(32, 0)
            // Vert TrackData [34, 50), sizeTable [50, 54), values [54, 56), invalid nameIndex=0.
            putU16(34, 1)
            putU16(36, 1)
            putI32(38, 50)
            putI32(42, 0)
            putU16(46, 0)
            putU16(48, 54)
            putI32(50, 12 * 65536)
            putU16(54, 0)
        }
        assertNull(
            parseTrakDeltaPoints(badVertNameIndex, pointSize = 15.0, unitsPerEm = 2048.0),
            "vert nameIndex outside 256..32767",
        )
    }

    @Test
    fun inMemorySfntFallbackMatchesUIKitWidthsForRegularBoldAndItalic() {
        val regularBytes = assertNotNull(serializeCTFontToSfnt(UIFont.systemFontOfSize(17.0)), "regular SFNT")
        val italicBytes = assertNotNull(serializeCTFontToSfnt(UIFont.italicSystemFontOfSize(17.0)), "italic SFNT")
        assertTrue(regularBytes.isNotEmpty(), "regular SFNT bytes empty")
        assertTrue(italicBytes.isNotEmpty(), "italic SFNT bytes empty")

        val largeTitleFamily = buildLoadedSfProOpticalFamily(34f, regularBytes, italicBytes)
        val titleFamily = buildLoadedSfProOpticalFamily(22f, regularBytes, italicBytes)
        val cases = listOf(
            Triple("largeTitle:regular", UIFont.systemFontOfSize(34.0), TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Normal, fontFamily = largeTitleFamily)),
            Triple("largeTitle:bold", UIFont.systemFontOfSize(34.0, weight = UIFontWeightBold), TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Normal, fontFamily = largeTitleFamily)),
            Triple("largeTitle:italic", UIFont.italicSystemFontOfSize(34.0), TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic, fontFamily = largeTitleFamily)),
            Triple("title:regular", UIFont.systemFontOfSize(22.0), TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Normal, fontFamily = titleFamily)),
            Triple("title:bold", UIFont.systemFontOfSize(22.0, weight = UIFontWeightBold), TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Normal, fontFamily = titleFamily)),
            Triple("title:italic", UIFont.italicSystemFontOfSize(22.0), TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic, fontFamily = titleFamily)),
        )

        val layouts = mutableMapOf<String, TextLayoutResult>()
        composeWindow({
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                for ((key, uikitFont, baseStyle) in cases) {
                    val tracking = assertNotNull(resolveTrakDeltaPoints(uikitFont), "$key trak")
                    BasicText(
                        PROSE,
                        style = baseStyle.copy(letterSpacing = tracking.sp),
                        softWrap = false,
                        maxLines = 1,
                        onTextLayout = { layouts[key] = it },
                    )
                }
            }
        }) {
            setTextSize(default)
            for ((key, uikitFont, _) in cases) {
                val uiWidth = uikitLineWidthPoints(PROSE, uikitFont)
                val composeWidth = layouts.getValue(key).lineWidthPoints()
                assertEquals(uiWidth, composeWidth, 1.0, "$key SFNT width (ui=$uiWidth, compose=$composeWidth)")
            }
        }
    }

    @Test
    fun opticalFamilyFailureIsNotCachedAndRecoversWhenBytesBecomeAvailable() {
        val regularBytes = assertNotNull(serializeCTFontToSfnt(UIFont.systemFontOfSize(17.0)), "regular SFNT")
        val italicBytes = assertNotNull(serializeCTFontToSfnt(UIFont.italicSystemFontOfSize(17.0)), "italic SFNT")

        val missingRegular = buildOpticalFamily(34f, { null }, { italicBytes }, useSystemFont = false)
        assertFalse(missingRegular.second, "missing regular bytes must not be marked cacheable")

        val missingItalic = buildOpticalFamily(34f, { regularBytes }, { null }, useSystemFont = false)
        assertFalse(missingItalic.second, "missing italic bytes must not be marked cacheable")

        val recovered = buildOpticalFamily(34f, { regularBytes }, { italicBytes }, useSystemFont = false)
        assertTrue(recovered.second, "complete regular and italic bytes must be cacheable")
    }

    @Test
    fun outsideThemeRecoversOpticalSizingAfterTransientFontByteLoadFailure() {
        val originalLoader = iosOpticalFontBytesLoader
        val originalOverride = iosSystemFontSupportsOpszOverride
        val traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(default)
        val largeTitleFont = UIFont.preferredFontForTextStyle(UIFontTextStyleLargeTitle, compatibleWithTraitCollection = traits)
        val titleFont = UIFont.preferredFontForTextStyle(UIFontTextStyleTitle2, compatibleWithTraitCollection = traits)
        try {
            iosSystemFontSupportsOpszOverride = false
            resetIosTypographyCachesForTest()
            iosOpticalFontBytesLoader = { null }

            var failedTypography: CobraTypography? = null
            composeWindow({
                failedTypography = CobraTheme.typography
            }) {
                setTextSize(default)
            }
            assertNotNull(failedTypography, "outside-theme typography during failure")

            // Restore working in-memory SFNT bytes and verify LocalCobraTypography recomputes outside CobraTheme.
            iosOpticalFontBytesLoader = { font -> serializeCTFontToSfnt(font) }

            var recoveredTypography: CobraTypography? = null
            val layouts = mutableMapOf<String, TextLayoutResult>()
            composeWindow({
                val typography = CobraTheme.typography
                recoveredTypography = typography
                Column(Modifier.horizontalScroll(rememberScrollState())) {
                    BasicText(
                        PROSE,
                        style = typography.largeTitle,
                        softWrap = false,
                        maxLines = 1,
                        onTextLayout = { layouts["largeTitle"] = it },
                    )
                    BasicText(
                        PROSE,
                        style = typography.title,
                        softWrap = false,
                        maxLines = 1,
                        onTextLayout = { layouts["title"] = it },
                    )
                }
            }) {
                setTextSize(default)
                val uiLargeTitle = uikitLineWidthPoints(PROSE, largeTitleFont)
                val uiTitle = uikitLineWidthPoints(PROSE, titleFont)
                assertEquals(uiLargeTitle, layouts.getValue("largeTitle").lineWidthPoints(), 1.0, "recovered largeTitle width")
                assertEquals(uiTitle, layouts.getValue("title").lineWidthPoints(), 1.0, "recovered title width")
            }

            var thirdTypography: CobraTypography? = null
            composeWindow({
                thirdTypography = CobraTheme.typography
            }) {
                setTextSize(default)
            }

            assertNotSame(
                failedTypography,
                recoveredTypography,
                "outside-theme default must not retain partial fallback after bytes become available",
            )
            assertSame(
                recoveredTypography,
                thirdTypography,
                "recovered outside-theme default must be cached",
            )
        } finally {
            iosOpticalFontBytesLoader = originalLoader
            iosSystemFontSupportsOpszOverride = originalOverride
            resetIosTypographyCachesForTest()
        }
    }
}
