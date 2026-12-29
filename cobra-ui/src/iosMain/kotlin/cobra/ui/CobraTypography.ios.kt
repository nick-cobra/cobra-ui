package cobra.ui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import platform.Foundation.NSNumber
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
import platform.UIKit.UITraitCollection
import kotlin.math.abs

/** Gives the font of a UIKit text style. Tests replace it, because an app cannot turn Bold Text on. */
internal fun interface IosFontSource {
    fun font(textStyle: String?, traits: UITraitCollection): UIFont
}

internal val UIKitFontSource = IosFontSource { textStyle, traits ->
    UIFont.preferredFontForTextStyle(style = textStyle, compatibleWithTraitCollection = traits)
}

internal val LocalIosFontSource: ProvidableCompositionLocal<IosFontSource> =
    staticCompositionLocalOf { UIKitFontSource }

/** UIKit's points already follow the text size, and Compose multiplies `sp` by [fontScale], so divide by it here. */
internal fun resolveIosTypography(
    traits: UITraitCollection,
    fontScale: Float,
    fonts: IosFontSource = UIKitFontSource,
): CobraTypography {
    fun style(textStyle: String?): TextStyle {
        val font = fonts.font(textStyle, traits)
        return systemTextStyle(
            size = (font.pointSize / fontScale).sp,
            lineHeight = (font.lineHeight / fontScale).sp,
            weight = font.composeWeight(),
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
