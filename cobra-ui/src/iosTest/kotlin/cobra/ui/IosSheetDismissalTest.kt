package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosSheetDismissalTest {
    @Test
    fun explicitDismissalUsesANativeBarAndCannotCloseTwiceOrAfterRetirement() {
        val content = mutableListOf<UIViewController>()
        val host = UIViewController(nibName = null, bundle = null)
        var dismissals = 0
        val presenter = IosSheetPresenter(
            host = host,
            onDismissedByUser = { dismissals++ },
            controllerFactory = { UIViewController(nibName = null, bundle = null).also { content += it } },
            dismissButtonTitle = "Close",
            presentationHost = IosPresentationHost(
                root = host, presentedController = { null }, isDismissing = { false }, isAttachedToWindow = { true },
            ),
            presentController = { _, _, onPresented -> onPresented() },
        )
        assertFalse(presenter.present(NativeSheetDetent.Large))
        assertTrue(presenter.present(NativeSheetDetent.Large))
        val navigation = assertNotNull(content.single().navigationController, "Close belongs to the native navigation bar")
        val item = assertNotNull(
            navigation.topViewController?.navigationItem?.leftBarButtonItem,
            "A single-view sheet places Close on the leading edge of its native toolbar",
        )
        assertNull(navigation.topViewController?.navigationItem?.rightBarButtonItem)
        assertNull(item.customView)
        assertEquals("Close", item.accessibilityLabel)
        val action = assertNotNull(item.primaryAction)
        val button = UIButton.buttonWithType(UIButtonTypeSystem)
        button.addAction(action, forControlEvents = UIControlEventPrimaryActionTriggered)
        presenter.setGuarded(true)
        assertFalse(item.enabled)
        button.sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
        assertEquals(0, dismissals, "A retained action cannot bypass the live guard")
        presenter.setGuarded(false)
        assertTrue(item.enabled)
        button.sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
        button.sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
        assertEquals(1, dismissals)
        presenter.dispose()
        assertFalse(presenter.present(NativeSheetDetent.Large))
        assertTrue(presenter.present(NativeSheetDetent.Large))
        button.sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
        assertEquals(1, dismissals, "An old bar action cannot close a replacement sheet")
        presenter.dispose()
    }

    @Test
    fun aSwipeAfterACloseThatTheCallerDidNotAcceptIsReported() {
        val host = UIViewController(nibName = null, bundle = null)
        val presented = mutableListOf<UIViewController>()
        var dismissals = 0
        val presenter = IosSheetPresenter(
            host = host,
            onDismissedByUser = { dismissals++ },
            controllerFactory = { UIViewController(nibName = null, bundle = null) },
            dismissButtonTitle = "Close",
            presentationHost = IosPresentationHost(
                root = host, presentedController = { null }, isDismissing = { false }, isAttachedToWindow = { true },
            ),
            presentController = { _, controller, onPresented -> presented += controller; onPresented() },
        )
        assertFalse(presenter.present(NativeSheetDetent.Large))
        assertTrue(presenter.present(NativeSheetDetent.Large))
        val navigation = presented.single() as UINavigationController
        val action = assertNotNull(navigation.topViewController?.navigationItem?.leftBarButtonItem?.primaryAction)
        UIButton.buttonWithType(UIButtonTypeSystem).apply {
            addAction(action, forControlEvents = UIControlEventPrimaryActionTriggered)
            sendActionsForControlEvents(UIControlEventPrimaryActionTriggered)
        }
        assertEquals(1, dismissals)

        presenter.presentationControllerDidDismiss(UIPresentationController(navigation, host))
        assertEquals(2, dismissals, "Close and the swipe are two actions of the person")
        presenter.dispose()
    }
}
