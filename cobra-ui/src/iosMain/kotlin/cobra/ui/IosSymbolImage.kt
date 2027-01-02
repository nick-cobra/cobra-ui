package cobra.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSLock
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext
import platform.UIKit.UIImage
import platform.UIKit.UIImageRenderingMode
import platform.UIKit.UIImageSymbolConfiguration
import platform.UIKit.UIImageSymbolWeight
import platform.UIKit.UIImageSymbolWeightRegular
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val SYMBOL_CACHE_LIMIT = 128

internal data class IosSymbolBitmap(
    val bitmap: ImageBitmap,
    val width: Dp,
    val height: Dp,
)

private data class IosSymbolCacheKey(
    val symbol: String,
    val pointSizeTenths: Int,
    val weight: UIImageSymbolWeight,
    val scaleHundredths: Int,
)

private val symbolCacheLock = NSLock()
private val symbolCache = LinkedHashMap<IosSymbolCacheKey, IosSymbolBitmap?>()

/**
 * Renders an SF Symbol to a white alpha-masked [ImageBitmap] at the display's pixel scale so Compose
 * rows can tint and draw native symbols without embedding a `UIKitView` per row. Returns `null` when
 * this version of iOS has no symbol with [symbol].
 */
@OptIn(ExperimentalForeignApi::class)
internal fun renderIosSymbolBitmap(
    symbol: String,
    pointSize: Double,
    weight: UIImageSymbolWeight = UIImageSymbolWeightRegular,
    scale: Double = 2.0,
): IosSymbolBitmap? {
    val safePointSize = (if (pointSize.isFinite()) pointSize else 17.0).coerceIn(6.0, 96.0)
    val safeScale = (if (scale.isFinite()) scale else 2.0).coerceIn(1.0, 4.0)
    val key = IosSymbolCacheKey(
        symbol = symbol,
        pointSizeTenths = (safePointSize * 10.0).roundToInt(),
        weight = weight,
        scaleHundredths = (safeScale * 100.0).roundToInt(),
    )
    symbolCacheLock.lock()
    try {
        if (symbolCache.containsKey(key)) {
            val existing = symbolCache.remove(key)
            symbolCache[key] = existing
            return existing
        }
    } finally {
        symbolCacheLock.unlock()
    }

    val rendered = rasterizeIosSymbol(symbol, safePointSize, weight, safeScale)

    symbolCacheLock.lock()
    try {
        symbolCache.remove(key)
        symbolCache[key] = rendered
        while (symbolCache.size > SYMBOL_CACHE_LIMIT) {
            symbolCache.remove(symbolCache.keys.first())
        }
    } finally {
        symbolCacheLock.unlock()
    }
    return rendered
}

@OptIn(ExperimentalForeignApi::class)
private fun rasterizeIosSymbol(
    symbol: String,
    pointSize: Double,
    weight: UIImageSymbolWeight,
    scale: Double,
): IosSymbolBitmap? {
    val config = UIImageSymbolConfiguration.configurationWithPointSize(pointSize, weight = weight)
    val base = UIImage.systemImageNamed(symbol, withConfiguration = config) ?: return null
    val tinted = base.imageWithTintColor(UIColor.whiteColor, UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal)
    val (widthPt, heightPt) = tinted.size.useContents { width to height }
    if (widthPt <= 0.0 || heightPt <= 0.0) return null
    val widthPx = ceil(widthPt * scale).toInt().coerceAtLeast(1)
    val heightPx = ceil(heightPt * scale).toInt().coerceAtLeast(1)
    val bytes = ByteArray(widthPx * heightPx * 4)
    val drew = bytes.usePinned { pinned ->
        val space = CGColorSpaceCreateDeviceRGB() ?: return@usePinned false
        try {
            val ctx = CGBitmapContextCreate(
                data = pinned.addressOf(0),
                width = widthPx.toULong(),
                height = heightPx.toULong(),
                bitsPerComponent = 8u,
                bytesPerRow = (widthPx * 4).toULong(),
                space = space,
                bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
            ) ?: return@usePinned false
            try {
                CGContextTranslateCTM(ctx, 0.0, heightPx.toDouble())
                CGContextScaleCTM(ctx, scale, -scale)
                UIGraphicsPushContext(ctx)
                try {
                    tinted.drawInRect(CGRectMake(0.0, 0.0, widthPt, heightPt))
                } finally {
                    UIGraphicsPopContext()
                }
                true
            } finally {
                CGContextRelease(ctx)
            }
        } finally {
            CGColorSpaceRelease(space)
        }
    }
    if (!drew) return null
    val skiaImage = Image.makeRaster(
        imageInfo = ImageInfo(widthPx, heightPx, ColorType.RGBA_8888, ColorAlphaType.PREMUL),
        bytes = bytes,
        rowBytes = widthPx * 4,
    )
    return IosSymbolBitmap(
        bitmap = skiaImage.toComposeImageBitmap(),
        width = widthPt.toFloat().dp,
        height = heightPt.toFloat().dp,
    )
}

@Composable
internal fun rememberIosSymbolBitmap(
    symbol: String,
    pointSize: Double,
    weight: UIImageSymbolWeight = UIImageSymbolWeightRegular,
): IosSymbolBitmap? {
    val scale = LocalDensity.current.density.toDouble()
    return remember(symbol, pointSize, weight, scale) {
        renderIosSymbolBitmap(symbol = symbol, pointSize = pointSize, weight = weight, scale = scale)
    }
}

@Composable
internal fun IosSymbolIcon(
    symbol: IosSymbolBitmap,
    tint: Color,
    modifier: Modifier = Modifier,
    flipInRtl: Boolean = false,
) {
    val mirror = flipInRtl && LocalLayoutDirection.current == LayoutDirection.Rtl
    Image(
        bitmap = symbol.bitmap,
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = modifier
            .size(width = symbol.width, height = symbol.height)
            .let { if (mirror) it.graphicsLayer(scaleX = -1f) else it },
    )
}
