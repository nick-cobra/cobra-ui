package cobra.reference

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReferenceStateTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val test = TestScope(dispatcher)
    private val service = HeldService()
    private val state = ReferenceState(service, test)

    @Test fun eachListedAccountOpensItsOwnTasksAfterTheFixedTime() = test.runTest {
        val fake = FakeReferenceService(delayMilliseconds = 700)
        assertEquals(
            listOf("Water the garden", "Book the community hall", "Return library books"),
            assertNotNull(fake.signIn("alex@example.com", "garden-42")).tasks.map(TaskItem::title),
        )
        assertEquals(700, currentTime)
        assertEquals(
            listOf("Repair the bicycle", "Plan the harbour walk"),
            assertNotNull(fake.signIn(" Sam@example.com ", "harbour-17")).tasks.map(TaskItem::title),
        )
        assertNull(fake.signIn("alex@example.com", "harbour-17"))
        assertNull(fake.signIn("nobody@example.com", "garden-42"))
    }

    @Test fun aSavedTaskIsStillThereAfterSigningOutAndInAgain() = test.runTest {
        val fake = FakeReferenceService()
        val task = assertNotNull(fake.signIn("alex@example.com", "garden-42")).tasks.first()
        assertTrue(fake.save(task.copy(title = "Water the balcony")))
        assertFalse(fake.save(task.copy(title = FakeReferenceService.FAILING_TITLE)))
        assertEquals(
            listOf("Water the balcony", "Book the community hall", "Return library books"),
            assertNotNull(fake.signIn("alex@example.com", "garden-42")).tasks.map(TaskItem::title),
        )
        assertEquals("Repair the bicycle", assertNotNull(fake.signIn("sam@example.com", "harbour-17")).tasks.first().title)
    }

    @Test fun aFailedSignInKeepsWhatWasTypedAndCanBeTriedAgain() {
        type("alex@example.com", "wrong")
        state.signIn()
        assertTrue(state.signInForm.isRunning)
        service.signIns.last().complete(null)
        assertFalse(state.signInForm.isRunning)
        assertNotNull(state.signInForm.error)
        assertEquals("alex@example.com", state.signInForm.email)
        assertEquals("wrong", state.signInForm.password.text.toString())
        assertNull(state.session.value)
        state.signIn()
        assertNull(state.signInForm.error, "A new attempt clears the earlier error")
        service.signIns.last().complete(account)
        assertEquals("alex@example.com", state.session.value?.email)
    }

    @Test fun valuesCannotChangeWhileTheyAreBeingSent() {
        type("alex@example.com", "wrong")
        state.signIn()
        state.signInForm.email = "late@example.com"
        assertEquals("alex@example.com", state.signInForm.email)
        service.signIns.last().complete(null)
        state.signInForm.email = "sam@example.com"
        assertEquals("sam@example.com", state.signInForm.email)

        val (session, form) = edit()
        fun change(title: String) {
            form.title = title
            form.notes = "$title notes"
            form.dueDate = LocalDate(2027, 6, title.length)
        }
        change("Sent")
        state.save(session, form)
        change("Too late")
        assertEquals(listOf("Sent", "Sent notes", LocalDate(2027, 6, 4)), listOf(form.title, form.notes, form.dueDate))
        service.saves.last().complete(false)
        change("Again")
        assertEquals(listOf("Again", "Again notes", LocalDate(2027, 6, 5)), listOf(form.title, form.notes, form.dueDate))
    }

    @Test fun aRunningSignInIgnoresASecondRequest() {
        state.signIn()
        state.signIn()
        assertEquals(1, service.signIns.size)
    }

    @Test fun aFailedSaveKeepsTheFormAndAValidTitleThenSucceeds() {
        val (session, form) = edit()
        form.title = "Refused title"
        form.notes = "Kept notes"
        form.dueDate = LocalDate(2027, 5, 1)
        state.save(session, form)
        assertTrue(form.isSaving)
        service.saves.last().complete(false)
        assertFalse(form.isSaving)
        assertFalse(form.isSaved)
        assertNotNull(form.error)
        assertEquals("Refused title", form.title)
        assertEquals("Kept notes", form.notes)
        assertEquals(LocalDate(2027, 5, 1), form.dueDate)
        assertEquals("First", session.task("one").title)

        form.title = "  Accepted title "
        state.save(session, form)
        assertNull(form.error)
        service.saves.last().complete(true)
        assertTrue(form.isSaved)
        assertEquals(TaskItem("one", "Accepted title", "Kept notes", LocalDate(2027, 5, 1)), session.task("one"))
        assertEquals("Second", session.task("two").title)
        assertEquals(2, service.saves.size)
    }

    @Test fun theFakeServiceRefusesOnlyTheListedTitle() = test.runTest {
        val fake = FakeReferenceService()
        val task = account.tasks.first()
        assertTrue(fake.save(task))
        assertFalse(fake.save(task.copy(title = "Fail to save")))
    }

    @Test fun aBlankTitleIsRefusedWithoutCallingTheService() {
        val (session, form) = edit()
        form.title = "   "
        state.save(session, form)
        assertEquals("Enter a title before saving.", form.error)
        assertTrue(service.saves.isEmpty())
    }

    @Test fun aRunningSaveRefusesASecondSaveLeavingAndSigningOut() {
        val (session, form) = edit()
        form.title = "Changed"
        state.save(session, form)
        state.save(session, form)
        assertEquals(1, service.saves.size)
        assertFalse(form.canLeave)
        form.askToDiscard()
        assertFalse(form.isAskingToDiscard)
        state.signOut()
        assertEquals(session, state.session.value)
        service.saves.last().complete(true)
        assertFalse(form.canLeave, "A saved form is left by its result, not by Back")
    }

    @Test fun aDiscardedFormCannotStartASaveAndTheNextEditStartsAgain() {
        val (session, form) = edit()
        form.title = "Changed"
        session.discard(form)
        state.save(session, form)
        assertTrue(service.saves.isEmpty())
        assertFalse(form.isSaving)
        assertEquals("First", session.edit("one").title)
    }

    @Test fun anUnfinishedFormIsKeptForItsTaskUntilItIsSaved() {
        val session = signIn(account)
        val form = session.edit("one")
        assertNotSame(form, session.edit("one"), "Nothing was typed, so there is nothing to keep")

        val changed = session.edit("one")
        changed.title = "Refused title"
        changed.askToDiscard()
        assertSame(changed, session.edit("one"))
        assertFalse(changed.isAskingToDiscard, "A question from an earlier screen is not asked again")
        assertEquals("Second", session.edit("two").title)

        state.save(session, changed)
        assertSame(changed, session.edit("one"))
        assertTrue(session.isSaving)
        service.saves.last().complete(false)
        assertSame(changed, session.edit("one"))
        assertNotNull(changed.error)
        assertFalse(session.isSaving)

        changed.title = "Accepted title"
        state.save(session, changed)
        service.saves.last().complete(true)
        assertNotSame(changed, session.edit("one"))
        assertEquals("Accepted title", session.edit("one").title)
    }

    /** Two taps can land before the screen is redrawn, so the form itself keeps these apart. */
    @Test fun savingAskingToDiscardAndChoosingADateExcludeEachOther() {
        val (session, form) = edit()
        form.title = "Changed"
        form.askToDiscard()
        state.save(session, form)
        form.chooseDate()
        assertTrue(form.isAskingToDiscard)
        assertFalse(form.isSaving)
        assertFalse(form.isChoosingDate)

        form.isAskingToDiscard = false
        form.chooseDate()
        state.save(session, form)
        form.askToDiscard()
        assertTrue(form.isChoosingDate)
        assertFalse(form.isSaving)
        assertFalse(form.isAskingToDiscard)

        form.isChoosingDate = false
        state.save(session, form)
        form.askToDiscard()
        form.chooseDate()
        assertTrue(form.isSaving)
        assertFalse(form.isAskingToDiscard)
        assertFalse(form.isChoosingDate)
        assertEquals(1, service.saves.size)
    }

    @Test fun anUnchangedFormCannotBeLeftWhileItsDatePickerOpens() {
        val (_, form) = edit()
        assertTrue(form.canLeave)
        form.chooseDate()
        assertFalse(form.canLeave)
        form.askToDiscard()
        assertFalse(form.isAskingToDiscard)
        form.isChoosingDate = false
        assertTrue(form.canLeave)
    }

    @Test fun anOpenFormCannotBeLeftByTab() {
        val (session, _) = edit()
        session.selectedTab = ReferenceTab.Account
        assertEquals(ReferenceTab.Tasks, session.selectedTab)
        session.history.removeAt(session.history.lastIndex)
        session.selectedTab = ReferenceTab.Account
        assertEquals(ReferenceTab.Account, session.selectedTab)
    }

    @Test fun aSignedOutSessionCannotStartASave() {
        val (session, form) = edit()
        state.signOut()
        state.save(session, form)
        assertTrue(service.saves.isEmpty())
        assertFalse(form.isSaving)
    }

    @Test fun onlyAChangedFormAsksBeforeLeaving() {
        val (_, form) = edit()
        assertTrue(form.canLeave)
        form.askToDiscard()
        assertFalse(form.isAskingToDiscard)
        form.notes = "Something else"
        assertFalse(form.canLeave)
        form.askToDiscard()
        assertTrue(form.isAskingToDiscard)
    }

    @Test fun signingOutLeavesNothingForTheNextAccount() {
        val (first, form) = edit()
        form.title = "Unsaved"
        first.selectedTab = ReferenceTab.Account
        state.signOut()
        assertNull(state.session.value)
        assertEquals("", state.signInForm.email)
        assertEquals("", state.signInForm.password.text.toString())
        val second = signIn(Account("sam@example.com", listOf(TaskItem("three", "Third", "", LocalDate(2027, 1, 1)))))
        assertEquals(listOf("Third"), second.tasks.map(TaskItem::title))
        assertEquals(1, second.history.size)
        assertEquals(ReferenceTab.Tasks, second.selectedTab)
    }

    private fun type(email: String, password: String) {
        state.signInForm.email = email
        state.signInForm.password.setTextAndPlaceCursorAtEnd(password)
    }

    private fun signIn(account: Account): Session {
        state.signIn()
        service.signIns.last().complete(account)
        return assertNotNull(state.session.value)
    }

    private fun edit(): Pair<Session, TaskForm> {
        val session = signIn(account)
        val detail = session.route(session.newEntry(Session.DETAIL, "one", session.history.last().entry.id))
        session.history.add(detail)
        val edit = session.route(session.newEntry(Session.EDIT, "one", detail.entry.id))
        session.history.add(edit)
        return session to assertNotNull(edit.form)
    }

    private val account = Account("alex@example.com", listOf(
        TaskItem("one", "First", "Notes", LocalDate(2027, 1, 1)),
        TaskItem("two", "Second", "", LocalDate(2027, 1, 2)),
    ))

    private class HeldService : ReferenceService {
        val signIns = mutableListOf<CompletableDeferred<Account?>>()
        val saves = mutableListOf<CompletableDeferred<Boolean>>()
        override suspend fun signIn(email: String, password: String) =
            CompletableDeferred<Account?>().also(signIns::add).await()
        override suspend fun save(task: TaskItem) = CompletableDeferred<Boolean>().also(saves::add).await()
    }
}
