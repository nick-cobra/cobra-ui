package cobra.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectGetHeight
import platform.CoreGraphics.CGRectGetMaxY
import platform.Foundation.NSMapTable
import platform.UIKit.UIRectEdgeNone
import platform.UIKit.UIScreen
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIViewController
import platform.UIKit.navigationController
import platform.UIKit.sheetPresentationController
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.experimental.ExperimentalNativeApi
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.native.ref.WeakReference

/** True in a root of a sheet with a [NativeSheetContentHeight]. */
internal val LocalSheetFitsContent = staticCompositionLocalOf { false }

/** What one Compose root in a sheet needs, and the most that the sheet can give it. Both are points without the bar. */
private class SheetFit : NSObject() {
    var needed: Double? = null
    var most: Double? by mutableStateOf(null)
    private var round by mutableIntStateOf(0)

    /** Its content or the window can have changed while another step was on show, so the old height counts no longer. */
    fun measureAgain() {
        needed = null
        round++
    }

    /** Makes the layout that calls it run again after [measureAgain]. */
    fun observe(): Int = round
}

/** Weak, so that neither a detent nor a root keeps a sheet that has closed. */
private val fits = NSMapTable.weakToStrongObjectsMapTable()

private fun fitOf(root: UIViewController): SheetFit =
    fits.objectForKey(root) as SheetFit? ?: SheetFit().also { fits.setObject(it, forKey = root) }

/** The height of one sheet that is as high as the content of [root]. A step sheet changes the root with its step. */
@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
internal class SheetFitDetent {
    private var shown: WeakReference<UIViewController>? = null
    private var last: Double? = null

    var root: UIViewController?
        get() = shown?.get()
        set(value) { shown = value?.let(::WeakReference) }

    /** Another [step] is on show from now on. Until it has been measured, the sheet stays as it is. */
    fun moveTo(step: UIViewController) {
        root = step
        fitOf(step).measureAgain()
    }

    /** UIKit adds the safe area at the bottom to the value. */
    fun create(): UISheetPresentationControllerDetent =
        UISheetPresentationControllerDetent.customDetentWithIdentifier("cobra.content") { context ->
            val most = context?.maximumDetentValue ?: return@customDetentWithIdentifier last ?: 0.0
            val root = root
            val fit = root?.let(::fitOf)
            val bar = root?.navigationController?.navigationBar?.let { bar ->
                // From iOS 26 on, there is a space above the bar. UIKit leaves it out for a root that begins below the bar.
                if (root.edgesForExtendedLayout == UIRectEdgeNone) CGRectGetHeight(bar.frame) else CGRectGetMaxY(bar.frame)
            } ?: 0.0
            if (fit != null && fit.most != most - bar) fit.most = most - bar
            // A root that has not been measured yet asks again once it has, so the sheet stays as it is until then.
            val wanted = fit?.needed?.let { it + bar } ?: last ?: (most / 2)
            min(most, wanted).also { last = it }
        }
}

/** Asks UIKit for the height of an open [sheet] again. [animated] is one movement, also while another one runs. */
internal fun refitSheet(sheet: UIViewController, animated: Boolean = true) {
    if (sheet.presentingViewController == null || sheet.isBeingDismissed()) return
    val presentation = sheet.sheetPresentationController ?: return
    if (animated) presentation.animateChanges { presentation.invalidateDetents() } else presentation.invalidateDetents()
}

/**
 * Lays [content] out below [topInset], with the most height that the sheet can have rather than the one it has now,
 * and makes the sheet as high as the result. The safe area at the bottom and the keyboard stay free.
 */
@Composable
internal fun SheetFitLayout(topInset: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    val controller = LocalUIViewController.current
    val fit = remember(controller) { fitOf(controller) }
    val safeBottom = sheetBottomInset()
    val keyboard = WindowInsets.ime
    Layout(content, modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) { measurables, constraints ->
        fit.observe()
        val top = topInset.roundToPx()
        val most = fit.most
        // The keyboard covers the safe area.
        val covered = max(keyboard.getBottom(this) - safeBottom.dp.roundToPx(), 0)
        val limit = max((most ?: screenHeight()).dp.toPx().toInt() - top - covered, 0)
        val placeables = measurables.map { it.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = limit)) }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        val own = (height + top) / density.toDouble()
        val needed = when {
            height < limit -> own
            // It would take more, and had it before the keyboard came.
            covered > 0 -> max(own, fit.needed ?: 0.0)
            else -> most ?: own
        }
        val before = fit.needed
        if (before == null || abs(needed - before) > 0.1) {
            fit.needed = needed
            val sheet = controller.navigationController ?: controller
            // At once for a sheet that opens, so that it has this height from its first frame. Otherwise after this layout:
            // UIKit lays a new step out without animations, and the sheet would jump.
            if (before == null && sheet.isBeingPresented()) refitSheet(sheet, animated = false)
            else dispatch_async(dispatch_get_main_queue()) { refitSheet(sheet) }
        }
        layout(constraints.maxWidth, constraints.maxHeight) { placeables.forEach { it.placeRelative(0, top) } }
    }
}

/** Counts only until UIKit has told the most that the sheet can have. */
@OptIn(ExperimentalForeignApi::class)
private fun screenHeight(): Double = UIScreen.mainScreen.bounds.useContents { size.height }
