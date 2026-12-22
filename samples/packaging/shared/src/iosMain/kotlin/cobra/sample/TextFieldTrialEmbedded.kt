package cobra.sample

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIAction
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventEditingChanged
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIFont
import platform.UIKit.UIKeyboardTypeDefault
import platform.UIKit.UIKeyboardTypeEmailAddress
import platform.UIKit.UIReturnKeyType
import platform.UIKit.UITextAutocapitalizationType
import platform.UIKit.UITextAutocorrectionType
import platform.UIKit.UITextField
import platform.UIKit.UITextFieldDelegateProtocol
import platform.UIKit.UITextInputProtocol
import platform.UIKit.UITextView
import platform.UIKit.UITextViewDelegateProtocol
import platform.UIKit.UIView
import platform.UIKit.accessibilityLabel
import platform.UIKit.labelColor
import platform.darwin.NSObject
import kotlin.math.ceil

// Configuration B in docs/trials/ios-glass-button.md.
@OptIn(ExperimentalComposeUiApi::class)
private val TextFieldInterop = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(),
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)

/** Form B. */
@Composable
internal fun EmbeddedTrialFields(demo: TextFieldTrialDemo, scroll: ScrollState) {
    val hosts = remember(demo) {
        demo.fields.map(::EmbeddedFieldHost).also { it.zipWithNext { host, next -> host.next = next } }
    }
    DisposableEffect(hosts) {
        onDispose { hosts.forEach(EmbeddedFieldHost::dispose) }
    }
    hosts.forEach { EmbeddedTrialField(it, demo.error(it.field), scroll) }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun EmbeddedTrialField(host: EmbeddedFieldHost, error: String?, scroll: ScrollState) {
    val density = LocalDensity.current
    val fontSize = TRIAL_FONT_SIZE * density.fontScale.toDouble()
    val position = remember { BringIntoViewRequester() }
    // Compose does this for its own fields. Here the form repeats it when the keyboard moves or the text changes,
    // and again once a field that grew has its new height. A field taller than the form shows the cursor's line.
    LaunchedEffect(host.focused, host.field.text) {
        if (host.focused) {
            snapshotFlow { scroll.viewportSize to scroll.maxValue }.collect { (visible, _) ->
                val tall = host.height * density.density > visible
                position.bringIntoView(if (tall) host.cursorLine(density.density) else null)
            }
        }
    }
    // Not in `UIKitView`'s update block: Compose can hold that block back until it next draws, and a change of the
    // text in a UIKit field gives Compose nothing to draw.
    val label = host.field.spokenLabel(error)
    val text = host.field.text
    SideEffect {
        host.style(label, fontSize)
        host.show(text)
    }
    TrialFieldFrame(host.field, error, host.focused) { modifier ->
        Layout(
            content = {
                UIKitView(
                    factory = { host.view },
                    properties = TextFieldInterop,
                )
            },
            modifier = modifier.bringIntoViewRequester(position),
            measurePolicy = remember(host) { EmbeddedFieldMeasurePolicy(host) },
        )
    }
}

/** One UIKit field. The app's text wins over the typed text, except while a word is unfinished. */
@OptIn(ExperimentalForeignApi::class)
private class EmbeddedFieldHost(val field: TextFieldTrialField) {
    private val input: UITextInputProtocol = if (field.lines == 1) UITextField() else UITextView()
    val view: UIView = input as UIView
    var next: EmbeddedFieldHost? = null
    var focused by mutableStateOf(false)
    private val delegate = EmbeddedFieldDelegate(this)
    private val changed = UIAction.actionWithHandler { onTyped() }
    private var accepted = ""
    private var fontSize = 0.0
    private var sizeRevision by mutableIntStateOf(0)

    private var shown: String
        get() = when (view) {
            is UITextField -> view.text.orEmpty()
            is UITextView -> view.text
            else -> ""
        }
        set(value) {
            when (view) {
                is UITextField -> view.text = value
                is UITextView -> view.text = value
            }
        }

    init {
        input.autocorrectionType = UITextAutocorrectionType.UITextAutocorrectionTypeNo
        // UIKit starts sentences with a capital by default, and Compose does not.
        input.autocapitalizationType = UITextAutocapitalizationType.UITextAutocapitalizationTypeNone
        input.textContentType = field.contentType
        input.keyboardType =
            if (field.keyboardType == KeyboardType.Email) UIKeyboardTypeEmailAddress else UIKeyboardTypeDefault
        input.secureTextEntry = field.secure
        input.returnKeyType = when (field.imeAction) {
            ImeAction.Next -> UIReturnKeyType.UIReturnKeyNext
            ImeAction.Done -> UIReturnKeyType.UIReturnKeyDone
            else -> UIReturnKeyType.UIReturnKeyDefault
        }
        when (view) {
            is UITextField -> {
                view.delegate = delegate
                view.addAction(changed, forControlEvents = UIControlEventEditingChanged)
            }
            is UITextView -> {
                view.setDelegate(delegate)
                view.textColor = UIColor.labelColor
                view.backgroundColor = UIColor.clearColor
                // The form scrolls, and the field grows with its text.
                view.scrollEnabled = false
                view.textContainerInset = UIEdgeInsetsMake(TEXT_INSET, 0.0, TEXT_INSET, 0.0)
                view.textContainer.lineFragmentPadding = 0.0
            }
        }
    }

    fun style(label: String, fontSize: Double) {
        view.accessibilityLabel = label
        if (fontSize == this.fontSize) return
        this.fontSize = fontSize
        val font = UIFont.systemFontOfSize(fontSize)
        when (view) {
            is UITextField -> view.font = font
            is UITextView -> view.font = font
        }
        sizeRevision++
    }

    /** Shows the app's text and leaves the cursor at its offset. */
    fun show(text: String) {
        if (text == shown || input.markedTextRange != null) return
        accepted = text
        replace(text, cursor())
    }

    fun onTyped() {
        val typed = shown
        if (input.markedTextRange != null) {
            // Replacing the text now would end the unfinished word. The app decides once the word is finished.
            field.change(typed)
        } else {
            if (field.accepts(typed)) {
                accepted = typed
            } else {
                // The text after the cursor is unchanged, so its length gives the place before the refused change.
                replace(accepted, cursor() + accepted.length - typed.length)
            }
            field.change(accepted)
        }
        sizeRevision++
    }

    fun onReturn() {
        if (field.imeAction == ImeAction.Next) next?.view?.becomeFirstResponder() else view.resignFirstResponder()
    }

    private fun cursor(): Long =
        input.selectedTextRange?.let { input.offsetFromPosition(input.beginningOfDocument, toPosition = it.start) } ?: 0L

    private fun replace(text: String, cursor: Long) {
        shown = text
        sizeRevision++
        val offset = cursor.coerceIn(0L, text.length.toLong())
        val position = input.positionFromPosition(input.beginningOfDocument, offset = offset) ?: return
        input.selectedTextRange = input.textRangeFromPosition(position, toPosition = position)
    }

    val height: Double get() = view.bounds.useContents { size.height }

    /** The line with the cursor, in pixels. */
    fun cursorLine(density: Float): Rect? = input.selectedTextRange?.let { range ->
        input.caretRectForPosition(range.start).useContents {
            val bottom = origin.y + size.height + TEXT_INSET
            Rect(0f, origin.y.toFloat() * density, 0f, bottom.toFloat() * density)
        }
    }

    /** Reading the size in a measurement repeats that measurement when the text or the font changes. */
    fun widthOnOneLine(): Double {
        sizeRevision
        return view.sizeThatFits(CGSizeMake(WIDE, WIDE)).useContents { width }
    }

    fun heightWithin(width: Double): Double {
        sizeRevision
        val lines = field.lines * UIFont.systemFontOfSize(fontSize).lineHeight + 2 * TEXT_INSET
        return maxOf(MINIMUM_HEIGHT, lines, view.sizeThatFits(CGSizeMake(width, WIDE)).useContents { height })
    }

    fun dispose() {
        next = null
        // The action holds this host, and the view holds the action.
        (view as? UITextField)?.removeAction(changed, forControlEvents = UIControlEventEditingChanged)
        view.resignFirstResponder()
    }
}

@OptIn(ExperimentalForeignApi::class)
private class EmbeddedFieldDelegate(private val host: EmbeddedFieldHost) :
    NSObject(), UITextFieldDelegateProtocol, UITextViewDelegateProtocol {
    override fun textFieldDidBeginEditing(textField: UITextField) {
        host.focused = true
    }

    override fun textFieldDidEndEditing(textField: UITextField) {
        host.focused = false
    }

    override fun textFieldShouldReturn(textField: UITextField): Boolean {
        host.onReturn()
        return false
    }

    override fun textViewDidBeginEditing(textView: UITextView) {
        host.focused = true
    }

    override fun textViewDidEndEditing(textView: UITextView) {
        host.focused = false
    }

    override fun textViewDidChange(textView: UITextView) = host.onTyped()
}

/** Compose does not promise intrinsic sizes for an embedded view, so the field answers with UIKit's sizes. */
private class EmbeddedFieldMeasurePolicy(private val host: EmbeddedFieldHost) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.constrainWidth(widthOnOneLine())
        val height = constraints.constrainHeight(heightWithin(width))
        val view = measurables.single().measure(Constraints.fixed(width, height))
        return layout(width, height) { view.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        widthOnOneLine()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        widthOnOneLine()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightWithin(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightWithin(width)

    private fun Density.widthOnOneLine(): Int = toWholePixels(host.widthOnOneLine())

    private fun Density.heightWithin(width: Int): Int = toWholePixels(
        host.heightWithin(if (width == Constraints.Infinity) WIDE else width / density.toDouble()),
    )

    private fun Density.toWholePixels(points: Double): Int = ceil(points * density - 0.01).toInt()
}

private const val MINIMUM_HEIGHT = 44.0
private const val TEXT_INSET = 11.0
private const val WIDE = 100_000.0
