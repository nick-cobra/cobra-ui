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
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle as SkFontStyle
import org.jetbrains.skia.FontVariation as SkFontVariation
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.CoreText.CTFontCopyAttribute
import platform.CoreText.CTFontCopyAvailableTables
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
import platform.Foundation.NSLock
import platform.Foundation.NSNumber
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.posix.memcpy
import platform.UIKit.UIAccessibilityIsBoldTextEnabled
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
import platform.UIKit.UIUserInterfaceIdiom
import platform.UIKit.UITraitCollection
import kotlin.math.abs

private const val AXIS_OPSZ = 0x6F70737A // 'opsz'
private const val AXIS_WGHT = 0x77676874 // 'wght'
private const val SFNT_VERSION_TRUE_TYPE = 0x00010000u
private const val SFNT_VERSION_CFF = 0x4F54544Fu // 'OTTO'
private const val TABLE_TAG_CFF = 0x43464620u // 'CFF '
private const val TABLE_TAG_CFF2 = 0x43464632u // 'CFF2'
private const val TABLE_TAG_HEAD = 0x68656164u // 'head'
private const val HEAD_CHECKSUM_ADJUSTMENT = 0xB1B0AFBAu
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
    private val lock = NSLock()
    private val map = LinkedHashMap<K, V>()

    fun getOrPut(key: K, compute: () -> V): V = getOrPutIf(key) { compute() to true }

    fun getOrPutIf(key: K, compute: () -> Pair<V, Boolean>): V {
        lock.lock()
        try {
            val existing = map.remove(key)
            if (existing != null) {
                map[key] = existing
                return existing
            }
            val (created, shouldCache) = compute()
            if (shouldCache) {
                map[key] = created
                while (map.size > maxEntries) {
                    val eldest = map.keys.first()
                    map.remove(eldest)
                }
            }
            return created
        } finally {
            lock.unlock()
        }
    }

    fun clear() {
        lock.lock()
        try {
            map.clear()
        } finally {
            lock.unlock()
        }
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

internal actual fun defaultCobraTypography(fontScale: Float): CobraTypography = resolveIosTypography(
    traits = UITraitCollection.traitCollectionWithPreferredContentSizeCategory(UIContentSizeCategoryLarge!!),
    fontScale = fontScale,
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
    val safeFontScale = if (fontScale.isFinite() && fontScale > 0f) fontScale else 1f
    if (fonts === UIKitFontSource) {
        val key = IosTypographyCacheKey(
            contentSizeCategory = traits.preferredContentSizeCategory,
            legibilityWeight = traits.legibilityWeight,
            userInterfaceIdiom = traits.userInterfaceIdiom,
            isBoldTextEnabled = UIAccessibilityIsBoldTextEnabled(),
            fontScaleBits = safeFontScale.toRawBits(),
        )
        return typographyCache.getOrPutIf(key) { buildIosTypography(traits, safeFontScale, fonts) }
    }
    return buildIosTypography(traits, safeFontScale, fonts).first
}

private fun buildIosTypography(
    traits: UITraitCollection,
    fontScale: Float,
    fonts: IosFontSource,
): Pair<CobraTypography, Boolean> {
    var allOpticalFamiliesCacheable = true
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
            if (opsz > MIN_SF_OPSZ) {
                val (family, cacheable) = resolveSfProOpticalFamily(opsz)
                if (!cacheable) allOpticalFamiliesCacheable = false
                family
            } else {
                null
            }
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
    val typography = CobraTypography(
        largeTitle = style(UIFontTextStyleLargeTitle),
        title = style(UIFontTextStyleTitle2),
        headline = style(UIFontTextStyleHeadline),
        body = style(UIFontTextStyleBody),
        secondary = style(UIFontTextStyleSubheadline),
        caption = style(UIFontTextStyleFootnote),
        title1 = style(UIFontTextStyleTitle1),
        title3 = style(UIFontTextStyleTitle3),
        callout = style(UIFontTextStyleCallout),
        caption2 = style(UIFontTextStyleCaption2),
    )
    return typography to allOpticalFamiliesCacheable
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
        val bytes = ByteArray(len)
        bytes.usePinned { pinned -> memcpy(pinned.addressOf(0), ptr, rawLen.toULong()) }
        val upm = CTFontGetUnitsPerEm(ctFont).toDouble()
        parseTrakDeltaPoints(bytes, font.pointSize, upm)
    } finally {
        CFRelease(table)
    }
}

internal fun parseTrakDeltaPoints(bytes: ByteArray, pointSize: Double, unitsPerEm: Double): Double? {
    val len = bytes.size.toLong()
    if (len < 12L || !pointSize.isFinite() || pointSize <= 0.0 || !unitsPerEm.isFinite() || unitsPerEm <= 0.0) {
        return null
    }
    fun hasRange(offset: Long, byteCount: Long): Boolean =
        offset >= 0L && byteCount >= 0L && offset <= len && byteCount <= len - offset
    fun overlaps(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Boolean =
        aStart < bEnd && bStart < aEnd
    fun u16(o: Int): Int = ((bytes[o].toInt() and 0xFF) shl 8) or (bytes[o + 1].toInt() and 0xFF)
    fun i16(o: Int): Int {
        val v = u16(o)
        return if (v >= 0x8000) v - 0x10000 else v
    }
    fun i32(o: Int): Int =
        ((bytes[o].toInt() and 0xFF) shl 24) or
            ((bytes[o + 1].toInt() and 0xFF) shl 16) or
            ((bytes[o + 2].toInt() and 0xFF) shl 8) or
            (bytes[o + 3].toInt() and 0xFF)
    fun u32(o: Int): Long = i32(o).toLong() and 0xFFFFFFFFL
    fun fixed(o: Int): Double = i32(o).toDouble() / 65536.0

    // AAT trak header: version 1.0 (0x00010000), format 0, horizOffset, vertOffset, reserved 0.
    if (i32(0) != 0x00010000 || u16(4) != 0 || u16(10) != 0) return null
    val horizOffset = u16(6).toLong()
    val vertOffset = u16(8).toLong()

    class ValidTrackData(
        val nSizes: Int,
        val sizes: DoubleArray,
        val zeroTrackValOffset: Int,
    )

    val usedRegions = mutableListOf(0L to 12L)
    fun claimRegion(start: Long, end: Long): Boolean {
        if (start < 12L || end > len || end <= start) return false
        if (usedRegions.any { (a, b) -> overlaps(start, end, a, b) }) return false
        usedRegions.add(start to end)
        return true
    }

    fun validateTrackData(tableOffset: Long): ValidTrackData? {
        if (tableOffset < 12L || !hasRange(tableOffset, 8L)) return null
        val nTracks = u16(tableOffset.toInt())
        val nSizes = u16(tableOffset.toInt() + 2)
        val sizeTableOffset = u32(tableOffset.toInt() + 4)
        if (nTracks <= 0 || nSizes <= 0) return null

        val entriesEnd = tableOffset + 8L + nTracks.toLong() * 8L
        if (!hasRange(tableOffset, entriesEnd - tableOffset)) return null
        if (!claimRegion(tableOffset, entriesEnd)) return null

        val sizeTableBytes = nSizes.toLong() * 4L
        if (!hasRange(sizeTableOffset, sizeTableBytes)) return null
        if (!claimRegion(sizeTableOffset, sizeTableOffset + sizeTableBytes)) return null

        val sizes = DoubleArray(nSizes) { i -> fixed(sizeTableOffset.toInt() + i * 4) }
        if (sizes.first() <= 0.0) return null
        for (i in 0 until nSizes - 1) {
            if (sizes[i + 1] <= sizes[i]) return null
        }

        val valBytes = nSizes.toLong() * 2L
        var zeroTrackValOffset = -1
        var prevTrackRaw = 0
        for (t in 0 until nTracks) {
            val entryOff = (tableOffset + 8L + t.toLong() * 8L).toInt()
            val trackRaw = i32(entryOff)
            if (t > 0 && trackRaw <= prevTrackRaw) return null
            prevTrackRaw = trackRaw
            val nameIndex = u16(entryOff + 4)
            if (nameIndex !in 256..32767) return null
            val valOff = u16(entryOff + 6).toLong()
            if (!hasRange(valOff, valBytes)) return null
            if (!claimRegion(valOff, valOff + valBytes)) return null
            if (zeroTrackValOffset < 0 && trackRaw == 0) {
                zeroTrackValOffset = valOff.toInt()
            }
        }
        return ValidTrackData(nSizes, sizes, zeroTrackValOffset)
    }

    val horiz = validateTrackData(horizOffset) ?: return null
    if (vertOffset != 0L && validateTrackData(vertOffset) == null) return null
    if (horiz.zeroTrackValOffset < 0) return null

    val vals = DoubleArray(horiz.nSizes) { s -> i16(horiz.zeroTrackValOffset + s * 2).toDouble() }
    val fUnits = when {
        pointSize <= horiz.sizes.first() -> vals.first()
        pointSize >= horiz.sizes.last() -> vals.last()
        else -> {
            var i = 0
            while (i + 1 < horiz.nSizes && horiz.sizes[i + 1] < pointSize) i++
            val frac = (pointSize - horiz.sizes[i]) / (horiz.sizes[i + 1] - horiz.sizes[i])
            vals[i] + frac * (vals[i + 1] - vals[i])
        }
    }
    return fUnits.toInt().toDouble() * pointSize / unitsPerEm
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
// and fall back to loading the system SF Pro font bytes (URL read, then in-memory SFNT serialization)
// when needed.
private val systemFontSupportsOpsz: Boolean by lazy {
    val base = FontMgr.default.legacyMakeTypeface(".AppleSystemUIFont", SkFontStyle.NORMAL)
        ?: return@lazy false
    val cloned = base.makeClone(arrayOf(SkFontVariation("opsz", 34f)))
    cloned.variations?.any { it.tag == "opsz" && abs(it.value - 34f) < 0.5f } == true
}

@OptIn(ExperimentalForeignApi::class)
private fun readFontBytesFromUrl(font: UIFont): ByteArray? = withCTFont(font) { ctFont ->
    val rawUrl = CTFontCopyAttribute(ctFont, kCTFontURLAttribute) ?: return@withCTFont null
    val url = CFBridgingRelease(rawUrl) as? NSURL ?: return@withCTFont null
    val data = NSData.dataWithContentsOfURL(url) ?: return@withCTFont null
    val rawLen = data.length
    if (rawLen == 0uL || rawLen > Int.MAX_VALUE.toULong()) return@withCTFont null
    val len = rawLen.toInt()
    val src = data.bytes ?: return@withCTFont null
    ByteArray(len).also { out ->
        out.usePinned { pinned -> memcpy(pinned.addressOf(0), src, rawLen) }
    }
}

private fun writeU16(out: ByteArray, offset: Int, value: Int) {
    out[offset] = ((value ushr 8) and 0xFF).toByte()
    out[offset + 1] = (value and 0xFF).toByte()
}

private fun writeU32(out: ByteArray, offset: Int, value: UInt) {
    out[offset] = ((value shr 24) and 0xFFu).toByte()
    out[offset + 1] = ((value shr 16) and 0xFFu).toByte()
    out[offset + 2] = ((value shr 8) and 0xFFu).toByte()
    out[offset + 3] = (value and 0xFFu).toByte()
}

private fun sfntChecksum(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): UInt {
    var sum = 0u
    var i = 0
    val end = length
    while (i < end) {
        val b0 = if (i < end) (bytes[offset + i].toUInt() and 0xFFu) else 0u
        val b1 = if (i + 1 < end) (bytes[offset + i + 1].toUInt() and 0xFFu) else 0u
        val b2 = if (i + 2 < end) (bytes[offset + i + 2].toUInt() and 0xFFu) else 0u
        val b3 = if (i + 3 < end) (bytes[offset + i + 3].toUInt() and 0xFFu) else 0u
        sum += (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        i += 4
    }
    return sum
}

@OptIn(ExperimentalForeignApi::class)
internal fun serializeCTFontToSfnt(font: UIFont): ByteArray? = withCTFont(font) { ctFont ->
    val rawTables = CTFontCopyAvailableTables(ctFont, 0u) ?: return@withCTFont null
    val tables = try {
        val count = CFArrayGetCount(rawTables)
        if (count <= 0L || count > 0xFFFFL) return@withCTFont null
        buildList(count.toInt()) {
            for (i in 0L until count) {
                val rawTag = CFArrayGetValueAtIndex(rawTables, i) ?: continue
                val tag = rawTag.toLong().toUInt()
                val cfData = CTFontCopyTable(ctFont, tag, 0u) ?: continue
                try {
                    val rawLen = CFDataGetLength(cfData)
                    if (rawLen < 0L || rawLen > Int.MAX_VALUE.toLong()) return@withCTFont null
                    val len = rawLen.toInt()
                    val body = ByteArray(len)
                    if (len > 0) {
                        val ptr = CFDataGetBytePtr(cfData) ?: return@withCTFont null
                        body.usePinned { pinned -> memcpy(pinned.addressOf(0), ptr, rawLen.toULong()) }
                    }
                    if (tag == TABLE_TAG_HEAD && body.size >= 12) {
                        body[8] = 0
                        body[9] = 0
                        body[10] = 0
                        body[11] = 0
                    }
                    add(tag to body)
                } finally {
                    CFRelease(cfData)
                }
            }
        }.sortedBy { (tag, _) -> tag }
    } finally {
        CFRelease(rawTables)
    }

    if (tables.isEmpty() || tables.size > 0xFFFF) return@withCTFont null
    val numTables = tables.size
    val sfntVersion = if (tables.any { (tag, _) -> tag == TABLE_TAG_CFF || tag == TABLE_TAG_CFF2 }) {
        SFNT_VERSION_CFF
    } else {
        SFNT_VERSION_TRUE_TYPE
    }

    val headerSize = 12L + numTables.toLong() * 16L
    var totalSize = headerSize
    for ((_, body) in tables) {
        val padded = (body.size.toLong() + 3L) and 3L.inv()
        totalSize += padded
        if (totalSize > Int.MAX_VALUE.toLong()) return@withCTFont null
    }

    var maxPow2 = 1
    var entrySelector = 0
    while (maxPow2 * 2 <= numTables) {
        maxPow2 *= 2
        entrySelector++
    }
    val searchRange = maxPow2 * 16
    val rangeShift = numTables * 16 - searchRange

    val out = ByteArray(totalSize.toInt())
    writeU32(out, 0, sfntVersion)
    writeU16(out, 4, numTables)
    writeU16(out, 6, searchRange)
    writeU16(out, 8, entrySelector)
    writeU16(out, 10, rangeShift)

    var dataOffset = headerSize.toInt()
    var headOffset = -1
    var headLength = 0
    for ((index, entry) in tables.withIndex()) {
        val (tag, body) = entry
        val dirOffset = 12 + index * 16
        val checkSum = sfntChecksum(body)
        writeU32(out, dirOffset, tag)
        writeU32(out, dirOffset + 4, checkSum)
        writeU32(out, dirOffset + 8, dataOffset.toUInt())
        writeU32(out, dirOffset + 12, body.size.toUInt())
        if (body.isNotEmpty()) {
            body.copyInto(out, destinationOffset = dataOffset)
        }
        if (tag == TABLE_TAG_HEAD) {
            headOffset = dataOffset
            headLength = body.size
        }
        dataOffset += (body.size + 3) and 3.inv()
    }

    if (headOffset >= 0 && headLength >= 12) {
        val adjustment = HEAD_CHECKSUM_ADJUSTMENT - sfntChecksum(out)
        writeU32(out, headOffset + 8, adjustment)
    }
    out
}

private fun loadFontBytes(font: UIFont): ByteArray? =
    readFontBytesFromUrl(font) ?: serializeCTFontToSfnt(font)

private val fontBytesLock = NSLock()
private var cachedSfProRegularBytes: ByteArray? = null
private var cachedSfProItalicBytes: ByteArray? = null
internal var iosOpticalFontBytesLoader: (UIFont) -> ByteArray? = ::loadFontBytes
internal var iosSystemFontSupportsOpszOverride: Boolean? = null

internal fun resetIosTypographyCachesForTest() {
    typographyCache.clear()
    opticalFamilyCache.clear()
    fontBytesLock.lock()
    try {
        cachedSfProRegularBytes = null
        cachedSfProItalicBytes = null
    } finally {
        fontBytesLock.unlock()
    }
}

private fun loadSfProRegularBytes(): ByteArray? {
    fontBytesLock.lock()
    try {
        cachedSfProRegularBytes?.let { return it }
        return iosOpticalFontBytesLoader(UIFont.systemFontOfSize(17.0))?.also { cachedSfProRegularBytes = it }
    } finally {
        fontBytesLock.unlock()
    }
}

private fun loadSfProItalicBytes(): ByteArray? {
    fontBytesLock.lock()
    try {
        cachedSfProItalicBytes?.let { return it }
        return iosOpticalFontBytesLoader(UIFont.italicSystemFontOfSize(17.0))?.also { cachedSfProItalicBytes = it }
    } finally {
        fontBytesLock.unlock()
    }
}

private val sfProSlotWeights: FloatArray by lazy {
    FloatArray(AllWeights.size) { index ->
        val sample = UIFont.systemFontOfSize(17.0, weight = UIKitWeights[index])
        resolveVariationAxis(sample, AXIS_WGHT) ?: AllWeights[index].weight.toFloat()
    }
}

@OptIn(ExperimentalTextApi::class)
internal fun buildLoadedSfProOpticalFamily(
    opsz: Float,
    regular: ByteArray,
    italic: ByteArray,
): FontFamily = FontFamily(
    buildList(AllWeights.size * 2) {
        for ((index, weight) in AllWeights.withIndex()) {
            val loadedVars = FontVariation.Settings(
                FontVariation.Setting("wght", sfProSlotWeights[index]),
                FontVariation.Setting("opsz", opsz),
            )
            add(Font("cobra-sf-ui-$opsz-${weight.weight}-n", regular, weight, FontStyle.Normal, loadedVars))
            add(Font("cobra-sf-ui-$opsz-${weight.weight}-i", italic, weight, FontStyle.Italic, loadedVars))
        }
    },
)

@OptIn(ExperimentalTextApi::class)
internal fun buildOpticalFamily(
    opsz: Float,
    loadRegular: () -> ByteArray?,
    loadItalic: () -> ByteArray?,
    useSystemFont: Boolean = iosSystemFontSupportsOpszOverride ?: systemFontSupportsOpsz,
): Pair<FontFamily, Boolean> {
    val systemVariations = FontVariation.Settings(FontVariation.Setting("opsz", opsz))
    if (useSystemFont) {
        return FontFamily(
            buildList(AllWeights.size * 2) {
                for (weight in AllWeights) {
                    add(SystemFont(".AppleSystemUIFont", weight, FontStyle.Normal, systemVariations))
                    add(SystemFont(".AppleSystemUIFont", weight, FontStyle.Italic, systemVariations))
                }
            },
        ) to true
    }
    val regular = loadRegular()
    val italic = loadItalic()
    if (regular != null && italic != null) {
        return buildLoadedSfProOpticalFamily(opsz, regular, italic) to true
    }
    val partial = FontFamily(
        buildList(AllWeights.size * 2) {
            for ((index, weight) in AllWeights.withIndex()) {
                val loadedVars = FontVariation.Settings(
                    FontVariation.Setting("wght", sfProSlotWeights[index]),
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
    return partial to false
}

internal fun resolveSfProOpticalFamily(opsz: Float): Pair<FontFamily, Boolean> {
    var cacheable = true
    val family = opticalFamilyCache.getOrPutIf(opsz.toRawBits()) {
        val result = buildOpticalFamily(opsz, ::loadSfProRegularBytes, ::loadSfProItalicBytes)
        cacheable = result.second
        result
    }
    return family to cacheable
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
