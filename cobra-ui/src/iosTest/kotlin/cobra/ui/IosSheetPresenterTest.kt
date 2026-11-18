package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.modalInPresentation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosSheetPresenterTest {

    private fun presenter(
        host: UIViewController = UIViewController(nibName = null, bundle = null),
        built: MutableList<UIViewController> = mutableListOf(),
        onDismissedByUser: () -> Unit = {},
    ) = IosSheetPresenter(
        host = host,
        onDismissedByUser = onDismissedByUser,
        controllerFactory = {
            UIViewController(nibName = null, bundle = null).also { built += it }
        },
        presentationHost = IosPresentationHost(
            root = host,
            presentedController = { null },
            isDismissing = { false },
            isAttachedToWindow = { true },
        ),
    ) to built

    @Test
    fun presentingBuildsExactlyOneControllerAndReportsAcceptance() {
        val (presenter, built) = presenter()

        assertTrue(presenter.present(NativeSheetDetent.Large), "a free host must accept the sheet")
        assertEquals(1, built.size)
    }

    @Test
    fun presentingAgainWhileOwnedReusesTheControllerInsteadOfBuildingASecond() {
        val (presenter, built) = presenter()
        presenter.present(NativeSheetDetent.Large)

        assertTrue(presenter.present(NativeSheetDetent.Medium), "still presented, so still accepted")
        assertEquals(1, built.size, "a detent change re-applies; it must not present a second sheet")
    }

    @Test
    fun dismissingReleasesOwnershipSoTheNextPresentBuildsAfresh() {
        val (presenter, built) = presenter()
        presenter.present(NativeSheetDetent.Large)

        presenter.dismiss()
        presenter.present(NativeSheetDetent.Large)

        assertEquals(2, built.size, "after a dismissal the presenter must not reuse the old controller")
    }

    @Test
    fun disposeAlsoReleasesOwnership() {
        val (presenter, built) = presenter()
        presenter.present(NativeSheetDetent.Large)

        presenter.dispose()
        presenter.present(NativeSheetDetent.Large)

        assertEquals(2, built.size, "dispose must take the presented controller with it")
    }

    @Test
    fun aGuardSetBeforePresentingReachesTheControllerItBuilds() {
        val (presenter, built) = presenter()

        presenter.setGuarded(true)
        presenter.present(NativeSheetDetent.Large)

        assertEquals(1, built.size)
        assertTrue(built.single().modalInPresentation, "the guard must survive into the new controller")
    }

    @Test
    fun aGuardFlippedWhilePresentedReachesTheLiveController() {
        val (presenter, built) = presenter()
        presenter.present(NativeSheetDetent.Large)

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
        presenter.present(NativeSheetDetent.Large)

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
        presenter.present(NativeSheetDetent.Large)
        assertEquals(2, built.size, "and must release ownership, so a reopen builds a fresh controller")
    }

    @Test
    fun duplicateDisposalAfterUserDismissalDoesNotReportAnotherCallback() {
        var reported = 0
        val host = UIViewController(nibName = null, bundle = null)
        val (presenter, built) = presenter(host = host, onDismissedByUser = { reported++ })
        presenter.present(NativeSheetDetent.Large)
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
        presenter.present(NativeSheetDetent.Large)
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
        presenter.present(NativeSheetDetent.Large)
        val oldCallback = UIPresentationController(built.single(), host)
        presenter.dismiss()
        presenter.present(NativeSheetDetent.Large)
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
        presenter.present(NativeSheetDetent.Large)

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
        presenter.present(NativeSheetDetent.Large)
        val callback = UIPresentationController(built.single(), host)

        presenter.presentationControllerDidDismiss(callback)
        presenter.presentationControllerDidDismiss(callback)

        assertEquals(1, reported)
    }
}
