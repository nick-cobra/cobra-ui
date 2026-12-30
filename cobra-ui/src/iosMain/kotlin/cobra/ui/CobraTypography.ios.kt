package cobra.ui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle as SkFontStyle
import org.jetbrains.skia.FontVariation as SkFontVariation
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.CoreText.CTFontCopyAttribute
import platform.CoreText.CTFontCopyFamilyName
import platform.CoreText.CTFontCopyTable
import platform.CoreText.CTFontCopyVariation
import platform.CoreText.CTFontGetUnitsPerEm
import platform.CoreText.CTFontRef
import platform.CoreText.kCTFontTableTrak
import platform.CoreText.kCTFontURLAttribute
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.posix.memcpy
import platform.UIKit.UIAccessibilityIsBoldTextEnabled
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
import platform.UIKit.UIUserInterfaceIdiom
import platform.UIKit.UITraitCollection
import kotlin.math.abs

private const val AXIS_OPSZ = 0x6F70737A // 'opsz'
private const val AXIS_WGHT = 0x77676874 // 'wght'
private const val MIN_SF_OPSZ = 17f
private const val MAX_SF_OPSZ = 96f
private const val TYPOGRAPHY_CACHE_LIMIT = 32
private const val OPTICAL_FAMILY_CACHE_LIMIT = 64

/** Gives the font of a UIKit text style. Tests replace it, because an app cannot turn Bold Text on. */
internal fun interface IosFontSource {
    fun font(textStyle: String?, traits: UITraitCollection): UIFont
}

internal val UIKitFontSource = IosFontSource { textStyle, traits ->
    UIFont.preferredFontForTextStyle(style = textStyle, compatibleWithTraitCollection = traits)
}

internal val LocalIosFontSource: ProvidableCompositionLocal<IosFontSource> =
    staticCompositionLocalOf { UIKitFontSource }

private class LruCache<K, V>(private val maxEntries: Int) {
    private val map = LinkedHashMap<K, V>()

    fun getOrPut(key: K, compute: () -> V): V {
        val existing = map.remove(key)
        if (existing != null) {
            map[key] = existing
            return existing
        }
        val created = compute()
        map[key] = created
        while (map.size > maxEntries) {
            val eldest = map.keys.first()
            map.remove(eldest)
        }
        return created
    }
}

private data class IosTypographyCacheKey(
    val contentSizeCategory: String?,
    val legibilityWeight: Long,
    val userInterfaceIdiom: UIUserInterfaceIdiom,
    val isBoldTextEnabled: Boolean,
    val fontScaleBits: Int,
)

private val typographyCache = LruCache<IosTypographyCacheKey, CobraTypography>(TYPOGRAPHY_CACHE_LIMIT)
private val opticalFamilyCache = LruCache<Int, FontFamily>(OPTICAL_FAMILY_CACHE_LIMIT)

internal actual fun defaultCobraTypography(): CobraTypography = resolveIosTypography(
    traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(UIContentSizeCategoryLarge!!),
    fontScale = 1f,
)

/**
 * UIKit's points already follow the text size, and Compose multiplies `sp` by [fontScale], so divide
 * size, line height and CoreText `trak` letter spacing by it here.
 */
internal fun resolveIosTypography(
    traits: UITraitCollection,
    fontScale: Float,
    fonts: IosFontSource = UIKitFontSource,
): CobraTypography {
    if (fonts === UIKitFontSource) {
        val key = IosTypographyCacheKey(
            contentSizeCategory = traits.preferredContentSizeCategory,
            legibilityWeight = traits.legibilityWeight,
            userInterfaceIdiom = traits.userInterfaceIdiom,
            isBoldTextEnabled = UIAccessibilityIsBoldTextEnabled(),
            fontScaleBits = fontScale.toRawBits(),
        )
        return typographyCache.getOrPut(key) { buildIosTypography(traits, fontScale, fonts) }
    }
    return buildIosTypography(traits, fontScale, fonts)
}

private fun buildIosTypography(
    traits: UITraitCollection,
    fontScale: Float,
    fonts: IosFontSource,
): CobraTypography {
    fun style(textStyle: String?): TextStyle {
        val font = fonts.font(textStyle, traits)
        val trackingPoints = resolveTrakDeltaPoints(font)
        val letterSpacing = if (trackingPoints != null) {
            (trackingPoints / fontScale).sp
        } else {
            TextUnit.Unspecified
        }
        val fontFamily = if (isAppleSystemFont(font)) {
            val opsz = resolveOpticalSize(font)
            if (opsz > MIN_SF_OPSZ) sfProOpticalFamily(opsz) else null
        } else {
            null
        }
        return systemTextStyle(
            size = (font.pointSize / fontScale).sp,
            lineHeight = (font.lineHeight / fontScale).sp,
            weight = font.composeWeight(),
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
        )
    }
    return CobraTypography(
        largeTitle = style(UIFontTextStyleLargeTitle),
        title = style(UIFontTextStyleTitle2),
        headline = style(UIFontTextStyleHeadline),
        body = style(UIFontTextStyleBody),
        secondary = style(UIFontTextStyleSubheadline),
        caption = style(UIFontTextStyleFootnote),
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun <T> withCTFont(font: UIFont, block: (CTFontRef) -> T): T {
    val ref = CFBridgingRetain(font) ?: error("CFBridgingRetain returned null for UIFont")
    try {
        return block(ref.reinterpret())
    } finally {
        CFRelease(ref)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun isAppleSystemFont(font: UIFont): Boolean = withCTFont(font) { ctFont ->
    val rawName = CTFontCopyFamilyName(ctFont) ?: return@withCTFont false
    val familyName = CFBridgingRelease(rawName) as? String ?: return@withCTFont false
    familyName == ".AppleSystemUIFont" || familyName.startsWith(".SF")
}

@OptIn(ExperimentalForeignApi::class)
private fun resolveVariationAxis(font: UIFont, axisTag: Int): Float? = withCTFont(font) { ctFont ->
    val raw = CTFontCopyVariation(ctFont) ?: return@withCTFont null
    val map = CFBridgingRelease(raw) as? Map<*, *> ?: return@withCTFont null
    map.entries.firstOrNull { (k, _) -> (k as? NSNumber)?.intValue == axisTag }
        ?.let { (_, v) -> (v as? NSNumber)?.doubleValue?.toFloat() }
}

private fun resolveOpticalSize(font: UIFont): Float =
    (resolveVariationAxis(font, AXIS_OPSZ) ?: font.pointSize.toFloat())
        .coerceIn(MIN_SF_OPSZ, MAX_SF_OPSZ)

/**
 * Parses the AAT `trak` table's normal track (`0.0`) at [font]'s point size.
 *
 * Skia's HarfBuzz shaper does not call `hb_font_set_ptem`, so HarfBuzz skips `trak` completely.
 * CoreText truncates interpolated FUnits to integer before scaling to points.
 */
@OptIn(ExperimentalForeignApi::class)
internal fun resolveTrakDeltaPoints(font: UIFont): Double? = withCTFont(font) { ctFont ->
    val table = CTFontCopyTable(ctFont, kCTFontTableTrak, 0u) ?: return@withCTFont null
    try {
        val rawLen = CFDataGetLength(table)
        if (rawLen < 12L || rawLen > Int.MAX_VALUE.toLong()) return@withCTFont null
        val len = rawLen.toInt()
        val ptr = CFDataGetBytePtr(table) ?: return@withCTFont null
        fun hasRange(offset: Int, byteCount: Long): Boolean =
            offset >= 0 && byteCount >= 0L && offset <= len && byteCount <= (len - offset).toLong()
        fun u16(o: Int): Int = ((ptr[o].toInt() and 0xFF) shl 8) or (ptr[o + 1].toInt() and 0xFF)
        fun i16(o: Int): Int {
            val v = u16(o)
            return if (v >= 0x8000) v - 0x10000 else v
        }
        fun i32(o: Int): Int =
            ((ptr[o].toInt() and 0xFF) shl 24) or
                ((ptr[o + 1].toInt() and 0xFF) shl 16) or
                ((ptr[o + 2].toInt() and 0xFF) shl 8) or
                (ptr[o + 3].toInt() and 0xFF)
        fun fixed(o: Int): Double = i32(o).toDouble() / 65536.0

        val horizOffset = u16(6)
        if (horizOffset == 0 || !hasRange(horizOffset, 8L)) return@withCTFont null
        val nTracks = u16(horizOffset)
        val nSizes = u16(horizOffset + 2)
        val sizeTableOffset = i32(horizOffset + 4)
        if (nSizes <= 0 || !hasRange(sizeTableOffset, nSizes.toLong() * 4L)) return@withCTFont null

        val sizes = DoubleArray(nSizes) { i -> fixed(sizeTableOffset + i * 4) }
        val pointSize = font.pointSize
        val upm = CTFontGetUnitsPerEm(ctFont).toDouble()
        if (upm <= 0.0) return@withCTFont null

        for (t in 0 until nTracks) {
            val entryOffLong = horizOffset.toLong() + 8L + t.toLong() * 8L
            if (entryOffLong > len.toLong() - 8L) break
            val entryOff = entryOffLong.toInt()
            if (abs(fixed(entryOff)) < 0.0001) {
                val valOff = u16(entryOff + 6)
                if (!hasRange(valOff, nSizes.toLong() * 2L)) return@withCTFont null
                val vals = DoubleArray(nSizes) { s -> i16(valOff + s * 2).toDouble() }
                val fUnits = when {
                    pointSize <= sizes.first() -> vals.first()
                    pointSize >= sizes.last() -> vals.last()
                    else -> {
                        var i = 0
                        while (i + 1 < nSizes && sizes[i + 1] < pointSize) i++
                        val frac = (pointSize - sizes[i]) / (sizes[i + 1] - sizes[i])
                        vals[i] + frac * (vals[i + 1] - vals[i])
                    }
                }
                return@withCTFont fUnits.toInt().toDouble() * pointSize / upm
            }
        }
        null
    } finally {
        CFRelease(table)
    }
}

private val AllWeights = listOf(
    FontWeight.W100,
    FontWeight.W200,
    FontWeight.W300,
    FontWeight.W400,
    FontWeight.W500,
    FontWeight.W600,
    FontWeight.W700,
    FontWeight.W800,
    FontWeight.W900,
)

// CoreText prior to iOS 27 ignores `opsz` when cloning `.AppleSystemUIFont`; probe once at runtime
// and fall back to loading the system SF Pro font files via `kCTFontURLAttribute` when needed.
private val systemFontSupportsOpsz: Boolean by lazy {
    val base = FontMgr.default.legacyMakeTypeface(".AppleSystemUIFont", SkFontStyle.NORMAL)
        ?: return@lazy false
    val cloned = base.makeClone(arrayOf(SkFontVariation("opsz", 34f)))
    cloned.variations?.any { it.tag == "opsz" && abs(it.value - 34f) < 0.5f } == true
}

@OptIn(ExperimentalForeignApi::class)
private fun readFontBytes(font: UIFont): ByteArray? = withCTFont(font) { ctFont ->
    val rawUrl = CTFontCopyAttribute(ctFont, kCTFontURLAttribute) ?: return@withCTFont null
    val url = CFBridgingRelease(rawUrl) as? NSURL ?: return@withCTFont null
    val data = NSData.dataWithContentsOfURL(url) ?: return@withCTFont null
    val len = data.length.toInt()
    if (len <= 0) return@withCTFont null
    val src = data.bytes ?: return@withCTFont null
    ByteArray(len).also { out ->
        out.usePinned { pinned -> memcpy(pinned.addressOf(0), src, data.length) }
    }
}

private val sfProRegularBytes: ByteArray? by lazy {
    readFontBytes(UIFont.systemFontOfSize(17.0))
}

private val sfProItalicBytes: ByteArray? by lazy {
    readFontBytes(UIFont.italicSystemFontOfSize(17.0))
}

private val sfProSlotWeights: FloatArray by lazy {
    FloatArray(AllWeights.size) { index ->
        val sample = UIFont.systemFontOfSize(17.0, weight = UIKitWeights[index])
        resolveVariationAxis(sample, AXIS_WGHT) ?: AllWeights[index].weight.toFloat()
    }
}

@OptIn(ExperimentalTextApi::class)
private fun sfProOpticalFamily(opsz: Float): FontFamily =
    opticalFamilyCache.getOrPut(opsz.toRawBits()) {
        val systemVariations = FontVariation.Settings(FontVariation.Setting("opsz", opsz))
        if (systemFontSupportsOpsz) {
            return@getOrPut FontFamily(
                buildList(AllWeights.size * 2) {
                    for (weight in AllWeights) {
                        add(SystemFont(".AppleSystemUIFont", weight, FontStyle.Normal, systemVariations))
                        add(SystemFont(".AppleSystemUIFont", weight, FontStyle.Italic, systemVariations))
                    }
                },
            )
        }
        val regular = sfProRegularBytes
        val italic = sfProItalicBytes
        FontFamily(
            buildList(AllWeights.size * 2) {
                for ((index, weight) in AllWeights.withIndex()) {
                    val wght = sfProSlotWeights[index]
                    val loadedVars = FontVariation.Settings(
                        FontVariation.Setting("wght", wght),
                        FontVariation.Setting("opsz", opsz),
                    )
                    if (regular != null) {
                        add(Font("cobra-sf-ui-$opsz-${weight.weight}-n", regular, weight, FontStyle.Normal, loadedVars))
                    } else {
                        add(SystemFont(".AppleSystemUIFont", weight, FontStyle.Normal, systemVariations))
                    }
                    if (italic != null) {
                        add(Font("cobra-sf-ui-$opsz-${weight.weight}-i", italic, weight, FontStyle.Italic, loadedVars))
                    } else {
                        add(SystemFont(".AppleSystemUIFont", weight, FontStyle.Italic, systemVariations))
                    }
                }
            },
        )
    }

/** UIKit's weights in the order of [FontWeight.W100] to [FontWeight.W900]. */
private val UIKitWeights = listOf(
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

private fun UIFont.composeWeight(): FontWeight {
    val traits = fontDescriptor.objectForKey(UIFontDescriptorTraitsAttribute) as? Map<*, *>
    val weight = (traits?.get(UIFontWeightTrait) as? NSNumber)?.doubleValue ?: UIFontWeightRegular
    return FontWeight(100 * (1 + UIKitWeights.indices.minBy { abs(UIKitWeights[it] - weight) }))
}
