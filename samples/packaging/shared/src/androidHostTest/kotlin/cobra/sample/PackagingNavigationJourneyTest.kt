package cobra.sample

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import cobra.navigation.NavigationOutcome
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class PackagingNavigationJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun actualEditorSaveUpdatesItsExactTaskAndReturnsThroughTheRetainedDetailToTheOriginalList() {
        val tasks = PackagingTaskState()
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks, outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("  Reviewed onboarding  ")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Reviewed onboarding").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Reviewed onboarding").assertIsDisplayed()
        compose.onNodeWithText("Review example screens").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("Reviewed onboarding", tasks.title("task-a"))
            assertEquals("Review example screens", tasks.title("task-b"))
            assertEquals(4, outcomes.count { it is NavigationOutcome.Committed })
            assertEquals(4, outcomes.count { it is NavigationOutcome.Accepted })
        }
    }

    @Test fun refusedSaveRetainsTheSameCleanEditorUntilTheCallerReleasesItsGuard() {
        val tasks = PackagingTaskState()
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks, outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Retained guarded title")
        compose.onNodeWithText("Prevent exit").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("No changes").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Edit task").assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, outcomes.count { it is NavigationOutcome.Committed }) }
        compose.onNodeWithText("Prevent exit").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Retained guarded title").assertIsDisplayed()
        compose.runOnIdle { assertEquals(3, outcomes.count { it is NavigationOutcome.Committed }) }
    }

    @Test fun blankTitleDisablesTheActualEditorToolbarSave() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("  ")
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test fun dirtyCancelCanKeepItsDraftThenDiscardToTheExactUnchangedTask() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Uncommitted title")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Save changes?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithText("Uncommitted title").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.onNodeWithText("Review example screens").assertIsDisplayed()
    }

    @Test fun completedBackConsumesInnerOptionsAndRefusesAHeldExitBeforeReturningNormally() {
        val tasks = PackagingTaskState()
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks, outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Draft behind inner options")
        compose.onNodeWithText("Open inner options").performClick()
        compose.onNodeWithText("Inner options open").assertIsDisplayed()
        // The real host's exact entries: the list root, the detail it pushed and the editor the detail pushed.
        val (root, detail, editor) = compose.runOnIdle {
            val pushes = outcomes.filterIsInstance<NavigationOutcome.Committed>()
            assertEquals(2, pushes.size)
            val (detailPush, editorPush) = pushes
            assertEquals(detailPush.visibleEntry, editorPush.request.source, "the editor's source is the exact detail")
            Triple(detailPush.request.source, detailPush.visibleEntry, editorPush.visibleEntry)
        }
        assertTrue(detail.entryId.value.startsWith("detail-"))
        assertTrue(editor.entryId.value.startsWith("editor-"))
        // A real predictive gesture cancelled while the inner consume handler is active retains
        // the open inner options, the exact editor entry and its draft/model, with no outcome.
        val dispatcher = compose.activity.onBackPressedDispatcher
        val beforeCancel = compose.runOnIdle { outcomes.toList() }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(100f, 100f, .4f, BackEventCompat.EDGE_LEFT))
        }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        // The same draft object: its typed title and its open inner options both survive (a recreated
        // editor model would start from the saved title with the options closed).
        compose.onNodeWithText("Inner options open").assertIsDisplayed()
        compose.onNodeWithText("Open inner options").assertDoesNotExist()
        compose.onNodeWithText("Edit task").assertIsDisplayed()
        compose.onNodeWithText("Draft behind inner options").assertIsDisplayed()
        compose.onNodeWithText("Unsaved changes").assertIsDisplayed()
        compose.onNodeWithText("Prevent exit").assertIsOff()
        compose.onNodeWithText("Save changes?").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(beforeCancel, outcomes, "no inner completion or outer navigation outcome")
            assertEquals("Sketch onboarding", tasks.title("task-a"))
            assertEquals("Review example screens", tasks.title("task-b"))
        }
        // Restore the clean title so the existing completed, refused and allowed path is unchanged.
        compose.onNodeWithText("Task title").performTextReplacement("Sketch onboarding")
        compose.onNodeWithText("Inner options open").assertIsDisplayed()
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.onNodeWithText("Open inner options").assertIsDisplayed()
        compose.onNodeWithText("Prevent exit").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        // The held refusal keeps the same editor and the same draft object (its exit hold is still set).
        compose.onNodeWithText("Edit task").assertIsDisplayed()
        compose.onNodeWithText("Prevent exit").assertIsOn()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.runOnIdle { assertEquals(beforeCancel, outcomes, "the refused exit publishes no outcome") }
        compose.onNodeWithText("Prevent exit").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Edit").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(3, outcomes.count { it is NavigationOutcome.Committed })
            val accepted = assertIs<NavigationOutcome.Accepted>(outcomes.last { it is NavigationOutcome.Accepted })
            val committed = assertIs<NavigationOutcome.Committed>(outcomes.last())
            assertEquals(accepted.request, committed.request)
            assertEquals(editor, accepted.request.source, "the completed Back leaves the exact retained editor")
            assertEquals(detail, committed.visibleEntry, "and is received by the exact original detail")
        }
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Review example screens").assertIsDisplayed()
        compose.runOnIdle {
            val committed = assertIs<NavigationOutcome.Committed>(outcomes.last())
            assertEquals(4, outcomes.count { it is NavigationOutcome.Committed })
            assertEquals(detail, committed.request.source, "the detail's own Back")
            assertEquals(root, committed.visibleEntry, "returns to the exact original list root")
        }
    }

    @Test fun realCancelledPredictiveBackRetainsDraftAndCompletedCleanBackReturnsToExactDetail() {
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, onNavigationOutcome = outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Interrupted draft")
        compose.runOnIdle { outcomes.clear() }
        val dispatcher = compose.activity.onBackPressedDispatcher
        fun begin() {
            compose.runOnUiThread {
                dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(100f, 100f, .4f, BackEventCompat.EDGE_LEFT))
            }
            compose.mainClock.advanceTimeBy(100)
        }
        compose.mainClock.autoAdvance = false
        begin()
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Interrupted draft").assertIsDisplayed()
        compose.runOnIdle { assertTrue(outcomes.isEmpty()) }
        // A dirty completed gesture is consumed by the caller and presents confirmation.
        compose.mainClock.autoAdvance = false
        begin()
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Save changes?").assertIsDisplayed()
        compose.runOnIdle { assertTrue(outcomes.isEmpty()) }
        compose.onNodeWithText("Keep editing").performClick()
        // Restore a clean draft, allowing NavDisplay's own predictive gesture to pop.
        compose.onNodeWithText("Task title").performTextReplacement("Sketch onboarding")
        compose.mainClock.autoAdvance = false
        begin()
        compose.runOnUiThread { dispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.onNodeWithText("Edit").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(2, outcomes.size)
            val accepted = assertIs<NavigationOutcome.Accepted>(outcomes.first())
            val committed = assertIs<NavigationOutcome.Committed>(outcomes.last())
            assertEquals(accepted.request, committed.request)
            assertTrue(committed.visibleEntry.entryId.value.startsWith("detail-"))
            assertTrue(accepted.request.source.entryId.value.startsWith("editor-"))
        }
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Review example screens").assertIsDisplayed()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
    }

    @Test fun returningToTasksRevalidatesTheRetainedEditorAgainstItsConsumerOwnedData() {
        val tasks = PackagingTaskState()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, tasks))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Review example screens").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.runOnIdle { tasks.remove("task-b") }
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Your tasks").assertIsDisplayed()
        compose.onNodeWithText("Sketch onboarding").assertIsDisplayed()
        compose.onNodeWithText("Review example screens").assertDoesNotExist()
        compose.onNodeWithText("Edit task").assertDoesNotExist()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Edit").performClick()
        compose.onNodeWithText("Task title").performTextReplacement("Surviving task")
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Surviving task").assertIsDisplayed()
        compose.runOnIdle { assertEquals("Surviving task", tasks.title("task-a")) }
    }

    @Test fun backWhileATaskIsStillOpeningReturnsToTheTaskList() {
        val outcomes = mutableListOf<NavigationOutcome>()
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity, onNavigationOutcome = outcomes::add))
        }
        compose.onNodeWithText("Tasks").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Sketch onboarding").performClick()
        // Compose hears of the stack change through the main looper, which the test clock does not run.
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("Your tasks").assertExists()
        compose.onNodeWithText("Task detail").assertExists()
        val push = compose.runOnIdle { assertIs<NavigationOutcome.Accepted>(outcomes.single()).request }
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(NavigationOutcome.Cancelled(push), outcomes[1])
            assertEquals(4, outcomes.size, "$outcomes")
            val pop = assertIs<NavigationOutcome.Accepted>(outcomes[2]).request
            assertTrue(pop.source.entryId.value.startsWith("detail-"))
            assertEquals(NavigationOutcome.Committed(pop, push.source), outcomes[3])
        }
        compose.onNodeWithText("Your tasks").assertIsDisplayed()
        compose.onNodeWithText("Review example screens").assertIsDisplayed()
        compose.onNodeWithText("Task detail").assertDoesNotExist()
    }
}
