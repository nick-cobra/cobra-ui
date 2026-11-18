package cobra.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NativePickerAccessibilityTest {
    @Test
    fun aContentSizeNotificationRechecksTheNativeBodySizeAndDisposalUnsubscribes() = runComposeUiTest {
        var bodySize = 23f
        var expanded = false
        var visible by mutableStateOf(true)
        var notify: () -> Unit = {}
        var disposals = 0
        val measure = { bodySize }
        val observer = IosContentSizeChangeObserver { changed ->
            notify = changed
            val dispose: () -> Unit = { disposals++ }
            dispose
        }
        setContent {
            if (visible) expanded = rememberNativePickerAccessibilityLayout(measure, observer)
        }
        waitForIdle()
        assertFalse(expanded, "The largest ordinary body size retains the medium calendar")

        bodySize = 24f
        notify()
        waitForIdle()
        assertTrue(expanded)
        assertEquals(NativeSheetDetent.Large, nativeDatePickerDetent(expanded))

        bodySize = 17f
        notify()
        waitForIdle()
        assertFalse(expanded)

        visible = false
        waitForIdle()
        assertEquals(1, disposals)
    }
}
