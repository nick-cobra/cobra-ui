package cobra.sample

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.unit.dp
import cobra.ui.CobraTheme
import cobra.ui.NativeDismissResult
import cobra.ui.NativeSheet
import cobra.ui.NativeSheetBackground
import cobra.ui.NativeSheetContentHeight
import cobra.ui.NativeStepSheet
import cobra.ui.createCobraUIContentController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.delay
import platform.CoreGraphics.CGRectGetHeight
import platform.CoreGraphics.CGRectGetMaxY
import platform.CoreGraphics.CGRectGetMinY
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UILabel
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIViewController
import platform.UIKit.accessibilityValue
import platform.UIKit.navigationController
import platform.UIKit.sheetPresentationController

/**
 * A page with one sheet that is as high as its content, for tests. [component] is "sheet" or "steps". [content] is
 * "rows", "field", "column", "list" or "fill". The component "uikit" is UIKit's own largest sheet at the lower edge. With [large] it is an ordinary large sheet, to compare with.
 */
public class ContentHeightPage(private val component: String, private val content: String, private val large: Boolean) {
    public var open: Boolean by mutableStateOf(false)
    public var rows: Int by mutableIntStateOf(3)

    /** A text in the first step, which takes more lines in a narrower window. */
    public var text: String by mutableStateOf("")
    public var guarded: Boolean by mutableStateOf(false)
    public var held: Boolean by mutableStateOf(false)
    public var showsGrabber: Boolean by mutableStateOf(true)
    public var glass: Boolean by mutableStateOf(false)
    public var closeTitle: String? by mutableStateOf(null)

    /** How often the library has asked to close the sheet. */
    public var closed: Int by mutableIntStateOf(0)
        private set

    /** The height of the content of each step that is on show or was, in points. A sheet has the step "First" only. */
    private val heights = mutableMapOf<String, Double>()
    private val ends = mutableMapOf<String, Double>()
    public fun contentHeight(step: String): Double = heights[step] ?: 0.0

    private val steps = mutableStateListOf("First")
    public fun next() { steps.add("Second") }
    public fun back() { if (steps.size > 1) steps.removeAt(steps.lastIndex) }

    private fun close() {
        closed++
        open = false
    }

    public fun createScreen(): UIViewController = createCobraUIContentController {
        CobraTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                    TextButton(onClick = { open = true }) { Text("Open") }
                    Text("Closed $closed")
                }
            }
            if (open) when (component) {
                "sheet" -> Sheet()
                "steps" -> Steps()
                else -> UIKitSheet()
            }
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    @Composable
    private fun UIKitSheet() {
        val host = LocalUIViewController.current
        LaunchedEffect(host) {
            val label = UILabel(CGRectMake(24.0, 24.0, 200.0, 40.0)).apply { text = "Players" }
            val sheet = UIViewController()
            sheet.view.addSubview(label)
            sheet.sheetPresentationController?.detents = listOf(UISheetPresentationControllerDetent.largeDetent())
            sheet.sheetPresentationController?.prefersEdgeAttachedInCompactHeight = true
            host.presentViewController(sheet, animated = true, completion = null)
            while (true) {
                val height = CGRectGetHeight(sheet.view.bounds)
                label.accessibilityValue = "$height $height 0 0 0"
                delay(100)
            }
        }
    }

    @Composable
    private fun Sheet() {
        val background = if (glass) NativeSheetBackground.SystemMaterial else NativeSheetBackground.Opaque
        if (large) {
            NativeSheet(
                onDismissRequest = ::close, holdDetent = held, dismissGuarded = guarded, dismissButtonTitle = closeTitle,
                background = background,
            ) { Content("First") }
        } else {
            NativeSheet(
                contentHeight = NativeSheetContentHeight(showsGrabber), onDismissRequest = ::close, holdDetent = held,
                dismissGuarded = guarded, dismissButtonTitle = closeTitle, background = background,
            ) { Content("First") }
        }
    }

    @Composable
    private fun Steps() {
        val background = if (glass) NativeSheetBackground.SystemMaterial else NativeSheetBackground.Opaque
        val onDismissRequest = { close(); NativeDismissResult.Accepted }
        if (large) {
            NativeStepSheet(
                steps = steps, onBackRequested = ::back, stepTitle = { it }, onDismissRequest = onDismissRequest,
                dismissButtonTitle = closeTitle, dismissGuarded = guarded, background = background,
            ) { Content(it) }
        } else {
            NativeStepSheet(
                contentHeight = NativeSheetContentHeight(showsGrabber), steps = steps, onBackRequested = ::back,
                stepTitle = { it }, onDismissRequest = onDismissRequest, dismissButtonTitle = closeTitle,
                dismissGuarded = guarded, background = background,
            ) { Content(it) }
        }
    }

    @Composable
    private fun Content(step: String) {
        val density = LocalDensity.current.density
        val measured = Modifier.onGloballyPositioned {
            heights[step] = it.size.height / density.toDouble()
            ends[step] = (it.positionInRoot().y + it.size.height) / density.toDouble()
        }.padding(horizontal = 24.dp)
        when (content) {
            // Measured inside the scrolling, so that a sheet that is too low does not make it look lower.
            "rows", "field" -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).then(measured)) {
                Heading(step)
                if (step == "First") {
                    Actions()
                    if (text.isNotEmpty()) Text(text)
                    repeat(rows) { PlayerRow(it + 1) }
                } else {
                    repeat(9) { PlayerRow(it + 1) }
                }
                if (content == "field") Note()
            }
            "column" -> Column(Modifier.fillMaxWidth().then(measured)) {
                Heading(step)
                Column(Modifier.verticalScroll(rememberScrollState())) { repeat(40) { PlayerRow(it + 1) } }
            }
            "list" -> Column(Modifier.fillMaxWidth().then(measured)) {
                Heading(step)
                LazyColumn { items(40) { PlayerRow(it + 1) } }
            }
            "fill" -> Column(Modifier.fillMaxWidth().then(measured).fillMaxSize()) { Heading(step) }
            else -> error("There is no content $content")
        }
    }

    @Composable
    private fun Actions() = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { rows++ }) { Text("Add") }
        TextButton(onClick = { rows-- }) { Text("Remove") }
        if (component == "steps") TextButton(onClick = ::next) { Text("Next") }
        if (closeTitle != null) {
            TextButton(onClick = { guarded = !guarded }) { Text(if (guarded) "Stop guarding" else "Guard") }
            if (component == "sheet") TextButton(onClick = { held = !held }) { Text(if (held) "Let go" else "Hold") }
        }
    }

    /** Its accessibility value tells a UI test the height of the sheet, that of its parts together, where its safe area and the sheet itself start, and the space between the content and the safe area. */
    @OptIn(ExperimentalForeignApi::class)
    @Composable
    private fun Heading(step: String) {
        val controller = LocalUIViewController.current
        var measures by remember { mutableStateOf("") }
        LaunchedEffect(controller) {
            while (true) {
                val navigation = controller.navigationController
                val view = (navigation ?: controller).view
                val top = CGRectGetMinY(controller.view.convertRect(controller.view.bounds, toView = view))
                // A step begins behind the bar, which is its safe area. The content of a sheet with Close begins below it.
                val bar = if (component == "steps") controller.view.safeAreaInsets.useContents { this.top } else top
                val safe = view.safeAreaInsets.useContents { bottom }
                val grabber = if (component == "sheet") 20.0 else 0.0
                val end = CGRectGetMaxY(view.convertRect(view.bounds, toView = null)) - safe
                // In the sheet itself, because UIKit draws a low sheet a little smaller from iOS 26 on.
                val last = top + (ends[step] ?: 0.0)
                val space = CGRectGetHeight(view.bounds) - safe - last
                measures = "${CGRectGetHeight(view.bounds)} ${contentHeight(step) + grabber + bar + safe} $end ${end + safe - CGRectGetHeight(view.bounds)} $space"
                delay(100)
            }
        }
        Text("Players", Modifier.padding(vertical = 8.dp).semantics { stateDescription = measures })
    }
}

@Composable
private fun Note() {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), label = { Text("Note") }, singleLine = true)
}

@Composable
private fun PlayerRow(number: Int) = Box {
    Column(Modifier.testTag("Row $number")) {
        Text("Player $number", Modifier.padding(vertical = 12.dp))
        HorizontalDivider()
    }
}
