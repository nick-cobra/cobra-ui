package cobra.ui

import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class CobraUIContentViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun compositionSurvivesDetachAndDisposesWhenItsOwnerIsDestroyed() {
        val disposed = AtomicInteger()
        lateinit var parent: FrameLayout
        lateinit var content: android.view.View
        compose.activityRule.scenario.onActivity { activity ->
            parent = FrameLayout(activity)
            activity.setContentView(parent)
            content = createCobraUIContentView(activity) {
                DisposableEffect(Unit) { onDispose { disposed.incrementAndGet() } }
                BasicText("Library content")
            }
            parent.addView(content)
        }
        compose.onNodeWithText("Library content").assertIsDisplayed()
        compose.runOnIdle {
            parent.removeView(content)
            assertEquals(0, disposed.get(), "Temporary detachment must retain the composition")
            parent.addView(content)
        }
        compose.onNodeWithText("Library content").assertIsDisplayed()
        compose.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
        assertEquals(1, disposed.get(), "The actual view-tree owner must dispose its composition")
    }
}
