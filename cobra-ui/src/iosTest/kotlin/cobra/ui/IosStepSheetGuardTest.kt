package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.modalInPresentation
import platform.UIKit.navigationItem
import platform.UIKit.sheetPresentationController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Swipe-down confirmation, the guard and full screen. */
@OptIn(ExperimentalForeignApi::class)
class IosStepSheetGuardTest {
    @Test
    fun withNeitherFlagUIKitMayDismissAndTheFlowReportsItOnce() {
        val sheet = StepSheetFixture()
        sheet.show()

        assertFalse(sheet.navigation.modalInPresentation)
        sheet.systemDidDismiss()

        assertEquals(listOf("request", "dismissed"), sheet.events)
    }

    @Test
    fun confirmBeforeDismissKeepsTheSheetAndReportsEveryAttempt() {
        val sheet = StepSheetFixture(stepState("lists").copy(confirmBeforeDismiss = true))
        sheet.show()

        assertTrue(sheet.navigation.modalInPresentation)
        sheet.systemDidAttemptToDismiss()
        sheet.systemDidAttemptToDismiss()

        assertEquals(listOf("attempt", "attempt"), sheet.events)
        assertTrue(sheet.closeItem.enabled, "confirmation guards the swipe, not Close")
    }

    @Test
    fun theGuardRefusesEveryUserExitSilently() {
        val sheet = StepSheetFixture(stepState("lists", "items").copy(dismissGuarded = true))
        sheet.show()

        assertTrue(sheet.navigation.modalInPresentation)
        assertFalse(sheet.closeItem.enabled)
        assertFalse(assertNotNull(sheet.navigation.interactivePopGestureRecognizer).enabled)
        sheet.systemDidAttemptToDismiss()
        sheet.activate(sheet.closeAction)
        sheet.activate(sheet.backActionOf(sheet.top))
        assertTrue(sheet.escape(), "answered, so it goes no further")

        assertEquals(emptyList(), sheet.events)
        assertEquals(2, sheet.controllers.size)
    }

    @Test
    fun theGuardWinsOverConfirmationAndEitherFlagReachesTheOpenSheet() {
        val sheet = StepSheetFixture()
        sheet.show()

        sheet.change { copy(dismissGuarded = true, confirmBeforeDismiss = true) }
        sheet.systemDidAttemptToDismiss()
        assertEquals(emptyList(), sheet.events)

        sheet.change { copy(dismissGuarded = false) }
        assertTrue(sheet.navigation.modalInPresentation)
        sheet.systemDidAttemptToDismiss()
        assertEquals(listOf("attempt"), sheet.events)

        sheet.change { copy(confirmBeforeDismiss = false) }
        assertFalse(sheet.navigation.modalInPresentation)
        sheet.change { copy(dismissGuarded = true) }
        assertTrue(sheet.navigation.modalInPresentation)
        sheet.change { copy(dismissGuarded = false) }
        assertFalse(sheet.navigation.modalInPresentation)
        assertTrue(sheet.closeItem.enabled)
    }

    @Test
    fun anAttemptAfterAnAcceptedCloseAsksNothingMore() {
        val sheet = StepSheetFixture(stepState("lists").copy(confirmBeforeDismiss = true))
        sheet.show()

        sheet.activate(sheet.closeAction)
        sheet.systemDidAttemptToDismiss()

        assertEquals(listOf("request"), sheet.events)
    }

    @Test
    fun fullScreenHasTheSameRootCloseAndStackWithNoInteractiveDismissal() {
        val sheet = StepSheetFixture(
            stepState("lists").copy(
                presentation = NativeStepPresentation.FullScreen,
                confirmBeforeDismiss = true,
            ),
        )
        sheet.show()
        sheet.answer = NativeDismissResult.Refused

        assertEquals(UIModalPresentationOverFullScreen, sheet.navigation.modalPresentationStyle)
        assertNull(sheet.navigation.sheetPresentationController)
        sheet.systemDidAttemptToDismiss()
        sheet.activate(sheet.closeAction)
        sheet.steps("lists", "items")
        assertNull(sheet.top.navigationItem.leftBarButtonItem)
        sheet.activate(sheet.backActionOf(sheet.top))

        assertEquals(listOf("request", "back"), sheet.events)
    }

    @Test
    fun liveDismissGuardVetoesSwipeAtAdmissionWithoutRecomposition() {
        val sheet = StepSheetFixture()
        sheet.show()

        assertTrue(sheet.presenter.presentationControllerShouldDismiss(
            platform.UIKit.UIPresentationController(sheet.navigation, sheet.host),
        ))

        sheet.liveGuard = true
        assertFalse(sheet.presenter.presentationControllerShouldDismiss(
            platform.UIKit.UIPresentationController(sheet.navigation, sheet.host),
        ))
        sheet.systemDidAttemptToDismiss()
        sheet.activate(sheet.closeAction)
        assertEquals(emptyList(), sheet.events)

        sheet.liveGuard = false
        assertTrue(sheet.presenter.presentationControllerShouldDismiss(
            platform.UIKit.UIPresentationController(sheet.navigation, sheet.host),
        ))
    }
}
