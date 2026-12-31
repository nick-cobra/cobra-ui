package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSize
import platform.UIKit.UIView
import kotlin.math.ceil

internal const val MINIMUM_CONTROL_HEIGHT = 44.0

// Configuration B in docs/trials/ios-glass-button.md.
@OptIn(ExperimentalComposeUiApi::class)
private val ControlInterop = UIKitInteropProperties(
    interactionMode = UIKitInteropInteractionMode.Cooperative(),
    isNativeAccessibilityEnabled = true,
    placedAsOverlay = true,
)

/**
 * A UIKit [view] over the Compose content. [sizeWithin] gives the size it needs in a width in points. Reading
 * Compose state there repeats a measurement when that state changes.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
internal fun IosNativeControl(view: UIView, sizeWithin: (width: Double) -> CValue<CGSize>, modifier: Modifier) {
    Layout(
        content = { UIKitView(factory = { ScrollEdgeClip(view) }, properties = ControlInterop) },
        modifier = modifier,
        measurePolicy = remember(view) { IosNativeControlMeasurePolicy(sizeWithin) },
    )
}

/**
 * Answers a parent's questions with the control's own sizes. Compose does not promise intrinsic sizes for an
 * embedded view.
 */
@OptIn(ExperimentalForeignApi::class)
private class IosNativeControlMeasurePolicy(private val sizeWithin: (Double) -> CValue<CGSize>) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val width = constraints.constrainWidth(widthOnOneLine())
        val height = constraints.constrainHeight(heightAt(width))
        val control = measurables.single().measure(Constraints.fixed(width, height))
        return layout(width, height) { control.place(0, 0) }
    }

    /** The whole label on one line: a narrower button could break inside a word. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        widthOnOneLine()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int =
        widthOnOneLine()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightAt(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int =
        heightAt(width)

    private fun Density.widthOnOneLine(): Int = sizeWithin(Double.MAX_VALUE).useContents { toWholePixels(width) }

    private fun Density.heightAt(width: Int): Int {
        val points = if (width == Constraints.Infinity) Double.MAX_VALUE else width / density.toDouble()
        return sizeWithin(points).useContents { toWholePixels(maxOf(height, MINIMUM_CONTROL_HEIGHT)) }
    }

    /** Rounds up, or a label could lose the last part of a point it needs to stay on its line. */
    private fun Density.toWholePixels(points: Double): Int = ceil(points * density - 0.01).toInt()
}
