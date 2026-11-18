package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import cobra.navigation.NavigationOutcome
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class GalleryJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun anOldEditorActionCannotBorrowTheReplacementHostsMountIdentity() {
        val tasks = PackagingTaskState()
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks, outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Live draft")
        val oldSave = compose.onNode(SemanticsMatcher.keyIsDefined(SampleEditorSaveAction))
            .fetchSemanticsNode().config[SampleEditorSaveAction]
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Live draft").assertIsDisplayed()
        compose.runOnIdle { oldSave() }
        compose.runOnIdle {
            assertEquals("Sketch onboarding", tasks.title("task-a"))
            assertEquals(2, outcomes.count { it is NavigationOutcome.Committed })
        }
        compose.onNodeWithText("Unsaved changes").assertIsDisplayed()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Live draft").assertIsDisplayed()
        compose.runOnIdle { assertEquals("Live draft", tasks.title("task-a")) }
    }

    @Test fun confirmedRemovalRetiresTheRemovedTasksParkedEditorAndReturnsToTheList() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Review example screens").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Parked second draft")
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Native menu").performScrollTo().performClick()
        compose.onNodeWithText("Remove second task").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Your tasks").assertIsDisplayed()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.onNodeWithText("Parked second draft").assertDoesNotExist()
        compose.onNodeWithText("Review example screens").assertDoesNotExist()
    }

    @Test fun confirmationCompletesTheEditedTaskOnlyAfterConfirmAndReturnsThatStateToTasks() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Current title")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Show confirmation").performClick()
        compose.onNodeWithText("Current title will be marked complete in this local example.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Current title").assertTextContains("Open")
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Show confirmation").performClick()
        compose.onNodeWithText("Complete").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Current title").assertTextContains("Completed")
        compose.onNodeWithText("Review example screens").assertTextContains("Open")
    }

    @Test fun nativeBackAtTheTasksRootReturnsToGalleryAndTheNextTaskStillOpens() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Gallery").assertIsSelected()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").assertIsDisplayed()
    }

    @Test fun menuRemovalUsesTheEditedTaskAndUpdatesTheSameRetainedList() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Review example screens").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Independent second")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Native menu").performScrollTo().performClick()
        compose.onNodeWithText("Remove second task").performClick()
        compose.onNodeWithText("Independent second will be removed from this local example.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Independent second").assertIsDisplayed()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Native menu").performScrollTo().performClick()
        compose.onNodeWithText("Remove second task").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Independent second").assertDoesNotExist()
        compose.onNodeWithText("Review example screens").assertDoesNotExist()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
    }

    @Test fun appearanceUpdatesTheRetainedEditorSurfaceWithoutResettingItsDraft() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Gallery appearance: System").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Appearance draft")
        val light = compose.onNodeWithTag("task-content").captureToImage().toPixelMap()[3, 3].luminance()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Gallery appearance: Light").performClick()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Appearance draft").assertIsDisplayed()
        val dark = compose.onNodeWithTag("task-content").captureToImage().toPixelMap()[3, 3].luminance()
        assertTrue(light > dark + 0.3f, "The actual editor surface must follow the caller's dark selection")
    }

    @Test fun switchingTabsRemountsTheSameEditorWithoutLosingItsDraftOrInventingAPop() {
        val tasks = PackagingTaskState()
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks, outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Review example screens").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Retained second draft")
        val editor = (outcomes.last() as NavigationOutcome.Committed).visibleEntry
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Retained second draft").assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, outcomes.count { it is NavigationOutcome.Committed }) }
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Retained second draft").assertIsDisplayed()
        compose.runOnIdle {
            val returned = outcomes.last() as NavigationOutcome.Committed
            assertEquals(editor.entryId, returned.request.source.entryId)
            assertEquals(editor.host.contextId, returned.request.source.host.contextId)
            assertNotEquals(editor.host.mountId, returned.request.source.host.mountId)
            assertEquals("Sketch onboarding", tasks.title("task-a"))
            assertEquals("Retained second draft", tasks.title("task-b"))
        }
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Retained second draft").assertIsDisplayed()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
    }

    @Test fun galleryTasksSaveReturnsTheCommittedValueToItsExactRetainedRoot() {
        val tasks = PackagingTaskState()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks))
        }
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Independent consumer")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Independent consumer").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Independent consumer").assertIsDisplayed()
        compose.onNodeWithText("Review example screens").assertIsDisplayed()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Independent consumer").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("Independent consumer", tasks.title("task-a"))
            assertEquals("Review example screens", tasks.title("task-b"))
        }
    }
}
