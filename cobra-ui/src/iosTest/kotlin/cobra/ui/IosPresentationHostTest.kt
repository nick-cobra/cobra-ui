package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosPresentationHostTest {

    @Test
    fun topMostWalksThePresentedControllerChain() {
        val root = controller()
        val middle = controller()
        val leaf = controller()
        val presented = mapOf(root to middle, middle to leaf)

        val host = IosPresentationHost(
            root = root,
            presentedController = { presented[it] },
            isDismissing = { false },
            isAttachedToWindow = { true },
        )

        assertEquals(leaf, host.topMostPresentableController())
    }

    @Test
    fun aDismissingControllerMakesTheChainTemporarilyUnavailable() {
        val root = controller()
        val leaf = controller()

        val host = IosPresentationHost(
            root = root,
            presentedController = { if (it === root) leaf else null },
            isDismissing = { it === leaf },
            isAttachedToWindow = { true },
        )

        assertNull(host.topMostPresentableController())
    }

    @Test
    fun aDetachedRootIsNotAValidUIKitPresentationTarget() {
        val root = controller()
        val host = IosPresentationHost(
            root = root,
            presentedController = { null },
            isDismissing = { false },
            isAttachedToWindow = { false },
        )

        assertNull(host.topMostPresentableController())
    }

    @Test
    fun aTakenControllerIsRecognisedThroughTheReferenceUIKitReturns() {
        val root = controller()
        val taken = controller()
        assertNotSame(taken, asUIKitReturnsIt(taken))
        val host = IosPresentationHost(
            root = root,
            presentedController = { if (it === root) asUIKitReturnsIt(taken) else null },
        )

        assertTrue(host.hasTaken(taken))
        assertFalse(host.hasTaken(controller()))
    }

    private fun controller() = UIViewController(nibName = null, bundle = null)
}
