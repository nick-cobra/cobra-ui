package cobra.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeDialogActionTest {

    @Test
    fun actionStyleDefaultsToDefault() {
        val action = NativeDialogAction(label = "Continue", onClick = {})

        assertEquals(NativeDialogActionStyle.Default, action.style)
        assertTrue(action.enabled, "actions must be enabled unless the caller owns an in-flight write")
    }

    @Test
    fun disabledStateIsPartOfThePlatformActionContract() {
        val action = NativeDialogAction(label = "Continue", enabled = false, onClick = {})

        assertFalse(action.enabled)
    }

    @Test
    fun destructiveAndCancelStylesRemainDistinct() {
        val destructive = NativeDialogAction(
            label = "Sign out",
            style = NativeDialogActionStyle.Destructive,
            onClick = {},
        )
        val cancel = NativeDialogAction(
            label = "Cancel",
            style = NativeDialogActionStyle.Cancel,
            onClick = {},
        )

        assertEquals(NativeDialogActionStyle.Destructive, destructive.style)
        assertEquals(NativeDialogActionStyle.Cancel, cancel.style)
    }
}
