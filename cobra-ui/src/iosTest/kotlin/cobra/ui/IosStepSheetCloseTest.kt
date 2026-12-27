package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UISheetPresentationControllerDetentIdentifierLarge
import platform.UIKit.UISheetPresentationControllerDetentIdentifierMedium
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.accessibilityLabel
import platform.UIKit.navigationItem
import platform.UIKit.sheetPresentationController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Root close and refusal re-arm. */
@OptIn(ExperimentalForeignApi::class)
class IosStepSheetCloseTest {
    @Test
    fun aOneStepSheetHasALeadingSystemCloseAnEmptyTitleAndAGrabber() {
        val sheet = StepSheetFixture()
        sheet.show()

        assertEquals(1, sheet.controllers.size)
        assertEquals("Close", sheet.closeItem.accessibilityLabel)
        assertNull(sheet.closeItem.customView)
        assertTrue(sheet.closeItem.enabled)
        assertNull(sheet.root.navigationItem.rightBarButtonItem)
        assertNull(sheet.root.navigationItem.title)
        assertNotEquals(UIModalPresentationOverFullScreen, sheet.navigation.modalPresentationStyle)
        val presentation = assertNotNull(sheet.navigation.sheetPresentationController)
        assertTrue(presentation.prefersGrabberVisible)
        assertEquals(
            listOf(UISheetPresentationControllerDetentIdentifierLarge),
            presentation.detents.map { (it as UISheetPresentationControllerDetent).identifier },
        )
    }

    @Test
    fun aDetentChangeReachesTheOpenSheetWithoutASecondPresentation() {
        val sheet = StepSheetFixture()
        sheet.show()

        sheet.change { copy(presentation = NativeStepPresentation.Sheet(NativeSheetDetent.Medium)) }

        assertEquals(1, sheet.driver.presented.size)
        assertEquals(
            listOf(UISheetPresentationControllerDetentIdentifierMedium),
            assertNotNull(sheet.navigation.sheetPresentationController).detents
                .map { (it as UISheetPresentationControllerDetent).identifier },
        )
    }

    @Test
    fun activatingCloseAsksOnceAndAnAcceptedAnswerLatches() {
        val sheet = StepSheetFixture()
        sheet.show()

        sheet.activate(sheet.closeAction)
        sheet.activate(sheet.closeAction)

        assertEquals(listOf("request"), sheet.events)
        assertFalse(sheet.closeItem.enabled)
    }

    @Test
    fun refusalReArmsCloseEveryTimeUntilTheCallerAccepts() {
        val sheet = StepSheetFixture()
        sheet.show()
        sheet.answer = NativeDismissResult.Refused

        sheet.activate(sheet.closeAction)
        assertTrue(sheet.closeItem.enabled, "a declined Close must not stay disabled")
        sheet.activate(sheet.closeAction)
        assertTrue(sheet.closeItem.enabled)
        sheet.answer = NativeDismissResult.Accepted
        sheet.activate(sheet.closeAction)

        assertEquals(3, sheet.count("request"))
        assertFalse(sheet.closeItem.enabled)
        sheet.change { copy(dismissGuarded = true) }
        sheet.change { copy(dismissGuarded = false) }
        assertFalse(sheet.closeItem.enabled, "an accepted Close stays disabled until the presentation ends")
    }

    @Test
    fun theGuardKeepsCloseDisabledAndRemovingItEnablesClose() {
        val sheet = StepSheetFixture(stepState("lists").copy(dismissGuarded = true))
        sheet.show()
        sheet.answer = NativeDismissResult.Refused

        assertFalse(sheet.closeItem.enabled)
        sheet.activate(sheet.closeAction)
        assertEquals(0, sheet.count("request"))

        sheet.change { copy(dismissGuarded = false) }
        assertTrue(sheet.closeItem.enabled)
        sheet.activate(sheet.closeAction)
        assertEquals(1, sheet.count("request"))
    }

    @Test
    fun aNullCloseTitleLeavesNoLeftItemAndAProgrammaticDismissalStillCompletesOnce() {
        val sheet = StepSheetFixture(stepState("lists").copy(dismissButtonTitle = null))
        sheet.show()

        assertNull(sheet.root.navigationItem.leftBarButtonItem)
        sheet.change { copy(presented = false) }
        val completions = sheet.driver.completeDismissals()
        completions.forEach { it() }

        assertEquals(listOf("dismissed"), sheet.events)
    }

    @Test
    fun aNullCloseTitleStillReportsASwipeDismissalOnce() {
        val sheet = StepSheetFixture(stepState("lists").copy(dismissButtonTitle = null))
        sheet.show()
        val navigation = sheet.navigation

        sheet.systemDidDismiss(navigation)
        sheet.systemDidDismiss(navigation)

        assertEquals(listOf("request", "dismissed"), sheet.events)
    }

    @Test
    fun aChangedCloseNameReachesTheOpenSheet() {
        val sheet = StepSheetFixture()
        sheet.show()

        sheet.change { copy(dismissButtonTitle = "Fermer") }
        assertEquals("Fermer", sheet.closeItem.accessibilityLabel)
        sheet.change { copy(dismissButtonTitle = null) }
        assertNull(sheet.root.navigationItem.leftBarButtonItem)
    }
}
