package cobra.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIControlEventPrimaryActionTriggered
import platform.UIKit.UINavigationController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityLabel
import platform.UIKit.navigationItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Close of an open [NativeSheet] while its caller keeps the sheet, closes it, guards it or renames Close. */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class IosSheetCloseTest {
    private class TestOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private class RecordingHost : UIViewController(nibName = null, bundle = null) {
        val sheets = mutableListOf<UIViewController>()

        override fun presentedViewController(): UIViewController? = sheets.lastOrNull()

        override fun presentViewController(
            viewControllerToPresent: UIViewController,
            animated: Boolean,
            completion: (() -> Unit)?,
        ) {
            sheets += viewControllerToPresent
            completion?.invoke()
        }
    }

    private class Caller {
        var host by mutableStateOf(RecordingHost())
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0)).apply { hidden = false }
        val environment = TestOwner().let { NativePresentationEnvironment(it, it) { body -> body() } }
        var open by mutableStateOf(true)
        var title by mutableStateOf<String?>("Close")
        var guarded by mutableStateOf(false)
        var held by mutableStateOf(false)
        var background by mutableStateOf(NativeSheetBackground.Opaque)
        var requests = 0
        var answer: () -> Unit = {}

        /** Kept from before the sheet closes, because it then loses its action. */
        val close: UIBarButtonItem by lazy { newestClose() }
        private val sender: UIButton by lazy { senderOf(close) }

        fun newestClose(): UIBarButtonItem {
            val sheet = host.sheets.single() as UINavigationController
            return assertNotNull(sheet.topViewController?.navigationItem?.leftBarButtonItem)
        }
        fun attach() { window.rootViewController = host }
        fun pressClose() = sender.sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
    }

    private fun press(button: UIBarButtonItem) = senderOf(button).sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)

    private fun ComposeUiTest.advance(frames: Int) = repeat(frames) { mainClock.advanceTimeByFrame() }

    private fun withSheet(attached: Boolean = true, test: ComposeUiTest.(Caller) -> Unit) = runComposeUiTest {
        val caller = Caller()
        try {
            if (attached) caller.attach()
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalUIViewController provides caller.host) {
                    if (caller.open) {
                        NativeSheet(
                            holdDetent = caller.held,
                            onDismissRequest = { caller.requests++; caller.answer() },
                            environment = caller.environment,
                            dismissGuarded = caller.guarded,
                            dismissButtonTitle = caller.title,
                            background = caller.background,
                        ) {}
                    }
                }
            }
            advance(3)
            test(caller)
        } finally {
            caller.window.hidden = true
        }
    }

    @Test
    fun closeWorksAgainWhenTheCallerKeepsTheSheet() = withSheet { caller ->
        caller.pressClose()
        caller.pressClose()
        assertEquals(1, caller.requests)
        assertFalse(caller.close.enabled)

        advance(5)
        assertTrue(caller.close.enabled, "The caller kept the sheet")
        caller.pressClose()
        assertEquals(2, caller.requests)
        assertFalse(caller.close.enabled)

        advance(5)
        assertTrue(caller.close.enabled, "Each refusal gives Close back")
    }

    @Test
    fun closeIsDisabledForTwoFramesAfterATap() = withSheet { caller ->
        caller.pressClose()
        advance(1)
        assertFalse(caller.close.enabled)
        advance(1)
        assertTrue(caller.close.enabled)
    }

    @Test
    fun theWaitOfAReplacedSheetDoesNotEnableCloseOfTheNextOne() {
        // The old wait ends one or two frames after the tap on the next sheet.
        for (framesBetweenTaps in 1..2) withSheet { caller ->
            caller.pressClose()
            caller.host.sheets.clear()
            caller.background = NativeSheetBackground.SystemMaterial
            advance(framesBetweenTaps)
            val next = caller.newestClose()
            assertTrue(next.enabled)
            press(next)
            assertEquals(2, caller.requests)
            advance(1)
            assertFalse(next.enabled, "One frame after a tap that came $framesBetweenTaps after the first one")
        }
    }

    @Test
    fun closeStaysDisabledForAsLongAsTheCallerGuardsTheSheet() = withSheet { caller ->
        caller.answer = { caller.guarded = true }
        caller.pressClose()
        advance(5)
        assertFalse(caller.close.enabled)
        caller.pressClose()
        assertEquals(1, caller.requests)

        caller.guarded = false
        advance(2)
        assertTrue(caller.close.enabled)
        caller.pressClose()
        assertEquals(2, caller.requests)
    }

    @Test
    fun closeStaysDisabledForAsLongAsTheCallerHoldsTheSheet() = withSheet { caller ->
        caller.answer = { caller.held = true }
        caller.pressClose()
        advance(5)
        assertFalse(caller.close.enabled)
        caller.pressClose()
        assertEquals(1, caller.requests)

        caller.held = false
        advance(2)
        assertTrue(caller.close.enabled)
        caller.pressClose()
        assertEquals(2, caller.requests)
    }

    @Test
    fun aCallerThatClosesTheSheetIsAskedOnce() = withSheet { caller ->
        caller.answer = { caller.open = false }
        caller.pressClose()
        advance(5)
        assertFalse(caller.close.enabled)
        caller.pressClose()
        assertEquals(1, caller.requests)
    }

    @Test
    fun aSheetThatIsNotBuiltYetGetsTheNewestCloseName() = withSheet(attached = false) { caller ->
        assertEquals(0, caller.host.sheets.size)
        caller.title = "Cancel"
        advance(3)
        caller.attach()
        advance(3)
        assertEquals(1, caller.host.sheets.size)
        assertEquals("Cancel", caller.close.accessibilityLabel)
        assertTrue(caller.close.enabled)
        assertEquals(0, caller.requests)
    }

    @Test
    fun aNewCloseNameDoesNotEnableAGuardedClose() = withSheet { caller ->
        caller.guarded = true
        advance(2)
        assertFalse(caller.close.enabled)
        caller.title = "Cancel"
        advance(3)
        assertFalse(caller.close.enabled)
        assertEquals("Cancel", caller.close.accessibilityLabel)
        assertEquals(1, caller.host.sheets.size)

        caller.guarded = false
        advance(2)
        assertTrue(caller.close.enabled)
        assertEquals(0, caller.requests)
    }

    @Test
    fun addingAndRemovingCloseGivesANewSheetWithAndWithoutIt() = withSheet { caller ->
        val first = caller.close
        caller.host.sheets.clear()
        caller.title = null
        advance(3)
        assertNull(first.primaryAction, "The replaced sheet has let go of its Close")
        assertFalse(caller.host.sheets.single() is UINavigationController)

        caller.host.sheets.clear()
        caller.title = "Cancel"
        advance(3)
        assertEquals("Cancel", caller.newestClose().accessibilityLabel)
        assertTrue(caller.newestClose().enabled)
        assertEquals(0, caller.requests)
    }

    @Test
    fun aNewBackgroundOrHostStillGivesANewSheet() = withSheet { caller ->
        val first = caller.close
        caller.host.sheets.clear()
        caller.background = NativeSheetBackground.SystemMaterial
        advance(3)
        assertNull(first.primaryAction, "The replaced sheet has let go of its Close")
        val second = caller.newestClose()
        assertNotNull(second.primaryAction)

        caller.host = RecordingHost()
        caller.attach()
        advance(3)
        assertNull(second.primaryAction, "The replaced sheet has let go of its Close")
        assertNotNull(caller.newestClose().primaryAction)
        assertEquals(0, caller.requests)
    }
}

private fun senderOf(button: UIBarButtonItem): UIButton = UIButton.buttonWithType(UIButtonTypeSystem).apply {
    addAction(assertNotNull(button.primaryAction), forControlEvents = UIControlEventPrimaryActionTriggered)
}
