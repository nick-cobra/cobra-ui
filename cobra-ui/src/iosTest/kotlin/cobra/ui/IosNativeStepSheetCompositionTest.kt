package cobra.ui

import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UINavigationController
import platform.UIKit.UIViewController
import platform.UIKit.navigationItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** The composable mirrors the caller's stack and owns its presentation's lifetime. */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class IosNativeStepSheetCompositionTest {
    private class TestOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private class Caller {
        val steps = mutableStateListOf("lists")
        var composed by mutableStateOf(true)
        var presented by mutableStateOf(true)
        var host by mutableStateOf(UIViewController(nibName = null, bundle = null))
        var dismissals = 0
        var backs = 0
        var honourBack = true
        val driver = HeldStepDriver()
        val owner = TestOwner()
        val navigation get() = driver.presented.last() as UINavigationController
        val titles get() = navigation.viewControllers.map { (it as UIViewController).navigationItem.title }
    }

    @androidx.compose.runtime.Composable
    private fun Content(caller: Caller) {
        if (!caller.composed) return
        val host = caller.host
        IosNativeStepSheet(
            presentationHost = androidx.compose.runtime.remember(host) {
                IosPresentationHost(host, presentedController = { null }, isDismissing = { false }, isAttachedToWindow = { true })
            },
            driver = caller.driver,
            controllerFactory = { _: State<NativePresentationEnvironment>, _: State<@androidx.compose.runtime.Composable (Any) -> Unit> ->
                { _: Any, _: Boolean -> UIViewController(nibName = null, bundle = null) }
            },
            steps = caller.steps,
            onBackRequested = {
                caller.backs++
                if (caller.honourBack) caller.steps.removeLast()
            },
            popGestureEnabled = true,
            stepTitle = { it },
            onDismissRequest = { NativeDismissResult.Accepted },
            dismissButtonTitle = "Close",
            environment = NativePresentationEnvironment(caller.owner, caller.owner) { it() },
            presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Large),
            dismissGuarded = false,
            confirmBeforeDismiss = false,
            onDismissAttempt = {},
            presented = caller.presented,
            onDismissed = { caller.dismissals++ },
            stepContent = {},
        )
    }

    private fun Caller.commitSwipe() {
        val presenter = navigation.delegate as IosStepSheetPresenter
        navigation.popViewControllerAnimated(false)
        presenter.navigationController(navigation, didShowViewController = navigation.viewControllers.last() as UIViewController, animated = true)
    }

    @Test
    fun theCallersStackIsMirroredAndRemovalDismisses() = runComposeUiTest {
        val caller = Caller()
        setContent { Content(caller) }
        waitForIdle()
        assertEquals(1, caller.driver.presented.size)

        runOnIdle { caller.steps.add("items") }
        waitForIdle()
        assertEquals(listOf<String?>("lists", "items"), caller.titles)

        runOnIdle { caller.composed = false }
        waitForIdle()
        assertEquals(1, caller.driver.dismissed.size)
        runOnIdle { caller.driver.completeDismissals() }
        assertEquals(0, caller.dismissals)
    }

    @Test
    fun aReplacedHostRetiresTheOldPresentationAndPresentsAgain() = runComposeUiTest {
        val caller = Caller()
        setContent { Content(caller) }
        waitForIdle()

        runOnIdle { caller.host = UIViewController(nibName = null, bundle = null) }
        waitForIdle()

        assertEquals(1, caller.driver.dismissed.size)
        assertEquals(2, caller.driver.presented.size)
        runOnIdle { caller.driver.completeDismissals() }
        assertEquals(0, caller.dismissals, "a replaced presentation never reports completion")
    }

    @Test
    fun aHonouredSwipeStaysPoppedAndAnUnhonouredOneIsRestored() = runComposeUiTest {
        val caller = Caller()
        caller.steps.add("items")
        setContent { Content(caller) }
        waitForIdle()

        runOnIdle { caller.commitSwipe() }
        waitForIdle()
        assertEquals(listOf<String?>("lists"), caller.titles)
        assertEquals(1, caller.backs)

        runOnIdle { caller.steps.add("items") }
        waitForIdle()
        caller.honourBack = false
        runOnIdle { caller.commitSwipe() }
        waitForIdle()

        assertEquals(listOf<String?>("lists", "items"), caller.titles)
        assertEquals(2, caller.backs)
    }

    /** The caller removes the top of [steps] by itself while the finger is down, and the swipe then completes. */
    private fun removedDuringASwipe(vararg steps: String) = runComposeUiTest {
        val caller = Caller()
        caller.steps.addAll(steps.drop(1))
        setContent { Content(caller) }
        waitForIdle()

        caller.driver.interacting = true
        runOnIdle { caller.steps.removeLast() }
        waitForIdle()
        runOnIdle {
            caller.commitSwipe()
            caller.driver.endInteraction()
        }
        waitForIdle()

        assertEquals(steps.dropLast(1), caller.steps.toList())
        assertEquals(steps.dropLast(1), caller.titles)
        assertEquals(0, caller.backs)
    }

    @Test
    fun aStepRemovedDuringItsSwipeTakesNoOtherWithIt() = removedDuringASwipe("lists", "items", "date")

    @Test
    fun theOnlyPushedStepRemovedDuringItsSwipeLeavesTheRoot() = removedDuringASwipe("lists", "items")

    @Test
    fun presentedFalseDismissesWhileTheCallerStaysComposed() = runComposeUiTest {
        val caller = Caller()
        setContent { Content(caller) }
        waitForIdle()

        runOnIdle { caller.presented = false }
        waitForIdle()
        assertEquals(0, caller.dismissals)
        runOnIdle { caller.driver.completeDismissals() }
        waitForIdle()
        assertEquals(1, caller.dismissals)

        runOnIdle { caller.presented = true }
        waitForIdle()
        assertEquals(2, caller.driver.presented.size)
    }
}
