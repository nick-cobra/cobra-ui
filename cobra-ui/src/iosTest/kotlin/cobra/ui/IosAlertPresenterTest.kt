package cobra.ui

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretObjCPointer
import kotlinx.cinterop.objcPtr
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDestructive
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosAlertPresenterTest {

    @Test
    fun controllerMapsDestructiveAndCancelRolesWithoutAPreferredDestructiveAction() {
        val controller = makeNativeAlertController(
            spec = signOutSpec(),
            onConfirm = {},
            onDismiss = {},
        )

        assertEquals(UIAlertControllerStyleAlert, controller.preferredStyle)
        assertEquals(UIAlertActionStyleDestructive, NativeDialogActionStyle.Destructive.toUiKitStyle())
        assertEquals(UIAlertActionStyleCancel, NativeDialogActionStyle.Cancel.toUiKitStyle())
        assertEquals(2, controller.actions.size)
        assertEquals(listOf(UIAlertActionStyleDestructive, UIAlertActionStyleCancel),
            controller.actions.map { (it as UIAlertAction).style })
        assertNull(controller.preferredAction)
    }

    @Test
    fun controllerCarriesEnabledStateAndAThirdActionIntoUIKit() {
        val handlers = mutableMapOf<String, (UIAlertAction?) -> Unit>()
        var confirms = 0
        var additionalActions = 0
        var dismissals = 0
        val controller = makeNativeAlertController(
            spec = IosNativeAlertSpec(
                title = "Invitation",
                message = "Choose what to do.",
                confirmLabel = "Accept",
                confirmStyle = NativeDialogActionStyle.Default,
                confirmEnabled = false,
                additionalLabel = "Not now",
                additionalStyle = NativeDialogActionStyle.Default,
                additionalEnabled = true,
                dismissLabel = "Cancel",
                dismissStyle = NativeDialogActionStyle.Cancel,
                dismissEnabled = false,
            ),
            onConfirm = { confirms++ },
            onAdditional = { additionalActions++ },
            onDismiss = { dismissals++ },
            actionFactory = { title, style, handler ->
                UIAlertAction.actionWithTitle(title, style, null).also { handlers[title] = handler }
            },
        )

        assertEquals(3, controller.actions.size)
        assertEquals("Choose what to do.", controller.message)
        assertEquals(controller.actions.first(), controller.preferredAction)
        assertFalse((controller.actions[0] as UIAlertAction).enabled)
        assertTrue((controller.actions[1] as UIAlertAction).enabled)
        assertFalse((controller.actions[2] as UIAlertAction).enabled)
        handlers.getValue("Accept")(controller.actions[0] as UIAlertAction)
        handlers.getValue("Not now")(controller.actions[1] as UIAlertAction)
        handlers.getValue("Cancel")(controller.actions[2] as UIAlertAction)
        assertEquals(1, confirms)
        assertEquals(1, additionalActions)
        assertEquals(1, dismissals)
    }

    @Test
    fun actionCompletionReleasesOwnershipAndCallsOnlyItsOwnCallback() {
        val host = UIViewController(nibName = null, bundle = null)
        val built = mutableListOf<UIViewController>()
        var capturedConfirm: (() -> Unit)? = null
        var capturedDismiss: (() -> Unit)? = null
        var confirms = 0
        var dismissals = 0
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                root = host,
                presentedController = { null },
                isDismissing = { false },
                isAttachedToWindow = { true },
            ),
            controllerFactory = { _, onConfirm, _, onDismiss ->
                capturedConfirm = onConfirm
                capturedDismiss = onDismiss
                UIViewController(nibName = null, bundle = null).also { built += it }
            },
            presentController = { _, _, onPresented -> onPresented() },
        )

        assertFalse(presenter.present(signOutSpec(), { confirms++ }, { dismissals++ }))
        assertTrue(presenter.present(signOutSpec(), { confirms++ }, { dismissals++ }))
        capturedConfirm?.invoke()
        capturedConfirm?.invoke()
        assertEquals(1, confirms)
        assertEquals(0, dismissals)

        assertFalse(presenter.present(signOutSpec(), { confirms++ }, { dismissals++ }))
        assertTrue(presenter.present(signOutSpec(), { confirms++ }, { dismissals++ }))
        capturedDismiss?.invoke()
        assertEquals(1, confirms)
        assertEquals(1, dismissals)
        assertEquals(2, built.size, "each completed action must release the owned controller")
    }

    @Test
    fun refusedPresentationReleasesOwnershipAndReturnsFalseForRetry() {
        val host = UIViewController(nibName = null, bundle = null)
        var presentationAttempts = 0
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                root = host,
                presentedController = { null },
                isDismissing = { false },
                isAttachedToWindow = { true },
            ),
            controllerFactory = { _, _, _, _ -> UIViewController(nibName = null, bundle = null) },
            presentController = { _, _, _ -> presentationAttempts++ },
        )

        assertFalse(presenter.present(signOutSpec(), {}, {}))
        repeat(61) {
            assertFalse(presenter.present(signOutSpec(), {}, {}))
        }

        assertEquals(2, presentationAttempts)
    }

    @Test
    fun delayedPresentationKeepsTheOriginalControllerOwnedUntilUIKitAcceptsIt() {
        val host = UIViewController(nibName = null, bundle = null)
        var presentationAttempts = 0
        var confirms = 0
        var capturedConfirm: (() -> Unit)? = null
        var presentationCompletion: (() -> Unit)? = null
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                root = host,
                presentedController = { null },
                isDismissing = { false },
                isAttachedToWindow = { true },
            ),
            controllerFactory = { _, onConfirm, _, _ ->
                capturedConfirm = onConfirm
                UIViewController(nibName = null, bundle = null)
            },
            presentController = { _, _, onPresented ->
                presentationAttempts++
                presentationCompletion = onPresented
            },
        )

        assertFalse(presenter.present(signOutSpec(), { confirms++ }, {}))
        repeat(12) {
            assertFalse(presenter.present(signOutSpec(), { confirms++ }, {}))
        }
        presentationCompletion?.invoke()
        assertTrue(presenter.present(signOutSpec(), { confirms++ }, {}))
        capturedConfirm?.invoke()

        assertEquals(1, presentationAttempts, "a slow UIKit transition must not spawn duplicates")
        assertEquals(1, confirms, "the displayed controller must retain callback ownership")
    }

    @Test
    fun visiblePendingPresentationIsAcceptedForItsOwnOrAncestorController() {
        for (ancestorOwned in listOf(false, true)) {
            val child = UIViewController(nibName = null, bundle = null)
            val owner = if (ancestorOwned) UIViewController(nibName = null, bundle = null) else child
            var visibleController: UIViewController? = null
            var presentationAttempts = 0
            val presenter = IosAlertPresenter(
                host = IosPresentationHost(
                    root = child,
                    presentedController = { if (it === owner) visibleController else null },
                    isAttachedToWindow = { true },
                    parentController = { if (ancestorOwned && it === child) owner else null },
                ),
                controllerFactory = { _, _, _, _ -> UIViewController(nibName = null, bundle = null) },
                presentController = { _, controller, _ ->
                    presentationAttempts++
                    visibleController = controller
                },
            )

            assertFalse(presenter.present(signOutSpec(), {}, {}))
            assertTrue(presenter.present(signOutSpec(), {}, {}), "ancestorOwned=$ancestorOwned")
            assertEquals(1, presentationAttempts, "ancestorOwned=$ancestorOwned")
        }
    }

    @Test
    fun changedSpecReplacesThePresentedControllerWithoutCallingAnAction() {
        val host = UIViewController(nibName = null, bundle = null)
        val builtSpecs = mutableListOf<IosNativeAlertSpec>()
        val actionCallbacks = mutableListOf<() -> Unit>()
        var replacements = 0
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                root = host,
                presentedController = { null },
                isDismissing = { false },
                isAttachedToWindow = { true },
            ),
            controllerFactory = { spec, onConfirm, _, _ ->
                builtSpecs += spec
                actionCallbacks += onConfirm
                UIViewController(nibName = null, bundle = null)
            },
            presentController = { _, _, onPresented -> onPresented() },
            dismissController = { _, onDismissed ->
                replacements++
                onDismissed()
            },
        )
        val updated = signOutSpec().copy(
            message = "Your session expired.",
            confirmLabel = "Continue",
            confirmEnabled = false,
        )

        assertFalse(presenter.present(signOutSpec(), {}, {}))
        assertTrue(presenter.present(signOutSpec(), {}, {}))
        assertFalse(presenter.present(updated, {}, {}))
        assertFalse(presenter.present(updated, {}, {}))
        assertTrue(presenter.present(updated, {}, {}))
        actionCallbacks.first().invoke()

        assertEquals(listOf(signOutSpec(), updated), builtSpecs)
        assertEquals(1, replacements)
    }

    @Test
    fun changedSpecWhilePresentationIsPendingReplacesTheAcceptedController() {
        val host = UIViewController(nibName = null, bundle = null)
        val builtSpecs = mutableListOf<IosNativeAlertSpec>()
        val presentationCompletions = mutableListOf<() -> Unit>()
        var replacements = 0
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                root = host,
                presentedController = { null },
                isDismissing = { false },
                isAttachedToWindow = { true },
            ),
            controllerFactory = { spec, _, _, _ ->
                builtSpecs += spec
                UIViewController(nibName = null, bundle = null)
            },
            presentController = { _, _, onPresented -> presentationCompletions += onPresented },
            dismissController = { _, onDismissed ->
                replacements++
                onDismissed()
            },
        )
        val updated = signOutSpec().copy(title = "Session expired")

        assertFalse(presenter.present(signOutSpec(), {}, {}))
        assertFalse(presenter.present(updated, {}, {}))
        presentationCompletions.single().invoke()
        assertFalse(presenter.present(updated, {}, {}))
        assertFalse(presenter.present(updated, {}, {}))
        presentationCompletions.last().invoke()
        assertTrue(presenter.present(updated, {}, {}))

        assertEquals(listOf(signOutSpec(), updated), builtSpecs)
        assertEquals(1, replacements)
    }

    /**
     * UIKit's getters give Kotlin a new reference to its own controllers each time: equal, but not
     * identical. A controller defined in Kotlin, as in [HeldAlertUIKit], keeps its identity.
     */
    @OptIn(BetaInteropApi::class)
    @Test
    fun aSlowAlertIsRecognisedThroughTheReferenceUIKitReturns() {
        val root = UIViewController(nibName = null, bundle = null)
        val taken = mutableListOf<UIViewController>()
        val recorded = { interpretObjCPointer<UIViewController>(taken.last().objcPtr()) }
        val presenter = IosAlertPresenter(
            host = IosPresentationHost(
                root = root,
                presentedController = { if (it == root && taken.isNotEmpty()) recorded() else null },
                isDismissing = { false },
                isAttachedToWindow = { it == root },
            ),
            presentController = { _, controller, _ -> taken += controller },
        )

        repeat(SLOW_FRAMES) { presenter.present(signOutSpec(), {}, {}) }

        assertNotSame(taken.last(), recorded())
        assertEquals(1, taken.size, "UIKit is still showing the first alert")
        assertTrue(presenter.present(signOutSpec(), {}, {}))
    }

    @Test
    fun aChangedSpecWaitsForTheTakenAlertToFinishShowing() {
        for (attachedWhileShowing in listOf(false, true)) {
            val uiKit = HeldAlertUIKit(attachedWhileShowing)
            val presenter = uiKit.presenter()
            var callbacks = 0
            val present = { title: String ->
                presenter.present(signOutSpec().copy(title = title), { callbacks++ }, { callbacks++ })
            }

            present("First")
            repeat(SLOW_FRAMES) { assertFalse(present("Second")) }
            assertEquals(listOf("present First"), uiKit.events, "attachedWhileShowing=$attachedWhileShowing")
            uiKit.show(uiKit.alerts.single())
            present("Second")
            uiKit.show(uiKit.alerts.last())
            assertTrue(present("Second"))
            uiKit.alerts.first().confirm()

            assertEquals(
                listOf("present First", "shown First", "dismiss First", "present Second", "shown Second"),
                uiKit.events,
                "attachedWhileShowing=$attachedWhileShowing",
            )
            assertEquals(0, callbacks)
        }
    }

    @Test
    fun anAlertRemovedWhileShowingIsDismissedOnceItHasShown() {
        // Removed in the same frame, once accepted, and after its content changed.
        for (updates in listOf(emptyList(), listOf("First"), listOf("First", "Second"))) {
            val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
            val presenter = uiKit.presenter()
            var callbacks = 0
            for (title in listOf("First") + updates) {
                presenter.present(signOutSpec().copy(title = title), { callbacks++ }, { callbacks++ })
            }

            presenter.dispose()
            presenter.dispose()
            assertEquals(listOf("present First"), uiKit.events, "updates=$updates")
            uiKit.show(uiKit.alerts.single())
            uiKit.alerts.single().confirm()

            assertEquals(listOf("present First", "shown First", "dismiss First"), uiKit.events, "updates=$updates")
            assertEquals(0, callbacks, "updates=$updates")
        }
    }

    @Test
    fun anAlertRemovedWhileItsPredecessorLeavesDoesNotDismissItAgain() {
        for (changedWhileShowing in listOf(false, true)) {
            val uiKit = HeldAlertUIKit(attachedWhileShowing = true, holdsDismissals = true)
            val presenter = uiKit.presenter()
            val present = { title: String -> presenter.present(signOutSpec().copy(title = title), {}, {}) }
            present("First")
            if (changedWhileShowing) present("Second")
            uiKit.show(uiKit.alerts.single())
            if (!changedWhileShowing) present("Second")

            presenter.dispose()
            uiKit.finishDismissal()

            assertEquals(
                listOf("present First", "shown First", "dismiss First"),
                uiKit.events,
                "changedWhileShowing=$changedWhileShowing",
            )
        }
    }

    @Test
    fun anotherAlertIsNotPresentedOverOneThatIsWaitingToLeave() {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        val removed = uiKit.presenter()
        removed.present(signOutSpec().copy(title = "First"), {}, {})
        removed.dispose()

        val next = uiKit.presenter()
        repeat(3) { assertFalse(next.present(signOutSpec().copy(title = "Second"), {}, {})) }
        uiKit.show(uiKit.alerts.first())
        next.present(signOutSpec().copy(title = "Second"), {}, {})

        assertEquals(listOf("present First", "shown First", "dismiss First", "present Second"), uiKit.events)
    }

    @Test
    fun anAlertIsNotPresentedFromWithinOneThatIsWaitingToLeave() {
        val uiKit = HeldAlertUIKit(attachedWhileShowing = true)
        uiKit.presenter().apply {
            present(signOutSpec().copy(title = "First"), {}, {})
            dispose()
        }

        val leaving = uiKit.alerts.single()
        for (next in listOf(uiKit.presenter(uiKit.host(caller = leaving)), uiKit.childPresenter(parent = leaving))) {
            assertFalse(next.present(signOutSpec().copy(title = "Second"), {}, {}))
        }
        assertEquals(listOf("present First"), uiKit.events)
    }

    @Test
    fun anAlertThatHasShownIsDismissedAtOnce() {
        val uiKit = HeldAlertUIKit()
        val presenter = uiKit.presenter()
        presenter.present(signOutSpec().copy(title = "First"), {}, {})
        uiKit.show(uiKit.alerts.single())
        assertTrue(presenter.present(signOutSpec().copy(title = "First"), {}, {}))
        presenter.present(signOutSpec().copy(title = "Second"), {}, {})
        assertEquals("dismiss First", uiKit.events.last())

        presenter.present(signOutSpec().copy(title = "Second"), {}, {})
        uiKit.show(uiKit.alerts.last())
        presenter.dispose()
        assertEquals("dismiss Second", uiKit.events.last())
        assertEquals(2, uiKit.events.count { it.startsWith("dismiss") })
    }

    @Test
    fun nativeActionHandlersReachDistinctConfirmAndDismissCallbacks() {
        val handlers = mutableMapOf<String, (UIAlertAction?) -> Unit>()
        var confirms = 0
        var dismissals = 0
        val controller = makeNativeAlertController(
            spec = signOutSpec(),
            onConfirm = { confirms++ },
            onDismiss = { dismissals++ },
            actionFactory = { title, style, handler ->
                UIAlertAction.actionWithTitle(title, style, null).also {
                    handlers[title] = handler
                }
            },
        )

        handlers.getValue("Sign out")(controller.actions[0] as UIAlertAction)
        handlers.getValue("Cancel")(controller.actions[1] as UIAlertAction)

        assertEquals(1, confirms)
        assertEquals(1, dismissals)
    }

    @Test
    fun dismissActionCallbackWinsOverTheGenericDismissRequest() {
        var actionDismissals = 0
        var genericDismissals = 0
        val dismiss = NativeDialogAction(
            label = "Cancel",
            style = NativeDialogActionStyle.Cancel,
            onClick = { actionDismissals++ },
        )

        iosDismissCallback(dismiss, onDismissRequest = { genericDismissals++ })()

        assertEquals(1, actionDismissals)
        assertEquals(0, genericDismissals)
    }

    private fun signOutSpec() = IosNativeAlertSpec(
        title = "Sign out?",
        message = "You'll need to sign in again.",
        confirmLabel = "Sign out",
        confirmStyle = NativeDialogActionStyle.Destructive,
        confirmEnabled = true,
        additionalLabel = null,
        additionalStyle = null,
        additionalEnabled = null,
        dismissLabel = "Cancel",
        dismissStyle = NativeDialogActionStyle.Cancel,
        dismissEnabled = true,
    )
}
