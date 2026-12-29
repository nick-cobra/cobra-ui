package cobra.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import platform.UIKit.UIAlertController
import platform.UIKit.UINavigationController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A sheet asked for while an alert or step sheet that has lost its caller is still being shown. */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class SheetBehindSlowAlertTest {
    private class TestOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private val environment = TestOwner().let { NativePresentationEnvironment(it, it) { body -> body() } }

    /** Takes what it is asked to present, but shows nothing until [show]. */
    private class SlowHost : UIViewController(nibName = null, bundle = null) {
        val requests = mutableListOf<UIViewController>()
        private var taken: UIViewController? = null
        private var completion: (() -> Unit)? = null

        override fun presentedViewController(): UIViewController? = taken

        override fun presentViewController(
            viewControllerToPresent: UIViewController,
            animated: Boolean,
            completion: (() -> Unit)?,
        ) {
            requests += viewControllerToPresent
            taken = viewControllerToPresent
            this.completion = completion
        }

        fun show() {
            completion?.invoke()
            taken = null
        }

        fun finishShowing() {
            val callback = completion
            completion = null
            callback?.invoke()
        }
    }

    private fun ComposeUiTest.advance(frames: Int) = repeat(frames) { mainClock.advanceTimeByFrame() }

    @Test
    fun aSheetOutlastsTheAlert() = runComposeUiTest {
        val host = SlowHost()
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = host
        window.hidden = false
        var showsSheet by mutableStateOf(false)
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalUIViewController provides host) {
                if (showsSheet) {
                    NativeSheet({ received += "sheet dismissed" }, environment) {}
                } else {
                    NativeAlertDialog("First", null, NativeDialogAction("OK") {}, onDismissRequest = {})
                }
            }
        }
        advance(1)
        showsSheet = true
        advance(SLOW_FRAMES)
        assertEquals(emptyList(), received, "A sheet that is waiting its turn is not a dismissed one")
        assertEquals(listOf(true), host.requests.map { it is UIAlertController })

        host.show()
        advance(3)
        assertEquals(listOf(true, false), host.requests.map { it is UIAlertController })
        assertEquals(emptyList(), received)
        window.hidden = true
    }

    @Test
    fun aSheetOutlastsAClosedStepSheetThatIsStillArriving() = runComposeUiTest {
        val host = SlowHost()
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = host
        window.hidden = false
        var showsSheet by mutableStateOf(false)
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalUIViewController provides host) {
                NativeStepSheet(
                    steps = listOf("lists"),
                    onBackRequested = {},
                    onDismissRequest = { received += "request"; NativeDismissResult.Refused },
                    dismissButtonTitle = null,
                    environment = environment,
                    presented = !showsSheet,
                    onDismissed = { received += "steps dismissed" },
                ) {}
                if (showsSheet) NativeSheet({ received += "sheet dismissed" }, environment) {}
            }
        }
        advance(3)
        assertEquals(listOf(true), host.requests.map { it is UINavigationController })
        showsSheet = true
        advance(SLOW_FRAMES)
        assertEquals(emptyList(), received, "A sheet that is waiting its turn is not a dismissed one")
        assertEquals(listOf(true), host.requests.map { it is UINavigationController })

        host.show()
        advance(3)
        assertEquals(listOf(true, false), host.requests.map { it is UINavigationController })
        val waitingSheet = host.requests.last()
        host.finishShowing()
        advance(SLOW_FRAMES)
        assertFalse(leavingControllers.containsObject(waitingSheet))
        assertTrue(detachments.none { waitingSheet in it.leaving })
        assertSame(waitingSheet, host.presentedViewController())
        assertEquals(listOf(true, false), host.requests.map { it is UINavigationController })
        assertEquals(listOf("steps dismissed"), received)
        window.hidden = true
    }

    @Test
    fun aStepSheetThatChangesWhileItArrivesKeepsItsPlace() = runComposeUiTest {
        val host = SlowHost()
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = host
        window.hidden = false
        var hasChanged by mutableStateOf(false)
        var showsSheet by mutableStateOf(false)
        val received = mutableListOf<String>()
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalUIViewController provides host) {
                NativeStepSheet(
                    steps = listOf("lists"),
                    onBackRequested = {},
                    onDismissRequest = { received += "request"; NativeDismissResult.Refused },
                    dismissButtonTitle = null,
                    environment = environment,
                    presentation = if (hasChanged) {
                        NativeStepPresentation.FullScreen
                    } else {
                        NativeStepPresentation.Sheet(NativeSheetDetent.Large)
                    },
                    onDismissed = { received += "steps dismissed" },
                ) {}
                if (showsSheet) NativeSheet({ received += "sheet dismissed" }, environment) {}
            }
        }
        advance(3)
        hasChanged = true
        advance(3)
        showsSheet = true
        advance(SLOW_FRAMES)
        assertEquals(listOf(true), host.requests.map { it is UINavigationController })

        host.show()
        advance(3)
        host.show()
        advance(3)
        assertEquals(listOf(true, true, false), host.requests.map { it is UINavigationController })
        assertEquals(emptyList(), received)
        window.hidden = true
    }

    private class StepFlow {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        val driver = HeldStepDriver()
        val received = mutableListOf<String>()
        var presented by mutableStateOf(true)
    }

    private fun ComposeUiTest.requestStepSheetBehindAnAlert() = StepFlow().also { flow ->
        flow.uiKit.presenter().apply {
            present(
                IosNativeAlertSpec(
                    "First", null, "OK", NativeDialogActionStyle.Default, true, null, null, null, null, null, null,
                ),
                {},
                {},
            )
            dispose()
        }
        mainClock.autoAdvance = false
        setContent {
            IosNativeStepSheet(
                presentationHost = remember { flow.uiKit.host() },
                driver = flow.driver,
                controllerFactory = { _, _ -> { _, _ -> UIViewController(nibName = null, bundle = null) } },
                steps = listOf("lists"),
                onBackRequested = {},
                popGestureEnabled = true,
                stepTitle = { it },
                onDismissRequest = { flow.received += "request"; NativeDismissResult.Accepted },
                dismissButtonTitle = "Close",
                environment = environment,
                presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large),
                dismissGuarded = false,
                confirmBeforeDismiss = false,
                onDismissAttempt = {},
                presented = flow.presented,
                onDismissed = { flow.received += "dismissed" },
                stepContent = {},
            )
        }
    }

    @Test
    fun aStepSheetOutlastsTheAlert() = runComposeUiTest {
        val flow = requestStepSheetBehindAnAlert()
        advance(SLOW_FRAMES)
        assertEquals(emptyList(), flow.received, "A step sheet that is waiting its turn is not a dismissed one")
        assertEquals(0, flow.driver.presented.size)

        flow.uiKit.show(flow.uiKit.alerts.single())
        advance(3)
        assertEquals(1, flow.driver.presented.size)
        assertEquals(emptyList(), flow.received)
    }

    @Test
    fun aStepSheetWithdrawnWhileItWaitsEndsAtOnce() = runComposeUiTest {
        val flow = requestStepSheetBehindAnAlert()
        advance(3)
        flow.presented = false
        advance(3)
        assertEquals(listOf("dismissed"), flow.received, "The caller does not wait for somebody else's alert")

        flow.uiKit.show(flow.uiKit.alerts.single())
        advance(SLOW_FRAMES)
        assertEquals(0, flow.driver.presented.size)
        assertEquals(listOf("dismissed"), flow.received)
    }
}
