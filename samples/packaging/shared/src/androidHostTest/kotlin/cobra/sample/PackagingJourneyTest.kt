package cobra.sample

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cobra.navigation.NavigationContextId
import cobra.navigation.NavigationEntryAddress
import cobra.navigation.NavigationEntryId
import cobra.navigation.NavigationHostId
import cobra.navigation.NavigationMountId
import cobra.navigation.NavigationOperation
import cobra.navigation.NavigationOperationId
import cobra.navigation.NavigationOutcome
import cobra.navigation.NavigationRequest
import cobra.navigation.NavigationRequestIdentity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class PackagingJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun publishedNavigationContractCorrelatesTheExactParent() {
        val host = NavigationHostId(NavigationContextId("workspace"), NavigationMountId("phone"))
        val identity = NavigationRequestIdentity(
            NavigationEntryAddress(host, NavigationEntryId("editor")), NavigationOperationId("back-1"),
        )
        val parent = NavigationEntryAddress(host, NavigationEntryId("list"))
        val request = NavigationRequest(identity, NavigationOperation.Pop(parent.entryId))
        assertNull(request.committedEntry(NavigationOutcome.Accepted(identity)))
        assertNull(request.committedEntry(NavigationOutcome.Cancelled(identity)))
        assertEquals(parent, request.committedEntry(NavigationOutcome.Committed(identity, parent)))
    }

    @Test
    fun packagedContentReturnsToItsOriginalListAfterBackAndPresentation() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Show confirmation").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Task completed").assertDoesNotExist()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Show confirmation").performClick()
        compose.onNodeWithText("Complete task?").assertIsDisplayed()
        compose.onNodeWithText("Complete").performClick()
        compose.onNodeWithText("Task completed").assertIsDisplayed()
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Sketch onboarding").performClick()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Gallery").performClick()
        compose.onNodeWithText("Task completed").assertIsDisplayed()
    }

    @Test
    fun publishedSheetUpdatesItsOpenContentAndReturnsToTheList() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContentView(createPackagingView(activity))
        }
        compose.onNodeWithText("Show sheet").performClick()
        compose.onNodeWithText("Sheet form").assertIsDisplayed()
        compose.onNodeWithText("Sheet appearance: System").performClick()
        compose.onNodeWithText("Sheet appearance: Light").performClick()
        compose.onNodeWithText("Sheet appearance: Dark").assertIsDisplayed()
        compose.onNodeWithText("Save example").performClick()
        compose.onNodeWithText("Saved").assertIsDisplayed()
        compose.onNodeWithText("Close sheet").performClick()
        compose.onNodeWithText("Sheet dismissed").assertIsDisplayed()
        compose.onNodeWithText("Component gallery").assertIsDisplayed()
    }
}
