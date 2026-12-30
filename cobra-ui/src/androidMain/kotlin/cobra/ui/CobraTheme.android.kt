package cobra.ui

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

private val AndroidMediumWindowWidth = 600.dp

private val DefaultAndroidCobraTypography: CobraTypography = CobraTypography(
    largeTitle = systemTextStyle(34.sp, 40.57.sp, FontWeight.Normal),
    title = systemTextStyle(22.sp, 26.25.sp, FontWeight.Normal),
    headline = systemTextStyle(17.sp, 20.29.sp, FontWeight.SemiBold),
    body = systemTextStyle(17.sp, 20.29.sp, FontWeight.Normal),
    secondary = systemTextStyle(15.sp, 17.9.sp, FontWeight.Normal),
    caption = systemTextStyle(13.sp, 15.51.sp, FontWeight.Normal),
    title1 = systemTextStyle(28.sp, 33.41.sp, FontWeight.Normal),
    title3 = systemTextStyle(20.sp, 23.87.sp, FontWeight.Normal),
    callout = systemTextStyle(16.sp, 19.09.sp, FontWeight.Normal),
    caption2 = systemTextStyle(11.sp, 13.13.sp, FontWeight.Normal),
)

internal actual fun defaultCobraTypography(fontScale: Float): CobraTypography = DefaultAndroidCobraTypography

@Composable
internal actual fun PlatformCobraThemeFromMaterial(
    darkTheme: Boolean?,
    accent: Color?,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    CobraTheme(
        androidColorScheme = scheme,
        darkTheme = darkTheme ?: (scheme.background.luminance() < 0.5f),
        accent = accent,
        applyMaterialTheme = false,
        content = content,
    )
}

@Composable
internal actual fun rememberPlatformCobraThemeState(
    androidColorScheme: ColorScheme?,
    darkTheme: Boolean?,
    accent: Color?,
): CobraThemeState {
    val context = LocalContext.current
    val isDark = darkTheme ?: isSystemInDarkTheme()
    val fontScale = LocalDensity.current.fontScale
    val material = MaterialTheme.typography
    val containerWidth = LocalWindowInfo.current.containerDpSize.width
    val windowWidth = if (containerWidth.isSpecified && containerWidth > 0.dp) {
        containerWidth
    } else {
        LocalConfiguration.current.screenWidthDp.dp
    }
    val wideWindow = windowWidth >= AndroidMediumWindowWidth

    return remember(context, androidColorScheme, isDark, accent, fontScale, material, wideWindow) {
        val scheme = androidColorScheme ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (isDark) darkColorScheme() else lightColorScheme()
        }
        val colors = androidCobraColors(scheme, accent, isAppScheme = androidColorScheme != null)
        val typography = CobraTypography(
            largeTitle = material.headlineLarge,
            title = material.titleLarge,
            headline = material.titleMedium,
            body = material.bodyLarge,
            secondary = material.bodyMedium,
            caption = material.bodySmall,
            title1 = material.headlineMedium,
            title3 = material.titleLarge,
            callout = material.bodyLarge,
            caption2 = material.labelSmall,
        )
        val highContrast = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val manager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
                (manager?.contrast ?: 0f) >= 0.5f
            }.getOrDefault(false)
        } else {
            false
        }
        val appearance = CobraAppearance(
            isDark = isDark,
            isHighContrast = highContrast,
            reduceTransparency = false,
            isElevated = false,
            fontScale = fontScale,
        )
        val spacing = CobraSpacing(
            screenHorizontal = if (wideWindow) 24.dp else 16.dp,
            sectionVertical = 24.dp,
            listItemHorizontal = 16.dp,
        )
        CobraThemeState(colors = colors, typography = typography, spacing = spacing, appearance = appearance)
    }
}

/** The colours of [scheme], with [appAccent] in place of its primary colour when the app passes one. */
internal fun androidCobraColors(scheme: ColorScheme, appAccent: Color?, isAppScheme: Boolean): CobraColors =
    CobraColors(
        background = scheme.background,
        secondaryBackground = scheme.surfaceContainer,
        tertiaryBackground = scheme.surfaceContainerHigh,
        groupedBackground = scheme.surfaceContainerLow,
        secondaryGroupedBackground = scheme.surface,
        tertiaryGroupedBackground = scheme.surfaceContainerHighest,
        label = scheme.onBackground,
        secondaryLabel = scheme.onSurfaceVariant,
        tertiaryLabel = scheme.onSurfaceVariant.copy(alpha = 0.65f),
        placeholderLabel = scheme.onSurfaceVariant.copy(alpha = 0.55f),
        separator = scheme.outlineVariant,
        opaqueSeparator = scheme.outline,
        fill = scheme.surfaceContainerHighest.copy(alpha = 0.72f),
        secondaryFill = scheme.surfaceContainerHigh.copy(alpha = 0.64f),
        tertiaryFill = scheme.surfaceContainer.copy(alpha = 0.56f),
        quaternaryFill = scheme.surfaceContainerLow.copy(alpha = 0.48f),
        accent = appAccent ?: scheme.primary,
        onAccent = if (isAppScheme && appAccent == null) {
            scheme.onPrimary
        } else {
            accentForeground(appAccent, scheme.primary)
        },
        destructive = scheme.error,
        onDestructive = scheme.onError,
    )
