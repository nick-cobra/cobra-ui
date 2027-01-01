package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSize
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSString
import platform.Foundation.setValue
import platform.UIKit.NSFontAttributeName
import platform.UIKit.UIAction
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIControlStateSelected
import platform.UIKit.UIEdgeInsets
import platform.UIKit.UIEdgeInsetsZero
import platform.UIKit.UIFont
import platform.UIKit.UIFontMetrics
import platform.UIKit.UIFontTextStyleFootnote
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UIFontWeightRegular
import platform.UIKit.UIFontWeightSemibold
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIImage
import platform.UIKit.UILabel
import platform.UIKit.UILargeContentViewerInteraction
import platform.UIKit.UILargeContentViewerInteractionDelegateProtocol
import platform.UIKit.UILargeContentViewerItemProtocol
import platform.UIKit.UILongPressGestureRecognizer
import platform.UIKit.UISegmentedControl
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceLayoutDirection
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.addInteraction
import platform.UIKit.sizeWithAttributes
import platform.darwin.NSObject
import kotlin.math.ceil
import kotlin.math.floor

/** The size of UIKit's own labels, which do not follow the text size. */
private const val STANDARD_FONT_SIZE = 13.0

/** Keeps large letters clear of the round ends of the selected segment. UIKit cuts labels off at 8 points. */
private const val SMALLEST_LABEL_PADDING = 12.0
private const val LABEL_PADDING = 20.0
private const val VERTICAL_PADDING = 16.0
private const val MINIMUM_SEGMENT_WIDTH = 44.0

/** A public property of views and actions that UIKit declares in a way that Kotlin does not see. */
private const val IDENTIFIER = "accessibilityIdentifier"

@OptIn(ExperimentalForeignApi::class)
@Composable
public actual fun NativeSegmentedControl(
    segments: List<NativeSegment>,
    selectedId: String?,
    onSelected: (String) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    requireSegments(segments, selectedId)
    val host = remember { IosSegmentedControlHost() }
    // UIKit moves the selection on a tap. This repeats the update below, which moves it back if the app kept its own.
    host.taps
    SideEffect { host.update(segments, selectedId, onSelected, enabled) }
    DisposableEffect(host) {
        onDispose(host::dispose)
    }
    IosNativeControl(host.container, host::sizeWithin, modifier)
}

/** Kotlin/Native tells `String` and `String?` apart in compiled code. Android does not, so it needs no such entry. */
@Deprecated("For apps compiled before the selection could be null", level = DeprecationLevel.HIDDEN)
@Composable
public fun NativeSegmentedControl(
    segments: List<NativeSegment>,
    selectedId: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
): Unit = NativeSegmentedControl(segments, selectedId as String?, onSelected, modifier, enabled)

@OptIn(ExperimentalForeignApi::class)
private class IosSegmentedControlHost {
    private val action = NativeButtonAction()
    private val view = CobraSegmentedControlView { sizeRevision++ }
    val container = CobraLargeContentContainer(view)

    // The handler holds the action and not this host, so the control and its host do not retain each other.
    private val nativeAction = action.let { current -> UIAction.actionWithHandler { current() } }
    private var segments = emptyList<NativeSegment>()
    private var shownId: String? = null
    private var sizeRevision by mutableIntStateOf(0)
    var taps by mutableIntStateOf(0)
        private set

    init {
        view.addAction(nativeAction, forControlEvents = UIControlEventValueChanged)
    }

    fun update(segments: List<NativeSegment>, selectedId: String?, onSelected: (String) -> Unit, enabled: Boolean) {
        action.update({ selectionMoved(onSelected.takeIf { enabled }) }, acceptsTaps = true)
        if (segments != this.segments) {
            this.segments = segments.toList()
            view.showSegments(segments.map { it.label }, segments.map { it.testTag })
            sizeRevision++
        }
        view.enabled = enabled
        shownId = selectedId
        // Without a selection this is -1, which is UIKit's own index for no segment.
        val index = segments.indexOfFirst { it.id == selectedId }.toLong()
        if (view.selectedSegmentIndex != index) view.selectedSegmentIndex = index
    }

    private fun selectionMoved(onSelected: ((String) -> Unit)?) {
        // UIKit has the index -1 when no segment is selected. That is no choice, and the update shows the app's own again.
        val id = segments.getOrNull(view.selectedSegmentIndex.toInt())?.id
        if (id == shownId) return
        taps++
        if (id == null) return
        shownId = id
        onSelected?.invoke(id)
    }

    fun sizeWithin(width: Double): CValue<CGSize> {
        sizeRevision
        return view.sizeWithin(width)
    }

    fun dispose() {
        action.retire()
        view.removeAction(nativeAction, forControlEvents = UIControlEventValueChanged)
        view.onTraitsChanged = null
    }
}

/**
 * At the accessibility text sizes, UIKit answers a long press on a segmented control with a list of all its labels.
 * With this interaction, its large content viewer shows the label of the pressed segment instead. The interaction is
 * on a view around the control because a disabled control gets no touches.
 */
@OptIn(ExperimentalForeignApi::class)
private class CobraLargeContentContainer(
    private val control: UISegmentedControl,
) : UIView(frame = CGRectZero.readValue()), UILargeContentViewerInteractionDelegateProtocol {
    init {
        control.autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        addSubview(control)
        addInteraction(UILargeContentViewerInteraction(delegate = this))
    }

    @ObjCSignatureOverride
    override fun largeContentViewerInteraction(
        interaction: UILargeContentViewerInteraction,
        itemAtPoint: CValue<CGPoint>,
    ): UILargeContentViewerItemProtocol? {
        val segments = control.numberOfSegments.toInt()
        val (width, height) = bounds.useContents { size.width to size.height }
        val (x, y) = itemAtPoint.useContents { x to y }
        if (x < 0 || x >= width || y < 0 || y >= height) return null
        val fromLeft = (x / width * segments).toInt()
        val mirrored = control.effectiveUserInterfaceLayoutDirection ==
            UIUserInterfaceLayoutDirection.UIUserInterfaceLayoutDirectionRightToLeft
        val index = if (mirrored) segments - 1 - fromLeft else fromLeft
        return LargeLabel(control.titleForSegmentAtIndex(index.toULong()))
    }

    /** A long press selects nothing. For a delegate without this method, UIKit has a default action of its own. */
    @ObjCSignatureOverride
    override fun largeContentViewerInteraction(
        interaction: UILargeContentViewerInteraction,
        didEndOnItem: UILargeContentViewerItemProtocol?,
        atPoint: CValue<CGPoint>,
    ) = Unit
}

@OptIn(ExperimentalForeignApi::class)
private class LargeLabel(private val label: String?) : NSObject(), UILargeContentViewerItemProtocol {
    override fun showsLargeContentViewer(): Boolean = true

    override fun largeContentTitle(): String? = label

    override fun largeContentImage(): UIImage? = null

    override fun scalesLargeContentImage(): Boolean = false

    override fun largeContentImageInsets(): CValue<UIEdgeInsets> = UIEdgeInsetsZero.readValue()
}

/** UIKit's labels keep one size and are cut off when they do not fit. These follow the text size as far as they fit. */
@OptIn(ExperimentalForeignApi::class)
private class CobraSegmentedControlView(
    var onTraitsChanged: (() -> Unit)?,
) : UISegmentedControl(frame = CGRectZero.readValue()) {
    private var labels = emptyList<String>()
    private var tags = emptyList<String?>()
    private var hasHadTags = false
    private var taggedViews = emptyList<UIView>()
    private var shownFontSize = STANDARD_FONT_SIZE

    fun showSegments(labels: List<String>, tags: List<String?>) {
        this.labels = labels
        this.tags = tags
        hasHadTags = hasHadTags || tags.any { it != null }
        while (numberOfSegments.toInt() > labels.size) removeSegmentAtIndex(numberOfSegments - 1u, animated = false)
        labels.forEachIndexed { index, label ->
            if (index < numberOfSegments.toInt()) {
                setTitle(label, forSegmentAtIndex = index.toULong())
            } else {
                insertSegmentWithTitle(label, atIndex = index.toULong(), animated = false)
            }
        }
        if (hasHadTags && isIos26OrLater()) tagActions()
        setNeedsLayout()
    }

    /** From iOS 26, a UI test finds a segment by the identifier of its action. The selection is reported by the control. */
    private fun tagActions() = labels.zip(tags).forEachIndexed { index, (label, tag) ->
        val action = UIAction.actionWithTitle(label, image = null, identifier = null) {}
        action.setValue(tag, forKey = IDENTIFIER)
        setAction(action, forSegmentAtIndex = index.toULong())
    }

    /**
     * Before iOS 26, a UI test finds the view of a segment, which UIKit makes itself. It is the one with a label in it.
     * If the views do not match the segments, none has a tag.
     */
    private fun tagViews() {
        val views = subviews.filterIsInstance<UIView>().filter { view -> view.subviews.any { it is UILabel } }
            .sortedBy { view -> view.frame.useContents { origin.x } }
        taggedViews.forEach { it.setValue(null, forKey = IDENTIFIER) }
        taggedViews = if (views.size == tags.size) views else emptyList()
        val mirrored = effectiveUserInterfaceLayoutDirection ==
            UIUserInterfaceLayoutDirection.UIUserInterfaceLayoutDirectionRightToLeft
        taggedViews.zip(if (mirrored) tags.reversed() else tags) { view, tag -> view.setValue(tag, forKey = IDENTIFIER) }
    }

    /** The width that the labels need at the text size, and the height at [width]. */
    fun sizeWithin(width: Double): CValue<CGSize> {
        val segment = maxOf(ceil(widestLabel(wantedFontSize())) + LABEL_PADDING, MINIMUM_SEGMENT_WIDTH)
        return CGSizeMake(segment * labels.size, ceil(selectedFont(fontSizeWithin(width)).lineHeight) + VERTICAL_PADDING)
    }

    private fun wantedFontSize(): Double = maxOf(
        UIFontMetrics.metricsForTextStyle(UIFontTextStyleFootnote)
            .scaledValueForValue(STANDARD_FONT_SIZE, compatibleWithTraitCollection = traitCollection),
        STANDARD_FONT_SIZE,
    )

    /** The largest size up to the wanted one at which every label fits, or the standard size if none does. */
    private fun fontSizeWithin(width: Double): Double {
        val room = floor(width / labels.size) - SMALLEST_LABEL_PADDING
        var tooLarge = wantedFontSize()
        if (widestLabel(tooLarge) <= room) return tooLarge
        var size = STANDARD_FONT_SIZE
        repeat(7) {
            val between = (size + tooLarge) / 2
            if (widestLabel(between) <= room) size = between else tooLarge = between
        }
        return size
    }

    private fun widestLabel(fontSize: Double): Double {
        val attributes = mapOf<Any?, Any?>(NSFontAttributeName to selectedFont(fontSize))
        return labels.maxOfOrNull { (it as NSString).sizeWithAttributes(attributes).useContents { width } } ?: 0.0
    }

    /** UIKit draws the selected label a little heavier, and so wider, than the others. */
    private fun selectedFont(size: Double): UIFont =
        UIFont.systemFontOfSize(size, if (isIos26OrLater()) UIFontWeightMedium else UIFontWeightSemibold)

    /**
     * UIKit's own long press would show its list of all labels, sometimes instead of the large content viewer. UIKit
     * asks this about the recognisers of the views around the control too, so it refuses only the control's own.
     */
    override fun gestureRecognizerShouldBegin(gestureRecognizer: UIGestureRecognizer): Boolean {
        val uikitsList = gestureRecognizer is UILongPressGestureRecognizer && gestureRecognizer.view == this
        return !(uikitsList && UILargeContentViewerInteraction.enabled) && super.gestureRecognizerShouldBegin(gestureRecognizer)
    }

    /** UIKit keeps a point below the control for a shadow, which would make it a point taller than its place. */
    override fun alignmentRectInsets(): CValue<UIEdgeInsets> = UIEdgeInsetsZero.readValue()

    override fun layoutSubviews() {
        val size = fontSizeWithin(bounds.useContents { this.size.width })
        if (size != shownFontSize) {
            shownFontSize = size
            val fonts = mapOf(
                UIControlStateNormal to UIFont.systemFontOfSize(size, UIFontWeightRegular),
                UIControlStateSelected to selectedFont(size),
            )
            for ((state, font) in fonts) {
                val attributes = mapOf<Any?, Any?>(NSFontAttributeName to font)
                setTitleTextAttributes(attributes.takeIf { size > STANDARD_FONT_SIZE }, forState = state)
            }
        }
        super.layoutSubviews()
        if (hasHadTags && !isIos26OrLater()) tagViews()
    }

    /** A new text size changes the size of the labels. */
    override fun traitCollectionDidChange(previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        setNeedsLayout()
        onTraitsChanged?.invoke()
    }
}
