package cobra.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertSame

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class NativeSheetEnvironmentTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun callerThemeAndContentStayLiveWhileTheSheetIsOpen() {
        var primary by mutableStateOf(Color(0xFF008577))
        var caption by mutableStateOf("form")
        var seenPrimary: Color? = null
        compose.setContent {
            NativeSheet(
                onDismissRequest = {},
                environment = rememberNativePresentationEnvironment { body ->
                    MaterialTheme(colorScheme = lightColorScheme(primary = primary), content = body)
                },
            ) {
                seenPrimary = MaterialTheme.colorScheme.primary
                Text(caption)
            }
        }
        compose.onNodeWithText("form").assertExists()
        compose.runOnIdle {
            assertEquals(Color(0xFF008577), seenPrimary)
            primary = Color(0xFFFF9800)
            caption = "success"
        }
        compose.onNodeWithText("success").assertExists()
        compose.runOnIdle { assertEquals(Color(0xFFFF9800), seenPrimary) }
    }

    @Test
    fun explicitlySuppliedOwnersReplaceTheAmbientOwnersAndStayLive() {
        val first = TestOwner()
        val second = TestOwner()
        var owner by mutableStateOf(first)
        var seenStore: ViewModelStoreOwner? = null
        var seenLifecycle: LifecycleOwner? = null
        compose.setContent {
            NativeSheet(
                onDismissRequest = {},
                environment = NativePresentationEnvironment(owner, owner) { MaterialTheme(content = it) },
            ) {
                seenStore = LocalViewModelStoreOwner.current
                seenLifecycle = LocalLifecycleOwner.current
                Text("owners")
            }
        }
        compose.onNodeWithText("owners").assertExists()
        compose.runOnIdle {
            assertSame(first, seenStore)
            assertSame(first, seenLifecycle)
            owner = second
        }
        compose.onNodeWithText("owners").assertExists()
        compose.runOnIdle {
            assertSame(second, seenStore)
            assertSame(second, seenLifecycle)
        }
    }

    private class TestOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }
}
