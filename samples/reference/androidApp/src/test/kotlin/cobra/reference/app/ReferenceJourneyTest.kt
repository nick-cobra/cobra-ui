package cobra.reference.app

import androidx.activity.BackEventCompat
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import cobra.reference.Account
import cobra.reference.FakeReferenceService
import cobra.reference.ReferenceService
import cobra.reference.TaskItem
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Answers like the app's fake service, but only when the test releases the call. */
class HeldService : ReferenceService {
    private val answers = FakeReferenceService(delayMilliseconds = 0)
    val calls = mutableListOf<CompletableDeferred<Unit>>()

    private suspend fun hold() = CompletableDeferred<Unit>().also(calls::add).await()
    override suspend fun signIn(email: String, password: String): Account? {
        hold()
        return answers.signIn(email, password)
    }
    override suspend fun save(task: TaskItem): Boolean {
        hold()
        return answers.save(task)
    }
}

class HeldReferenceApplication : ReferenceApplication() {
    val service = HeldService()
    override fun createService() = service
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HeldReferenceApplication::class, qualifiers = "w411dp-h891dp")
@OptIn(ExperimentalTestApi::class)
class ReferenceJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<ReferenceActivity>()

    private val app get() = compose.activity.application as HeldReferenceApplication

    @Test fun eachAccountOpensItsOwnTasks() {
        signIn("alex@example.com", "garden-42")
        compose.onNodeWithText("Water the garden").assertIsDisplayed()
        compose.onNodeWithText("Book the community hall").assertIsDisplayed()
        compose.onNodeWithText("Return library books").assertIsDisplayed()
        compose.onNodeWithText("Repair the bicycle").assertDoesNotExist()
        signOut()
        signIn("sam@example.com", "harbour-17")
        compose.onNodeWithText("Repair the bicycle").assertIsDisplayed()
        compose.onNodeWithText("Plan the harbour walk").assertIsDisplayed()
        compose.onNodeWithText("Water the garden").assertDoesNotExist()
    }

    @Test fun aWrongPasswordShowsTheErrorAndKeepsTheEmail() {
        signIn("alex@example.com", "wrong")
        compose.onNodeWithText(SIGN_IN_ERROR).assertIsDisplayed()
        field("Email").assertTextContains("alex@example.com")
        field("Password").performTextReplacement("garden-42")
        button("Sign in").performClick()
        release()
        compose.onNodeWithText("Water the garden").assertIsDisplayed()
    }

    @Test fun signingOutFromAnOpenTaskLeavesNoWayBackAndTheNextAccountStartsAtItsList() {
        signIn("alex@example.com", "garden-42")
        compose.onNodeWithText("Water the garden").performClick()
        compose.onNodeWithText("Start with the tomatoes.").assertIsDisplayed()
        signOut()
        button("Sign in").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertEquals(null, app.state.session.value)
        // Before the activity is recreated, which could hide a screen that Back brought up.
        assertTrue(compose.activity.isFinishing, "Back from sign-in must leave the app")
        button("Sign in").assertExists()
        compose.onNodeWithText("Start with the tomatoes.").assertDoesNotExist()
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Account").assertDoesNotExist()
        compose.activityRule.scenario.recreate()
        button("Sign in").assertIsDisplayed()
        signIn("sam@example.com", "harbour-17")
        compose.onNodeWithText("Repair the bicycle").assertIsDisplayed()
        compose.onNodeWithText("Start with the tomatoes.").assertDoesNotExist()
        compose.onNodeWithText("Edit").assertDoesNotExist()
    }

    @Test fun savingReturnsToTheSameTaskAndTheListShowsTheNewTitle() {
        openEditor()
        field("Title").performTextReplacement("Water the balcony")
        button("Save").performScrollTo().performClick()
        release()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Water the balcony").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Water the balcony").assertIsDisplayed()
        compose.onNodeWithText("Book the community hall").assertIsDisplayed()
        compose.onNodeWithText("Water the garden").assertDoesNotExist()
    }

    @Test fun aFailedSaveKeepsTheFormAndAValidTitleThenSaves() {
        openEditor()
        field("Title").performTextReplacement(FakeReferenceService.FAILING_TITLE)
        field("Notes").performTextReplacement("Kept notes")
        button("Save").performScrollTo().performClick()
        release()
        compose.onNodeWithText(SAVE_ERROR).assertIsDisplayed()
        field("Title").assertTextContains(FakeReferenceService.FAILING_TITLE)
        field("Notes").assertTextContains("Kept notes")
        field("Title").performTextReplacement("Water the balcony")
        button("Save").assertIsEnabled().performScrollTo().performClick()
        compose.onNodeWithText(SAVE_ERROR).assertDoesNotExist()
        release()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Water the balcony").assertIsDisplayed()
        compose.onNodeWithText("Kept notes").assertIsDisplayed()
    }

    @Test fun backAsksOnlyWhenTheFormChangedAndEachAnswerIsKept() {
        openEditor()
        systemBack()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        button("Edit").performClick()
        field("Title").performTextReplacement("Half-finished title")
        systemBack()
        compose.onNodeWithText("Discard changes?").assertIsDisplayed()
        button("Keep editing").performClick()
        compose.onNodeWithText("Discard changes?").assertDoesNotExist()
        field("Title").assertTextContains("Half-finished title")
        compose.onNodeWithContentDescription("Back").performClick()
        button("Discard").performClick()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Water the garden").assertIsDisplayed()
        button("Edit").performClick()
        field("Title").assertTextContains("Water the garden")
    }

    @Test fun backTappedOnAFormThatWasJustLeftAsksNothing() = tapAfterDiscard(opens = "Discard changes?") {
        compose.onNodeWithContentDescription("Back")
    }

    @Test fun dueDateTappedOnAFormThatWasJustLeftOpensNothing() = tapAfterDiscard(opens = "Choose") {
        button("Due date: 12 March 2027")
    }

    /** Taps while the form that was left is still on the screen, moving away. */
    private fun tapAfterDiscard(opens: String, control: () -> SemanticsNodeInteraction) {
        openEditor()
        field("Title").performTextReplacement("Half-finished title")
        val tap = requireNotNull(control().fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        systemBack()
        compose.mainClock.autoAdvance = false
        button("Discard").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread { tap() }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithText("Edit task").assertExists("The form left before the tap")
        compose.onNodeWithText(opens).assertDoesNotExist()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Water the garden").assertIsDisplayed()
    }

    @Test fun backDuringASaveDoesNothing() {
        openEditor()
        field("Title").performTextReplacement("Water the balcony")
        button("Save").performScrollTo().performClick()
        systemBack()
        compose.onNodeWithContentDescription("Back").performClick()
        assertSaveIsRunning("Water the balcony")
        compose.onNodeWithText("Discard changes?").assertDoesNotExist()
        compose.onNodeWithText("Account").assertDoesNotExist()
        release()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        assertEquals(2, app.service.calls.size, "Back must not start or repeat an operation")
    }

    @Test fun backBeforeTheScreenIsRedrawnCannotLeaveARunningSave() {
        openEditor()
        val save = requireNotNull(button("Save").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle {
            save()
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.waitForIdle()
        assertSaveIsRunning("Water the garden")
        release()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
    }

    @Test fun backBeforeTheDatePickerIsDrawnCannotLeaveTheForm() {
        openEditor()
        val dueDate = button("Due date: 12 March 2027").fetchSemanticsNode().config[SemanticsActions.OnClick].action
        compose.runOnIdle {
            requireNotNull(dueDate)()
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Choose").assertIsDisplayed()
        compose.onNodeWithText("Edit task").assertIsDisplayed()
    }

    @Test fun aTabTappedRightAfterEditCannotHideTheForm() {
        openDetailThenTap("Edit", "Account")
        compose.onNodeWithText("Edit task").assertIsDisplayed()
        compose.onNodeWithText("Sign out").assertDoesNotExist()
    }

    @Test fun editTappedRightAfterATabOpensNothingBehindIt() {
        openDetailThenTap("Account", "Edit")
        compose.onNodeWithText("Sign out").assertIsDisplayed()
        compose.onNodeWithText("Tasks").performClick()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
    }

    /** Both taps land before the screen is redrawn. */
    private fun openDetailThenTap(vararg labels: String) {
        signIn("alex@example.com", "garden-42")
        compose.onNodeWithText("Water the garden").performClick()
        val taps = labels.map {
            requireNotNull(compose.onNodeWithText(it).fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        }
        compose.runOnIdle { taps.forEach { tap -> tap() } }
        compose.waitForIdle()
    }

    @Test fun aPasswordTypedBeforeTheScreenIsRedrawnCannotChangeARunningSignIn() {
        type("alex@example.com", "wrong")
        val signIn = requireNotNull(button("Sign in").fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        val insert = requireNotNull(
            field("Password").fetchSemanticsNode().config[SemanticsActions.InsertTextAtCursor].action,
        )
        compose.runOnIdle {
            signIn()
            insert(AnnotatedString("-later"))
        }
        field("Password").assertTextContains("•".repeat("wrong".length))
    }

    @Test fun recreatingTheActivityDuringSignInKeepsTheFormAndCompletesItOnce() {
        type("alex@example.com", "garden-42")
        button("Sign in").performClick()
        val before = compose.activity
        compose.activityRule.scenario.recreate()
        assertTrue(compose.activity !== before)
        field("Email").assertTextContains("alex@example.com").assertIsNotEnabled()
        field("Password").assertIsNotEnabled()
            .assert(SemanticsMatcher("keeps its nine characters") {
                it.config.getOrNull(SemanticsProperties.EditableText)?.length == "garden-42".length
            })
        compose.onNodeWithText("Signing in").assertIsDisplayed().assertIsNotEnabled()
        release()
        compose.onNodeWithText("Water the garden").assertIsDisplayed()
        assertEquals(1, app.service.calls.size)
    }

    @Test fun recreatingTheActivityDuringASaveKeepsTheFormAndCompletesItOnce() {
        openEditor()
        field("Title").performTextReplacement("Water the balcony")
        field("Notes").performTextReplacement("Kept notes")
        button("Save").performScrollTo().performClick()
        val before = compose.activity
        compose.activityRule.scenario.recreate()
        assertTrue(compose.activity !== before)
        assertSaveIsRunning("Water the balcony")
        field("Notes").assertTextContains("Kept notes").assertIsNotEnabled()
        release()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Water the balcony").assertIsDisplayed()
        assertEquals(2, app.service.calls.size)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Book the community hall").assertIsDisplayed()
    }

    @Test fun aSaveThatFinishesWhileTheActivityIsStoppedIsShownOnReturn() {
        openEditor()
        field("Title").performTextReplacement("Water the balcony")
        button("Save").performScrollTo().performClick()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.runOnUiThread { app.service.calls.last().complete(Unit) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.onNodeWithText("Task detail").assertIsDisplayed()
        compose.onNodeWithText("Water the balcony").assertIsDisplayed()
        assertEquals(2, app.service.calls.size)
    }

    @Test fun everyFieldButtonAndErrorIsSpokenAndEachErrorIsALiveRegion() {
        assertSpoken("Email", "Password", "Sign in")
        signIn("alex@example.com", "wrong")
        assertAnnounced(SIGN_IN_ERROR)
        assertEveryControlIsSpoken()
        field("Password").performTextReplacement("garden-42")
        button("Sign in").performClick()
        release()
        assertSpoken("Water the garden", "Tasks", "Account")
        compose.onNodeWithText("Water the garden").performClick()
        assertSpoken("Back", "Edit")
        button("Edit").performClick()
        assertSpoken("Back", "Title", "Notes", "Due date: 12 March 2027", "Save")
        field("Title").performTextReplacement(FakeReferenceService.FAILING_TITLE)
        button("Save").performScrollTo().performClick()
        release()
        assertAnnounced(SAVE_ERROR)
        assertEveryControlIsSpoken()
        systemBack()
        assertSpoken("Keep editing", "Discard")
        button("Discard").performClick()
        compose.onNodeWithText("Account").performClick()
        assertSpoken("Sign out")
    }

    private fun type(email: String, password: String) {
        field("Email").performTextReplacement(email)
        field("Password").performTextReplacement(password)
    }

    private fun signIn(email: String, password: String) {
        type(email, password)
        button("Sign in").performClick()
        release()
    }

    private fun signOut() {
        compose.onNodeWithText("Account").performClick()
        button("Sign out").performClick()
    }

    private fun openEditor() {
        signIn("alex@example.com", "garden-42")
        compose.onNodeWithText("Water the garden").performClick()
        button("Edit").performClick()
        compose.onNodeWithText("Edit task").assertIsDisplayed()
    }

    private fun release() {
        compose.runOnIdle { assertTrue(app.service.calls.last().complete(Unit), "The held call was already released") }
        compose.waitForIdle()
    }

    private fun systemBack() {
        compose.runOnIdle {
            val dispatcher = compose.activity.onBackPressedDispatcher
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.onBackPressed()
        }
        compose.waitForIdle()
    }

    private fun assertSaveIsRunning(title: String) {
        compose.onNodeWithText("Edit task").assertIsDisplayed()
        field("Title").assertTextContains(title).assertIsNotEnabled()
        compose.onNodeWithText("Saving").assertExists().assertIsNotEnabled()
    }

    private fun assertAnnounced(error: String) {
        compose.onNodeWithText(error).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite),
        )
    }

    private fun assertSpoken(vararg labels: String) {
        val spoken = controls().map(::label)
        for (label in labels) assertTrue(spoken.any { label in it }, "$label is not spoken by any of $spoken")
        assertEveryControlIsSpoken()
    }

    private fun assertEveryControlIsSpoken() {
        for (control in controls()) assertTrue(label(control).isNotBlank(), "A control has no label: ${control.config}")
    }

    private fun controls() = compose.onAllNodes(SemanticsMatcher("is a control") {
        SemanticsActions.OnClick in it.config || SemanticsActions.SetText in it.config
    }).fetchSemanticsNodes().also { assertTrue(it.isNotEmpty()) }

    private fun label(node: SemanticsNode) =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")

    private fun field(label: String) =
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText) and hasText(label))

    private fun button(label: String) = compose.onNode(SemanticsMatcher("is the $label button") {
        SemanticsActions.OnClick in it.config && SemanticsActions.SetText !in it.config &&
            it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
    })

    private companion object {
        const val SIGN_IN_ERROR = "That email and password do not match. Check them and try again."
        const val SAVE_ERROR = "The task was not saved. Check the title and try again."
    }
}
