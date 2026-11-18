package cobra.sample

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PackagingTaskStateTest {
    @Test fun saveUpdatesOnlyItsExactTaskAndNormalisesTheRetainedDraftUnderAnExitGuard() {
        val tasks = PackagingTaskState()
        val editor = tasks.draft("task-a")
        editor.title = "  Reviewed onboarding  "
        editor.exitHeld = true
        assertTrue(tasks.save(editor))
        assertEquals("Reviewed onboarding", tasks.title("task-a"))
        assertEquals("Review example screens", tasks.title("task-b"))
        assertEquals("Reviewed onboarding", editor.title)
        assertFalse(editor.isDirty(tasks))
        assertFalse(editor.requestExit(tasks, deferred = false))
        assertFalse(editor.confirmExit)
        editor.exitHeld = false
        assertTrue(editor.requestExit(tasks, deferred = false))
    }

    @Test fun blankSaveCannotChangeEitherTaskOrDismissTheDirtyConfirmation() {
        val tasks = PackagingTaskState()
        val editor = tasks.draft("task-b")
        editor.title = "  "
        assertFalse(editor.requestExit(tasks, deferred = false))
        assertTrue(editor.confirmExit)
        assertFalse(tasks.save(editor))
        assertEquals("Review example screens", tasks.title("task-b"))
        assertEquals("  ", editor.title)
        assertTrue(editor.confirmExit)
    }

    @Test fun innerChildConsumesBackBeforeTheNativeLeafAndDirtyExitWaitsForSettlement() {
        val tasks = PackagingTaskState()
        val editor = tasks.draft("task-a")
        editor.title = "Retained draft"
        editor.childOpen = true
        assertFalse(editor.requestExit(tasks, deferred = false))
        assertFalse(editor.childOpen)
        assertFalse(editor.confirmExit)
        assertFalse(editor.requestExit(tasks, deferred = true))
        assertFalse(editor.confirmExit)
        editor.releaseDeferredExit(tasks)
        assertTrue(editor.confirmExit)
        editor.confirmExit = false
        assertEquals("Retained draft", editor.title)
        assertEquals("Sketch onboarding", tasks.title("task-a"))
    }
}
