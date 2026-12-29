package cobra.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.Dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.value
import platform.CoreGraphics.CGFloatVar
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityBoldTextStatusDidChangeNotification
import platform.UIKit.UIAccessibilityContrastHigh
import platform.UIKit.UIAccessibilityDarkerSystemColorsEnabled
import platform.UIKit.UIAccessibilityDarkerSystemColorsStatusDidChangeNotification
import platform.UIKit.UIAccessibilityIsReduceTransparencyEnabled
import platform.UIKit.UIAccessibilityReduceTransparencyStatusDidChangeNotification
import platform.UIKit.UIColor
import platform.UIKit.UIContentSizeCategoryDidChangeNotification
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceLevelElevated
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.isAccessibilityElement
import platform.UIKit.labelColor
import platform.UIKit.opaqueSeparatorColor
import platform.UIKit.placeholderTextColor
import platform.UIKit.quaternarySystemFillColor
import platform.UIKit.resolvedColorWithTraitCollection
import platform.UIKit.secondaryLabelColor
import platform.UIKit.secondarySystemBackgroundColor
import platform.UIKit.secondarySystemFillColor
import platform.UIKit.secondarySystemGroupedBackgroundColor
import platform.UIKit.separatorColor
import platform.UIKit.systemBackgroundColor
import platform.UIKit.systemBlueColor
import platform.UIKit.systemFillColor
import platform.UIKit.systemGroupedBackgroundColor
import platform.UIKit.systemRedColor
import platform.UIKit.tertiaryLabelColor
import platform.UIKit.tertiarySystemBackgroundColor
import platform.UIKit.tertiarySystemFillColor
import platform.UIKit.tertiarySystemGroupedBackgroundColor

@OptIn(ExperimentalForeignApi::class)
private class CobraTraitObserverView(
    private var onChange: (() -> Unit)?,
    private var onTint: ((UIColor?) -> Unit)?,
    private var onMargins: (() -> Unit)?,
) : UIView(frame = CGRectZero.readValue()) {
    init {
        hidden = true
        userInteractionEnabled = false
        isAccessibilityElement = false
        preservesSuperviewLayoutMargins = true
        autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
    }

    override fun traitCollectionDidChange(previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        // The grey of a dimmed page differs between light and dark, and UIKit reports no new tint for that.
        onTint?.invoke(tintColor)
        onMargins?.invoke()
        onChange?.invoke()
    }

    /** For a new tint, and when UIKit starts or stops dimming the page behind an alert or a sheet. */
    override fun tintColorDidChange() {
        super.tintColorDidChange()
        onTint?.invoke(tintColor)
    }

    override fun layoutMarginsDidChange() {
        super.layoutMarginsDidChange()
        onMargins?.invoke()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        onMargins?.invoke()
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        onMargins?.invoke()
    }

    fun detach() {
        onChange = null
        onTint = null
        onMargins = null
        removeFromSuperview()
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun PlatformCobraThemeFromMaterial(
    darkTheme: Boolean?,
    accent: Color?,
    content: @Composable () -> Unit,
) {
    CobraTheme(
        darkTheme = darkTheme,
        accent = accent,
        applyMaterialTheme = false,
        content = content,
    )
}

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun rememberPlatformCobraThemeState(
    androidColorScheme: ColorScheme?,
    darkTheme: Boolean?,
    accent: Color?,
): CobraThemeState {
    val controller = LocalUIViewController.current
    val systemDark = isSystemInDarkTheme()
    val fontScale = LocalDensity.current.fontScale
    val fonts = LocalIosFontSource.current
    var revision by remember { mutableIntStateOf(0) }
    var tint by remember(controller) { mutableStateOf(controller.viewIfLoaded?.tintColor) }
    var screenHorizontal by remember(controller) { mutableStateOf(controller.leadingSystemMinimumMargin()) }

    DisposableEffect(controller) {
        val updateMargins = {
            val next = controller.leadingSystemMinimumMargin()
            if (next != screenHorizontal) screenHorizontal = next
        }
        val observerView = CobraTraitObserverView(
            onChange = { revision++ },
            onTint = { tint = it },
            onMargins = updateMargins,
        )
        // Loads the view if it is not loaded yet, because UIKit does not report when that happens later.
        observerView.setFrame(controller.view.bounds)
        controller.view.addSubview(observerView)
        tint = observerView.tintColor
        updateMargins()
        val center = NSNotificationCenter.defaultCenter
        val names = listOf(
            UIAccessibilityDarkerSystemColorsStatusDidChangeNotification,
            UIAccessibilityReduceTransparencyStatusDidChangeNotification,
            UIContentSizeCategoryDidChangeNotification,
            UIAccessibilityBoldTextStatusDidChangeNotification,
        )
        val tokens = names.map { name ->
            center.addObserverForName(
                name = name,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _: NSNotification? -> revision++ }
        }
        onDispose {
            tokens.forEach(center::removeObserver)
            observerView.detach()
        }
    }

    return remember(controller, darkTheme, accent, systemDark, fontScale, fonts, revision, tint, screenHorizontal) {
        val baseTraits = controller.traitCollection
        val effectiveTraits = when (darkTheme) {
            null -> baseTraits
            true -> UITraitCollection.traitCollectionWithTraitsFromCollections(
                listOf(
                    baseTraits,
                    UITraitCollection.traitCollectionWithUserInterfaceStyle(
                        UIUserInterfaceStyle.UIUserInterfaceStyleDark,
                    ),
                ),
            )
            false -> UITraitCollection.traitCollectionWithTraitsFromCollections(
                listOf(
                    baseTraits,
                    UITraitCollection.traitCollectionWithUserInterfaceStyle(
                        UIUserInterfaceStyle.UIUserInterfaceStyleLight,
                    ),
                ),
            )
        }
        resolveIosCobraThemeState(
            traits = effectiveTraits,
            accentOverride = accent,
            tintColor = tint,
            darkerSystemColorsEnabled = UIAccessibilityDarkerSystemColorsEnabled(),
            reduceTransparencyEnabled = UIAccessibilityIsReduceTransparencyEnabled(),
            fontScale = fontScale,
            fonts = fonts,
            screenHorizontal = screenHorizontal,
        )
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun resolveIosCobraThemeState(
    traits: UITraitCollection,
    accentOverride: Color? = null,
    tintColor: UIColor? = null,
    darkerSystemColorsEnabled: Boolean = false,
    reduceTransparencyEnabled: Boolean = false,
    fontScale: Float = 1f,
    fonts: IosFontSource = UIKitFontSource,
    screenHorizontal: Dp = DefaultCobraSpacing.screenHorizontal,
): CobraThemeState {
    fun UIColor.resolve(): Color = toComposeColor(traits)

    val resolvedAccent = accentOverride
        ?: tintColor?.resolve()
        ?: UIColor.systemBlueColor.resolve()
    val resolvedDestructive = UIColor.systemRedColor.resolve()

    val colors = CobraColors(
        background = UIColor.systemBackgroundColor.resolve(),
        secondaryBackground = UIColor.secondarySystemBackgroundColor.resolve(),
        tertiaryBackground = UIColor.tertiarySystemBackgroundColor.resolve(),
        groupedBackground = UIColor.systemGroupedBackgroundColor.resolve(),
        secondaryGroupedBackground = UIColor.secondarySystemGroupedBackgroundColor.resolve(),
        tertiaryGroupedBackground = UIColor.tertiarySystemGroupedBackgroundColor.resolve(),
        label = UIColor.labelColor.resolve(),
        secondaryLabel = UIColor.secondaryLabelColor.resolve(),
        tertiaryLabel = UIColor.tertiaryLabelColor.resolve(),
        placeholderLabel = UIColor.placeholderTextColor.resolve(),
        separator = UIColor.separatorColor.resolve(),
        opaqueSeparator = UIColor.opaqueSeparatorColor.resolve(),
        fill = UIColor.systemFillColor.resolve(),
        secondaryFill = UIColor.secondarySystemFillColor.resolve(),
        tertiaryFill = UIColor.tertiarySystemFillColor.resolve(),
        quaternaryFill = UIColor.quaternarySystemFillColor.resolve(),
        accent = resolvedAccent,
        onAccent = accentForeground(accentOverride, resolvedAccent),
        destructive = resolvedDestructive,
        onDestructive = contrastingForeground(resolvedDestructive),
    )

    val appearance = CobraAppearance(
        isDark = traits.userInterfaceStyle == UIUserInterfaceStyle.UIUserInterfaceStyleDark,
        isHighContrast = darkerSystemColorsEnabled ||
            traits.accessibilityContrast == UIAccessibilityContrastHigh,
        reduceTransparency = reduceTransparencyEnabled,
        isElevated = traits.userInterfaceLevel == UIUserInterfaceLevelElevated,
        fontScale = fontScale,
    )
    return CobraThemeState(
        colors = colors,
        typography = resolveIosTypography(traits, fontScale, fonts),
        spacing = resolveIosSpacing(screenHorizontal),
        appearance = appearance,
    )
}

@OptIn(ExperimentalForeignApi::class)
internal fun UIColor.toComposeColor(traits: UITraitCollection): Color {
    val resolved = resolvedColorWithTraitCollection(traits)
    return memScoped {
        val r = alloc<CGFloatVar>()
        val g = alloc<CGFloatVar>()
        val b = alloc<CGFloatVar>()
        val a = alloc<CGFloatVar>()
        if (resolved.getRed(r.ptr, g.ptr, b.ptr, a.ptr)) {
            Color(
                red = r.value.toFloat().coerceIn(0f, 1f),
                green = g.value.toFloat().coerceIn(0f, 1f),
                blue = b.value.toFloat().coerceIn(0f, 1f),
                alpha = a.value.toFloat().coerceIn(0f, 1f),
            )
        } else {
            val w = alloc<CGFloatVar>()
            val wa = alloc<CGFloatVar>()
            if (resolved.getWhite(w.ptr, wa.ptr)) {
                val gray = w.value.toFloat().coerceIn(0f, 1f)
                Color(gray, gray, gray, wa.value.toFloat().coerceIn(0f, 1f))
            } else {
                Color.Unspecified
            }
        }
    }
}
