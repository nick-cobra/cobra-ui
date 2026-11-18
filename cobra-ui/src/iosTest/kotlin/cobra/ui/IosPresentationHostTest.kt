package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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

    private fun controller() = UIViewController(nibName = null, bundle = null)
}
