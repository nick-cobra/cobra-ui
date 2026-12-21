package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.test.runTest
import platform.UIKit.UIColor
import platform.UIKit.UIPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.modalInPresentation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosSheetPresenterTest {

    private fun presenter(
        host: UIViewController = UIViewController(nibName = null, bundle = null),
        built: MutableList<UIViewController> = mutableListOf(),
        transparent: Boolean = false,
        useLegacyMaterial: Boolean = false,
        onDismissedByUser: () -> Unit = {},
        presentController: (UIViewController, UIViewController, () -> Unit) -> Unit = { _, _, onPresented -> onPresented() },
    ) = IosSheetPresenter(
        host = host,
        onDismissedByUser = onDismissedByUser,
        controllerFactory = {
            UIViewController(nibName = null, bundle = null).also { built += it }
        },
        transparent = transparent,
        presentationHost = IosPresentationHost(
            root = host,
            presentedController = { null },
            isDismissing = { false },
            isAttachedToWindow = { true },
        ),
        presentController = presentController,
        useLegacyMaterial = { useLegacyMaterial },
    ) to built

    private fun IosSheetPresenter.presentAndConfirm(detent: NativeSheetDetent): Boolean {
        assertFalse(present(detent), "async UIKit acceptance is observed on a following frame")
        return present(detent)
    }

    @Test
    fun presentingBuildsExactlyOneControllerAndReportsAcceptanceOnlyAfterConfirmation() {
        val (presenter, built) = presenter()

        assertTrue(presenter.presentAndConfirm(NativeSheetDetent.Large), "a free host must accept the sheet")
        assertEquals(1, built.size)
    }

    @Test
    fun refusedFirstPresentationRetriesAndReportsSuccessOnceAccepted() {
        val built = mutableListOf<UIViewController>()
        val (presenter, _) = presenter(
            built = built,
            presentController = { _, _, onPresented ->
                if (built.size >= 2) onPresented()
            },
        )

        assertFalse(presenter.present(NativeSheetDetent.Large))
        repeat(61) {
            assertFalse(presenter.present(NativeSheetDetent.Large))
        }
        assertEquals(2, built.size, "a declined presentation must expire its grace window and retry")
        assertTrue(presenter.present(NativeSheetDetent.Large))
    }

    @Test
    fun systemMaterialClearsBackgroundWithoutChangingDefaultOpaqueSheet() {
        val (transparentPresenter, transparentBuilt) = presenter(transparent = true, useLegacyMaterial = false)
        assertTrue(transparentPresenter.presentAndConfirm(NativeSheetDetent.Large))
        assertEquals(UIColor.clearColor, transparentBuilt.single().view.backgroundColor)
        assertFalse(transparentBuilt.single().view.opaque)
        assertEquals(0, transparentBuilt.single().view.subviews.size)

        val (legacyPresenter, legacyBuilt) = presenter(transparent = true, useLegacyMaterial = true)
        assertTrue(legacyPresenter.presentAndConfirm(NativeSheetDetent.Large))
        assertEquals(UIColor.clearColor, legacyBuilt.single().view.backgroundColor)
        assertEquals(1, legacyBuilt.single().view.subviews.size)
    }

    /** UIKit records a presentation it takes at once; its view and completion follow later. */
    private class SlowUIKit {
        val host = UIViewController(nibName = null, bundle = null)
        val built = mutableListOf<UIViewController>()
        var hostReady = true
        var onScreen = false
        var dismissals = 0
        private var taken: UIViewController? = null
        private var completion: (() -> Unit)? = null

        val presenter = IosSheetPresenter(
            host = host,
            onDismissedByUser = { dismissals++ },
            controllerFactory = { UIViewController(nibName = null, bundle = null).also { built += it } },
            presentationHost = IosPresentationHost(
                root = host,
                presentedController = { if (it === host) taken else null },
                isDismissing = { false },
                isAttachedToWindow = { if (it === host) hostReady else onScreen },
            ),
            presentController = { _, controller, onPresented -> taken = controller; completion = onPresented },
        )

        fun confirm() {
            onScreen = true
            completion?.invoke()
        }
    }

    @Test
    fun aSlowSheetThatUIKitTookIsNeitherRepeatedNorLost() {
        val uiKit = SlowUIKit()
        repeat(SLOW_FRAMES) { uiKit.presenter.present(NativeSheetDetent.Large) }
        uiKit.confirm()

        assertTrue(uiKit.presenter.present(NativeSheetDetent.Large))
        assertEquals(1, uiKit.built.size)
        uiKit.presenter.setGuarded(true)
        assertTrue(uiKit.built.single().modalInPresentation, "the presenter still owns the sheet on screen")
    }

    @Test
    fun aSheetTakenOnTheLastAllowedFrameIsNotReportedAsGivenUp() = runTest {
        val uiKit = SlowUIKit().apply { hostReady = false }
        var frames = 0
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 10),
            present = { uiKit.presenter.present(NativeSheetDetent.Large) },
            awaitFrame = { if (++frames == 10) uiKit.hostReady = true },
            onGaveUp = uiKit.presenter::presentationGaveUp,
        )

        assertEquals(1, uiKit.built.size)
        assertEquals(0, uiKit.dismissals)
    }

    @Test
    fun aSheetConfirmedDuringTheLastAttemptIsKept() = runTest {
        val built = mutableListOf<UIViewController>()
        var dismissals = 0
        // The host never records the controller, so the completion is the only sign of acceptance.
        val (presenter, _) = presenter(
            built = built,
            onDismissedByUser = { dismissals++ },
            presentController = { _, _, onPresented -> onPresented() },
        )
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 0),
            present = { presenter.present(NativeSheetDetent.Large) },
            awaitFrame = {},
            onGaveUp = presenter::presentationGaveUp,
        )

        assertEquals(0, dismissals)
        presenter.setGuarded(true)
        assertTrue(built.single().modalInPresentation, "the presenter still owns the sheet")
    }

    @Test
    fun aSheetUIKitKeepsRefusingIsRetriedAndThenReportedOnce() = runTest {
        val built = mutableListOf<UIViewController>()
        var dismissals = 0
        val (presenter, _) = presenter(
            built = built,
            onDismissedByUser = { dismissals++ },
            presentController = { _, _, _ -> },
        )
        presentWithRetry(
            driver = SheetPresentationDriver(retryBudget = 120),
            present = { presenter.present(NativeSheetDetent.Large) },
            awaitFrame = {},
            onGaveUp = presenter::presentationGaveUp,
        )

        assertEquals(2, built.size, "a refused sheet is asked for again")
        assertEquals(1, dismissals)
    }

    @Test
    fun presentingAgainWhileOwnedReusesTheControllerInsteadOfBuildingASecond() {
        val (presenter, built) = presenter()
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        assertTrue(presenter.present(NativeSheetDetent.Medium), "still presented, so still accepted")
        assertEquals(1, built.size, "a detent change re-applies; it must not present a second sheet")
    }

    @Test
    fun dismissingReleasesOwnershipSoTheNextPresentBuildsAfresh() {
        val (presenter, built) = presenter()
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        presenter.dismiss()
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        assertEquals(2, built.size, "after a dismissal the presenter must not reuse the old controller")
    }

    @Test
    fun disposeAlsoReleasesOwnership() {
        val (presenter, built) = presenter()
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        presenter.dispose()
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        assertEquals(2, built.size, "dispose must take the presented controller with it")
    }

    @Test
    fun aGuardSetBeforePresentingReachesTheControllerItBuilds() {
        val (presenter, built) = presenter()

        presenter.setGuarded(true)
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        assertEquals(1, built.size)
        assertTrue(built.single().modalInPresentation, "the guard must survive into the new controller")
    }

    @Test
    fun aGuardFlippedWhilePresentedReachesTheLiveController() {
        val (presenter, built) = presenter()
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        presenter.setGuarded(true)
        assertTrue(built.single().modalInPresentation, "raising the guard must reach the live sheet")

        presenter.setGuarded(false)
        assertTrue(!built.single().modalInPresentation, "and releasing it must too")
    }

    @Test
    fun anInteractiveDismissalIsReportedBackAndReleasesOwnership() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        // The one path Compose never sees: UIKit tells the delegate the sheet went away. The
        // controller is built here rather than read off the sheet, because `presentationController`
        // is nil until UIKit has actually presented it and this test deliberately needs no window.
        presenter.presentationControllerDidDismiss(
            UIPresentationController(
                presentedViewController = built.single(),
                presentingViewController = host,
            ),
        )

        assertEquals(1, reported, "an interactive dismissal must reach the caller exactly once")
        presenter.presentAndConfirm(NativeSheetDetent.Large)
        assertEquals(2, built.size, "and must release ownership, so a reopen builds a fresh controller")
    }

    @Test
    fun duplicateDisposalAfterUserDismissalDoesNotReportAnotherCallback() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.presentAndConfirm(NativeSheetDetent.Large)
        presenter.presentationControllerDidDismiss(
            UIPresentationController(presentedViewController = built.single(), presentingViewController = host),
        )
        presenter.dispose()
        presenter.dispose()
        assertEquals(1, reported)
    }

    @Test
    fun dismissalAfterDisposalDoesNotNotifyTheRetiredCaller() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.presentAndConfirm(NativeSheetDetent.Large)
        val callback = UIPresentationController(built.single(), host)

        presenter.dispose()
        presenter.presentationControllerDidDismiss(callback)

        assertEquals(0, reported)
    }

    @Test
    fun anOldDismissalCannotReleaseOrNotifyForTheReplacementSheet() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.presentAndConfirm(NativeSheetDetent.Large)
        val oldCallback = UIPresentationController(built.single(), host)
        presenter.dismiss()
        presenter.presentAndConfirm(NativeSheetDetent.Large)
        val replacement = built.last()

        presenter.presentationControllerDidDismiss(oldCallback)
        presenter.present(NativeSheetDetent.Medium)

        assertEquals(2, built.size, "a stale callback must retain the replacement controller")
        assertSame(replacement, built.last())
        assertEquals(0, reported)
        presenter.presentationControllerDidDismiss(UIPresentationController(replacement, host))
        assertEquals(1, reported, "the replacement must still report its own dismissal")
    }

    @Test
    fun anUnrelatedPresentationDoesNotConsumeTheCurrentSheetsDismissal() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.presentAndConfirm(NativeSheetDetent.Large)

        presenter.presentationControllerDidDismiss(
            UIPresentationController(UIViewController(nibName = null, bundle = null), host),
        )

        assertEquals(0, reported)
        presenter.present(NativeSheetDetent.Medium)
        assertEquals(1, built.size)
        presenter.presentationControllerDidDismiss(UIPresentationController(built.single(), host))
        assertEquals(1, reported)
    }

    @Test
    fun aRepeatedInteractiveDismissalNotifiesItsCallerOnce() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.presentAndConfirm(NativeSheetDetent.Large)
        val callback = UIPresentationController(built.single(), host)

        presenter.presentationControllerDidDismiss(callback)
        presenter.presentationControllerDidDismiss(callback)

        assertEquals(1, reported)
    }
}
