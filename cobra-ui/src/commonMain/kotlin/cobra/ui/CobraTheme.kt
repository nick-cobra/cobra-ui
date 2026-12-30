package cobra.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Platform-adaptive semantic colors exposed to shared Compose UI.
 *
 * On iOS these resolve dynamically from UIKit semantic colors against the hosting view controller's
 * live `UITraitCollection` (light/dark, elevated modal level, increased contrast). On Android they
 * map from Material 3 dynamic colors (API 31+) or standard Material 3 light/dark palettes, or from the
 * scheme passed to [CobraTheme].
 */
@Immutable
public data class CobraColors(
    public val background: Color,
    public val secondaryBackground: Color,
    public val tertiaryBackground: Color,
    public val groupedBackground: Color,
    public val secondaryGroupedBackground: Color,
    public val tertiaryGroupedBackground: Color,
    public val label: Color,
    public val secondaryLabel: Color,
    public val tertiaryLabel: Color,
    public val placeholderLabel: Color,
    public val separator: Color,
    public val opaqueSeparator: Color,
    public val fill: Color,
    public val secondaryFill: Color,
    public val tertiaryFill: Color,
    public val quaternaryFill: Color,
    public val accent: Color,
    public val onAccent: Color,
    public val destructive: Color,
    public val onDestructive: Color,
)

/**
 * Platform text styles exposed to shared Compose UI.
 *
 * On iOS each style has the size, line height, weight, native tracking and SF Pro optical sizing of
 * the matching UIKit text style, and follows the text size and Bold Text settings. Resolved iOS
 * typography is cached per trait and font-scale key. On Android they are styles of the
 * [MaterialTheme] around the [CobraTheme] call, unchanged. The sizes and tracking already follow the
 * system setting, so do not scale them again.
 *
 * - [largeTitle]: Large Title on iOS, `headlineLarge` on Android.
 * - [title1]: Title 1 on iOS, `headlineMedium` on Android.
 * - [title]: Title 2 on iOS, `titleLarge` on Android.
 * - [title3]: Title 3 on iOS, `titleLarge` on Android.
 * - [headline]: Headline on iOS, `titleMedium` on Android.
 * - [body]: Body on iOS, `bodyLarge` on Android.
 * - [callout]: Callout on iOS, `bodyLarge` on Android.
 * - [secondary]: Subheadline on iOS, `bodyMedium` on Android.
 * - [caption]: Footnote on iOS, `bodySmall` on Android.
 * - [caption2]: Caption 2 on iOS, `labelSmall` on Android.
 */
@Immutable
public data class CobraTypography(
    public val largeTitle: TextStyle,
    public val title: TextStyle,
    public val headline: TextStyle,
    public val body: TextStyle,
    public val secondary: TextStyle,
    public val caption: TextStyle,
    public val title1: TextStyle = title,
    public val title3: TextStyle = title,
    public val callout: TextStyle = body,
    public val caption2: TextStyle = caption,
) {
    @Deprecated("For apps compiled before CobraTypography had title1, title3, callout and caption2", level = DeprecationLevel.HIDDEN)
    public constructor(
        largeTitle: TextStyle,
        title: TextStyle,
        headline: TextStyle,
        body: TextStyle,
        secondary: TextStyle,
        caption: TextStyle,
    ) : this(
        largeTitle = largeTitle,
        title = title,
        headline = headline,
        body = body,
        secondary = secondary,
        caption = caption,
        title1 = title,
        title3 = title,
        callout = body,
        caption2 = caption,
    )

    @Deprecated("For apps compiled before CobraTypography had title1, title3, callout and caption2", level = DeprecationLevel.HIDDEN)
    public fun copy(
        largeTitle: TextStyle = this.largeTitle,
        title: TextStyle = this.title,
        headline: TextStyle = this.headline,
        body: TextStyle = this.body,
        secondary: TextStyle = this.secondary,
        caption: TextStyle = this.caption,
    ): CobraTypography = CobraTypography(
        largeTitle = largeTitle,
        title = title,
        headline = headline,
        body = body,
        secondary = secondary,
        caption = caption,
        title1 = this.title1,
        title3 = this.title3,
        callout = this.callout,
        caption2 = this.caption2,
    )
}

/** Live platform appearance and accessibility traits observed in the current presentation root. */
@Immutable
public data class CobraAppearance(
    public val isDark: Boolean,
    public val isHighContrast: Boolean,
    public val reduceTransparency: Boolean,
    public val isElevated: Boolean,
    public val fontScale: Float,
)

/**
 * Platform-adaptive spacing exposed to shared Compose UI.
 *
 * - [screenHorizontal]: from the edge of a page to its content (the leading
 *   `systemMinimumLayoutMargins` of the hosting view controller on iOS; `16.dp` in a window
 *   narrower than `600.dp` and `24.dp` otherwise on Android).
 * - [sectionVertical]: between two sections (the space UIKit leaves between two headerless,
 *   footerless sections of an inset grouped list on iOS; `24.dp` on Android).
 * - [listItemHorizontal]: from the edge of a row to its content (the leading margin of
 *   `UIListContentConfiguration.cell()` on iOS; `16.dp` on Android).
 *
 * The values follow the window while the app is open, and text size does not change them. Outside
 * a [CobraTheme] they are `16.dp`, `24.dp` and `16.dp`.
 */
@Immutable
public class CobraSpacing internal constructor(
    public val screenHorizontal: Dp,
    public val sectionVertical: Dp,
    public val listItemHorizontal: Dp,
) {
    override fun equals(other: Any?): Boolean =
        this === other || (
            other is CobraSpacing &&
                screenHorizontal == other.screenHorizontal &&
                sectionVertical == other.sectionVertical &&
                listItemHorizontal == other.listItemHorizontal
            )

    override fun hashCode(): Int {
        var result = screenHorizontal.hashCode()
        result = 31 * result + sectionVertical.hashCode()
        result = 31 * result + listItemHorizontal.hashCode()
        return result
    }

    override fun toString(): String =
        "CobraSpacing(screenHorizontal=$screenHorizontal, sectionVertical=$sectionVertical, listItemHorizontal=$listItemHorizontal)"
}

/** Default light fallback when [CobraTheme] has not been installed higher in the tree. */
private val DefaultCobraColors = CobraColors(
    background = Color(0xFFFFFFFF),
    secondaryBackground = Color(0xFFF2F2F7),
    tertiaryBackground = Color(0xFFFFFFFF),
    groupedBackground = Color(0xFFF2F2F7),
    secondaryGroupedBackground = Color(0xFFFFFFFF),
    tertiaryGroupedBackground = Color(0xFFF2F2F7),
    label = Color(0xFF000000),
    secondaryLabel = Color(0x993C3C43),
    tertiaryLabel = Color(0x4D3C3C43),
    placeholderLabel = Color(0x4D3C3C43),
    separator = Color(0x4A3C3C43),
    opaqueSeparator = Color(0xFFC6C6C8),
    fill = Color(0x33787880),
    secondaryFill = Color(0x29787880),
    tertiaryFill = Color(0x1F767680),
    quaternaryFill = Color(0x14747480),
    accent = Color(0xFF007AFF),
    onAccent = Color(0xFFFFFFFF),
    destructive = Color(0xFFFF3B30),
    onDestructive = Color(0xFFFFFFFF),
)

/** Platform fallback typography when [CobraTheme] has not been installed higher in the tree. */
internal expect fun defaultCobraTypography(fontScale: Float = 1f): CobraTypography

private val DefaultCobraAppearance = CobraAppearance(
    isDark = false,
    isHighContrast = false,
    reduceTransparency = false,
    isElevated = false,
    fontScale = 1f,
)

internal val DefaultCobraSpacing: CobraSpacing = CobraSpacing(
    screenHorizontal = 16.dp,
    sectionVertical = 24.dp,
    listItemHorizontal = 16.dp,
)

public val LocalCobraColors: ProvidableCompositionLocal<CobraColors> =
    staticCompositionLocalOf { DefaultCobraColors }

public val LocalCobraTypography: ProvidableCompositionLocal<CobraTypography> =
    compositionLocalWithComputedDefaultOf {
        val fontScale = runCatching { LocalDensity.currentValue.fontScale }.getOrDefault(1f)
        defaultCobraTypography(fontScale)
    }

public val LocalCobraAppearance: ProvidableCompositionLocal<CobraAppearance> =
    staticCompositionLocalOf { DefaultCobraAppearance }

public val LocalCobraSpacing: ProvidableCompositionLocal<CobraSpacing> =
    compositionLocalOf { DefaultCobraSpacing }

/** Accessor for the current platform-adaptive [CobraColors], [CobraTypography], [CobraSpacing] and [CobraAppearance]. */
public object CobraTheme {
    public val colors: CobraColors
        @Composable get() = LocalCobraColors.current

    public val typography: CobraTypography
        @Composable get() = LocalCobraTypography.current

    public val spacing: CobraSpacing
        @Composable get() = LocalCobraSpacing.current

    public val appearance: CobraAppearance
        @Composable get() = LocalCobraAppearance.current
}

/**
 * Optional platform-adaptive semantic theme for shared Compose Multiplatform screens.
 *
 * - [darkTheme]: `null` follows the hosting view controller / system appearance; `true`/`false`
 *   forces dark or light resolution at runtime.
 * - [accent]: overrides the platform accent tint while preserving native backgrounds, labels,
 *   separators, fills, dark mode, and contrast adaptations. `onAccent` is then black or white,
 *   whichever has more contrast with it.
 * - [applyMaterialTheme]: when `true` (default), bridges [CobraColors] into Material 3's
 *   [MaterialTheme]; set `false` to keep an existing custom [MaterialTheme] while still reading
 *   [CobraTheme.colors] and [CobraTheme.appearance]. Neither value changes the typography of
 *   Material components.
 */
@Composable
public fun CobraTheme(
    darkTheme: Boolean? = null,
    accent: Color? = null,
    applyMaterialTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    ProvideCobraTheme(CobraThemeArguments(null, darkTheme, accent, applyMaterialTheme), content)
}

/**
 * [CobraTheme] for an app that has its own Material 3 color scheme.
 *
 * - [androidColorScheme]: on Android, [CobraTheme.colors] map from this scheme instead of the wallpaper
 *   or standard palettes. iOS ignores it and keeps the UIKit semantic colors.
 * - [darkTheme]: sets [CobraAppearance.isDark]; `null` follows the system. Pass the matching light or
 *   dark scheme.
 * - [accent]: overrides the scheme's `primary`, with a contrasting `onAccent`. Without it, `accent` and
 *   `onAccent` are the scheme's `primary` and `onPrimary`.
 * - [applyMaterialTheme]: set `false` inside the app's own [MaterialTheme] to leave its colors,
 *   typography and shapes in place.
 */
@Composable
public fun CobraTheme(
    androidColorScheme: ColorScheme,
    darkTheme: Boolean? = null,
    accent: Color? = null,
    applyMaterialTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    ProvideCobraTheme(CobraThemeArguments(androidColorScheme, darkTheme, accent, applyMaterialTheme), content)
}

/**
 * [CobraTheme] for an app that already wraps its UI in its own [MaterialTheme].
 *
 * - **Android:** maps [CobraTheme.colors] from the surrounding [MaterialTheme.colorScheme] and leaves
 *   the surrounding [MaterialTheme] (`colorScheme`, `typography` and `shapes`) in place. When
 *   [darkTheme] is `null`, [CobraAppearance.isDark] is `true` when the luminance of the scheme's
 *   `background` is below `0.5`. An explicit [darkTheme] value always wins.
 * - **iOS:** equivalent to `CobraTheme(darkTheme = darkTheme, accent = accent, applyMaterialTheme = false)`,
 *   keeping UIKit semantic colors and leaving the surrounding [MaterialTheme] in place.
 */
@Composable
public fun CobraThemeFromMaterial(
    darkTheme: Boolean? = null,
    accent: Color? = null,
    content: @Composable () -> Unit,
) {
    PlatformCobraThemeFromMaterial(darkTheme = darkTheme, accent = accent, content = content)
}

@Composable
internal expect fun PlatformCobraThemeFromMaterial(
    darkTheme: Boolean?,
    accent: Color?,
    content: @Composable () -> Unit,
)

/** What the app passed to a [CobraTheme], to apply the same theme in another Compose root. */
internal data class CobraThemeArguments(
    val androidColorScheme: ColorScheme?,
    val darkTheme: Boolean?,
    val accent: Color?,
    val applyMaterialTheme: Boolean,
)

/** Material colours that a [CobraTheme] with these [arguments] made. */
internal data class CobraMaterialSource(val arguments: CobraThemeArguments, val colors: ColorScheme)

/** The nearest [CobraTheme], and the nearest one that made Material colours. */
internal data class CobraThemeSource(val arguments: CobraThemeArguments, val material: CobraMaterialSource?)

internal val LocalCobraThemeSource: ProvidableCompositionLocal<CobraThemeSource?> = compositionLocalOf { null }

@Composable
private fun ProvideCobraTheme(arguments: CobraThemeArguments, content: @Composable () -> Unit) {
    val state = rememberPlatformCobraThemeState(arguments.androidColorScheme, arguments.darkTheme, arguments.accent)
    CompositionLocalProvider(
        LocalCobraColors provides state.colors,
        LocalCobraTypography provides state.typography,
        LocalCobraSpacing provides state.spacing,
        LocalCobraAppearance provides state.appearance,
    ) {
        if (arguments.applyMaterialTheme) {
            val colors = remember(state.colors, state.appearance.isDark) {
                cobraMaterialColorScheme(state.colors, state.appearance.isDark)
            }
            MaterialTheme(colorScheme = colors) {
                val source = CobraThemeSource(arguments, CobraMaterialSource(arguments, MaterialTheme.colorScheme))
                CompositionLocalProvider(LocalCobraThemeSource provides source, content = content)
            }
        } else {
            val source = CobraThemeSource(arguments, LocalCobraThemeSource.current?.material)
            CompositionLocalProvider(LocalCobraThemeSource provides source, content = content)
        }
    }
}

internal data class CobraThemeState(
    val colors: CobraColors,
    val typography: CobraTypography,
    val spacing: CobraSpacing,
    val appearance: CobraAppearance,
)

@Composable
internal expect fun rememberPlatformCobraThemeState(
    androidColorScheme: ColorScheme?,
    darkTheme: Boolean?,
    accent: Color?,
): CobraThemeState

/** Compose cuts the line height of the first and last lines by default, so ask for all of it on every line. */
internal fun systemTextStyle(
    size: TextUnit,
    lineHeight: TextUnit,
    weight: FontWeight,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = fontFamily,
    fontSize = size,
    fontWeight = weight,
    letterSpacing = letterSpacing,
    lineHeight = lineHeight,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
)

/** Black and white are equally readable on a colour of this relative luminance. */
private const val EQUAL_CONTRAST_LUMINANCE = 0.17912878f

/** On an accent that the app chose: black or white, whichever is easier to read. The platform's accent keeps its look. */
internal fun accentForeground(appAccent: Color?, platformAccent: Color): Color = when {
    appAccent == null -> contrastingForeground(platformAccent)
    appAccent.luminance() > EQUAL_CONTRAST_LUMINANCE -> Color.Black
    else -> Color.White
}

/** For a colour that the platform supplies: white, as on Apple's own buttons, unless the colour is light. */
internal fun contrastingForeground(color: Color): Color =
    if (color.luminance() > 0.5f) Color.Black else Color.White

internal fun cobraMaterialColorScheme(colors: CobraColors, isDark: Boolean): ColorScheme =
    if (isDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.background,
            onBackground = colors.label,
            surface = colors.secondaryBackground,
            onSurface = colors.label,
            surfaceVariant = colors.tertiaryBackground,
            onSurfaceVariant = colors.secondaryLabel,
            surfaceContainerLowest = colors.background,
            surfaceContainerLow = colors.secondaryGroupedBackground,
            surfaceContainer = colors.secondaryBackground,
            surfaceContainerHigh = colors.tertiaryBackground,
            surfaceContainerHighest = colors.tertiaryGroupedBackground,
            outline = colors.opaqueSeparator,
            outlineVariant = colors.separator,
            error = colors.destructive,
            onError = colors.onDestructive,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.background,
            onBackground = colors.label,
            surface = colors.secondaryBackground,
            onSurface = colors.label,
            surfaceVariant = colors.tertiaryBackground,
            onSurfaceVariant = colors.secondaryLabel,
            surfaceContainerLowest = colors.background,
            surfaceContainerLow = colors.secondaryGroupedBackground,
            surfaceContainer = colors.secondaryBackground,
            surfaceContainerHigh = colors.tertiaryBackground,
            surfaceContainerHighest = colors.tertiaryGroupedBackground,
            outline = colors.opaqueSeparator,
            outlineVariant = colors.separator,
            error = colors.destructive,
            onError = colors.onDestructive,
        )
    }
