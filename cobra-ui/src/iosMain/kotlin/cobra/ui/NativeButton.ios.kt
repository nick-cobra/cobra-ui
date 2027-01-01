package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSize
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.NSDirectionalEdgeInsetsMake
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitNotEnabled
import platform.UIKit.UIAction
import platform.UIKit.UIActivityIndicatorView
import platform.UIKit.UIActivityIndicatorViewStyleMedium
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIButtonConfigurationCornerStyleCapsule
import platform.UIKit.UIButtonConfigurationCornerStyleFixed
import platform.UIKit.UIButtonRole
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventPrimaryActionTriggered
import platform.UIKit.UIImage
import platform.UIKit.UIImageRenderingMode
import platform.UIKit.UILabelVibrancy
import platform.UIKit.UITraitCollection
import platform.UIKit.accessibilityLabel
import platform.UIKit.accessibilityTraits
import platform.UIKit.accessibilityValue
import platform.UIKit.isAccessibilityElement
import platform.UIKit.labelColor
import platform.UIKit.systemRedColor

@Composable
public actual fun NativeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    style: NativeButtonStyle,
    role: NativeButtonRole,
    enabled: Boolean,
    busy: Boolean,
    busyLabel: String?,
    icon: NativeIcon?,
): Unit = IosNativeButton(
    label = label,
    onClick = onClick,
    modifier = modifier,
    style = style,
    role = role,
    enabled = enabled,
    busy = busy,
    busyLabel = busyLabel,
    glass = isIos26OrLater(),
    icon = icon,
)

@Deprecated("For apps compiled before the button had an icon", level = DeprecationLevel.HIDDEN)
@Composable
public actual fun NativeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
    style: NativeButtonStyle,
    role: NativeButtonRole,
    enabled: Boolean,
    busy: Boolean,
    busyLabel: String?,
): Unit = NativeButton(label, onClick, modifier, style, role, enabled, busy, busyLabel, icon = null)

@Composable
internal actual fun PlatformIconButton(
    icon: NativeIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier,
    style: NativeButtonStyle,
    role: NativeButtonRole,
    enabled: Boolean,
    busy: Boolean,
    busyLabel: String?,
): Unit = IosNativeButton(
    label = contentDescription,
    onClick = onClick,
    modifier = modifier,
    style = style,
    role = role,
    enabled = enabled,
    busy = busy,
    busyLabel = busyLabel,
    glass = isIos26OrLater(),
    icon = icon,
    iconOnly = true,
)

/** Null if this version of iOS has no symbol with the name. */
internal fun NativeIcon.systemImage(): UIImage? = UIImage.systemImageNamed(symbol)

/**
 * [glass] chooses between the button configurations of iOS 26 and those of earlier versions. With [iconOnly], the
 * [label] is only read out, unless iOS does not know the symbol of the [icon].
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun IosNativeButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NativeButtonStyle = NativeButtonStyle.Standard,
    role: NativeButtonRole = NativeButtonRole.Normal,
    enabled: Boolean = true,
    busy: Boolean = false,
    busyLabel: String? = null,
    glass: Boolean,
    icon: NativeIcon? = null,
    iconOnly: Boolean = false,
) {
    val colors = CobraTheme.colors
    val presentation = IosButtonPresentation(
        label = label,
        style = style,
        role = role,
        enabled = enabled,
        busy = busy,
        busyLabel = busyLabel,
        // A plain button has none on any version of iOS.
        glass = glass && style != NativeButtonStyle.Plain,
        symbol = icon?.symbol,
        iconOnly = iconOnly,
        accent = colors.accent,
        onAccent = colors.onAccent,
    )
    val host = remember { IosNativeButtonHost() }
    SideEffect { host.update(presentation, onClick) }
    DisposableEffect(host) {
        onDispose(host::dispose)
    }
    IosNativeControl(host.button, host::sizeWithin, modifier)
}

private data class IosButtonPresentation(
    val label: String,
    val style: NativeButtonStyle,
    val role: NativeButtonRole,
    val enabled: Boolean,
    val busy: Boolean,
    val busyLabel: String?,
    val glass: Boolean,
    val symbol: String?,
    val iconOnly: Boolean,
    val accent: Color,
    val onAccent: Color,
)

@OptIn(ExperimentalForeignApi::class)
private class IosNativeButtonHost {
    private val action = NativeButtonAction()
    private val view = CobraButtonView { sizeRevision++ }
    val button: UIButton get() = view

    // The handler holds the action and not this host, so the button and its host do not retain each other.
    private val nativeAction = action.let { current -> UIAction.actionWithHandler { current() } }
    private var shown: IosButtonPresentation? = null
    private var sizeRevision by mutableIntStateOf(0)

    init {
        view.isAccessibilityElement = true
        view.addAction(nativeAction, forControlEvents = UIControlEventPrimaryActionTriggered)
    }

    fun update(presentation: IosButtonPresentation, onClick: () -> Unit) {
        val acceptsTaps = presentation.enabled && !presentation.busy
        action.update(onClick, acceptsTaps)
        if (presentation == shown) return
        shown = presentation
        view.role = when (presentation.role) {
            NativeButtonRole.Normal -> UIButtonRole.UIButtonRoleNormal
            NativeButtonRole.Destructive -> UIButtonRole.UIButtonRoleDestructive
        }
        val image = presentation.symbol?.let { UIImage.systemImageNamed(it) }
        view.round = presentation.iconOnly && image != null
        view.configuration = presentation.configuration(image)
        view.glass = presentation.glass
        view.prominent = presentation.style == NativeButtonStyle.Prominent
        // UIKit greys a disabled control, title included. A busy button keeps its colours, so UIKit is told
        // that it is enabled, while its action and its accessibility traits say that it refuses taps.
        view.enabled = presentation.enabled || presentation.busy
        view.showSpinner(presentation.busy, presentation.contentColor())
        view.accessibilityLabel = presentation.label
        view.accessibilityValue = presentation.busyLabel.takeIf { presentation.busy }
        view.accessibilityTraits =
            if (acceptsTaps) UIAccessibilityTraitButton else UIAccessibilityTraitButton or UIAccessibilityTraitNotEnabled
        sizeRevision++
    }

    /** The size UIKit gives the button in this width. Reading it in a measurement repeats that measurement on change. */
    fun sizeWithin(widthInPoints: Double): CValue<CGSize> {
        sizeRevision
        val size = view.sizeThatFits(CGSizeMake(widthInPoints, Double.MAX_VALUE))
        if (!view.round) return size
        val side = size.useContents { maxOf(width, height, MINIMUM_CONTROL_HEIGHT) }
        return CGSizeMake(side, side)
    }

    fun dispose() {
        action.retire()
        view.removeAction(nativeAction, forControlEvents = UIControlEventPrimaryActionTriggered)
        view.onTraitsChanged = null
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun IosButtonPresentation.configuration(image: UIImage?): UIButtonConfiguration {
    val configuration = when (style) {
        NativeButtonStyle.Standard ->
            if (glass) UIButtonConfiguration.glassButtonConfiguration() else UIButtonConfiguration.grayButtonConfiguration()
        NativeButtonStyle.Prominent ->
            if (glass) UIButtonConfiguration.prominentGlassButtonConfiguration() else UIButtonConfiguration.filledButtonConfiguration()
        NativeButtonStyle.Plain -> UIButtonConfiguration.plainButtonConfiguration()
    }
    if (image != null) {
        // Glass draws an image in the label colour, whatever the foreground colour is, unless the image has its own.
        val own = contentColor().takeIf { glass && enabled && !busy }
        configuration.image = own?.let { image.imageWithTintColor(it, UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal) } ?: image
        configuration.imagePadding = 6.0
    }
    if (iconOnly && image != null) {
        configuration.contentInsets = NSDirectionalEdgeInsetsMake(10.0, 10.0, 10.0, 10.0)
        configuration.cornerStyle = UIButtonConfigurationCornerStyleCapsule
    } else {
        configuration.title = label
    }
    if (style == NativeButtonStyle.Prominent) {
        configuration.baseBackgroundColor = when (role) {
            NativeButtonRole.Normal -> accent.toUIColor()
            NativeButtonRole.Destructive -> UIColor.systemRedColor
        }
    }
    // The hidden title and image still give the button its size.
    (if (busy) UIColor.clearColor else contentColor())?.let { configuration.baseForegroundColor = it }
    return configuration
}

/** Null keeps the colour of the configuration. */
private fun IosButtonPresentation.contentColor(): UIColor? = when (role) {
    NativeButtonRole.Normal -> when (style) {
        NativeButtonStyle.Standard -> null
        NativeButtonStyle.Prominent -> onAccent.toUIColor()
        NativeButtonStyle.Plain -> accent.toUIColor()
    }
    NativeButtonRole.Destructive ->
        if (style == NativeButtonStyle.Prominent) UIColor.whiteColor else UIColor.systemRedColor
}

internal fun Color.toUIColor(): UIColor = with(convert(ColorSpaces.Srgb)) {
    UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())
}

@OptIn(ExperimentalForeignApi::class)
private class CobraButtonView(var onTraitsChanged: (() -> Unit)?) : UIButton(frame = CGRectZero.readValue()) {
    var glass = false
    var prominent = false

    /** The button has only an image and is as wide as it is tall. */
    var round = false
    private var spinner: UIActivityIndicatorView? = null
    private var spinnerColor: UIColor? = null

    /** Without a [color], the spinner has the colour UIKit gives the title. */
    fun showSpinner(visible: Boolean, color: UIColor?) {
        if (!visible) {
            spinner?.removeFromSuperview()
            spinner = null
            return
        }
        if (spinner == null) {
            spinner = UIActivityIndicatorView(UIActivityIndicatorViewStyleMedium).also {
                addSubview(it)
                it.startAnimating()
            }
            setNeedsLayout()
        }
        spinnerColor = color
        colourSpinner()
    }

    /** UIKit draws a glass title in the label colour and a gray one in the tint colour. */
    private fun colourSpinner() {
        spinner?.color = spinnerColor ?: if (glass) UIColor.labelColor else tintColor
    }

    /** The tint is known only once the button is in a window, and UIKit dims it behind an alert. */
    override fun tintColorDidChange() {
        super.tintColorDidChange()
        colourSpinner()
    }

    /** A busy button does not answer a touch. */
    override fun setHighlighted(highlighted: Boolean) {
        super.setHighlighted(highlighted && spinner == null)
    }

    /**
     * Glass is a capsule, and the ends of a tall one would cut into the first and last lines of a long label.
     * A button taller than one line keeps the corners it has on one line.
     */
    private fun limitGlassCorners() {
        val current = configuration ?: return
        if (!glass || round) return
        val oneLine = maxOf(sizeThatFits(CGSizeMake(Double.MAX_VALUE, Double.MAX_VALUE)).useContents { height }, MINIMUM_CONTROL_HEIGHT)
        val style = if (bounds.useContents { size.height } > oneLine + 1) {
            UIButtonConfigurationCornerStyleFixed
        } else {
            UIButtonConfigurationCornerStyleCapsule
        }
        val radius = oneLine / 2
        if (current.cornerStyle == style &&
            (style == UIButtonConfigurationCornerStyleCapsule || current.background.cornerRadius == radius)
        ) {
            return
        }
        if (style == UIButtonConfigurationCornerStyleFixed) current.background.cornerRadius = radius
        current.cornerStyle = style
        configuration = current
    }

    /**
     * iOS 26 blends the title of prominent glass with the colour beneath it, so that white turns cyan on blue.
     * The title already says that it prefers no vibrancy, and UIKit obeys only when that value changes.
     */
    private fun keepTitleColour() {
        if (!glass || !prominent || !enabled) return
        titleLabel?.preferredVibrancy = UILabelVibrancy.UILabelVibrancyAutomatic
        titleLabel?.preferredVibrancy = UILabelVibrancy.UILabelVibrancyNone
    }

    override fun layoutSubviews() {
        limitGlassCorners()
        // Lines that start at the leading edge would run into the round corners of a tall glass button.
        titleLabel?.textAlignment = NSTextAlignmentCenter
        super.layoutSubviews()
        keepTitleColour()
        spinner?.setCenter(bounds.useContents { CGPointMake(size.width / 2, size.height / 2) })
    }

    /** A new text size changes the size of the label. */
    override fun traitCollectionDidChange(previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        onTraitsChanged?.invoke()
    }
}
