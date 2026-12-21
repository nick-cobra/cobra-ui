package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import platform.UIKit.UIViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

@OptIn(ExperimentalTestApi::class)
class NativeSheetPresentedRootTest {

    // The headless Compose scene has no UIKit controller. A detached view exercises the fallback.
    private fun ComposeUiTest.setSheetContent(content: @Composable () -> Unit) {
        val host = UIViewController(nibName = null, bundle = null)
        setContent { CompositionLocalProvider(LocalUIViewController provides host, content = content) }
    }

    private class TestOwner : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle get() = registry
    }

    @Test
    fun thePresentedRootRendersTheContentItIsGiven() = runComposeUiTest {
        val owner = TestOwner()
        setSheetContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008577))) {
                SheetHost(
                    environment = rememberUpdatedState(NativePresentationEnvironment(owner, owner) { it() }),
                ) {
                    Text("sheet body")
                }
            }
        }

        onNodeWithText("sheet body").assertExists()
    }

    @Test
    fun hostStateChangedWhileThePresentedRootIsUpReachesItsContent() = runComposeUiTest {
        val owner = TestOwner()
        var caption by mutableStateOf("form")
        setSheetContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008577))) {
                SheetHost(
                    environment = rememberUpdatedState(NativePresentationEnvironment(owner, owner) { it() }),
                ) {
                    Text(caption)
                }
            }
        }

        onNodeWithText("form").assertExists()

        caption = "success"
        waitForIdle()

        onNodeWithText("success").assertExists()
    }

    @Test
    fun theHostsOwnersReallyCrossIntoThePresentedRoot() = runComposeUiTest {
        val owner = TestOwner()
        var seenViewModelStoreOwner: ViewModelStoreOwner? = null
        var seenLifecycleOwner: LifecycleOwner? = null

        setSheetContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008577))) {
                SheetHost(
                    environment = rememberUpdatedState(NativePresentationEnvironment(owner, owner) { it() }),
                ) {
                    seenViewModelStoreOwner = LocalViewModelStoreOwner.current
                    seenLifecycleOwner = LocalLifecycleOwner.current
                    Text("body")
                }
            }
        }
        waitForIdle()

        assertSame(owner, seenViewModelStoreOwner, "the host's ViewModelStoreOwner must cross")
        assertSame(owner, seenLifecycleOwner, "the host's LifecycleOwner must cross")
    }

    @Test
    fun thePresentedRootRetainsTheCallersColourScheme() = runComposeUiTest {
        val owner = TestOwner()
        var seenPrimary: Color? = null
        var seenSurface: Color? = null
        var callerPrimary: Color? = null

        setSheetContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008577))) {
                callerPrimary = MaterialTheme.colorScheme.primary
                SheetHost(
                    environment = rememberUpdatedState(NativePresentationEnvironment(owner, owner) { it() }),
                ) {
                    seenPrimary = MaterialTheme.colorScheme.primary
                    seenSurface = MaterialTheme.colorScheme.surface
                    Text("body")
                }
            }
        }
        waitForIdle()

        assertEquals(callerPrimary, seenPrimary, "the presented root must inherit caller colour scheme")
        assertNotEquals(
            Color(0xFF6750A4),
            seenPrimary,
            "a primary of Material's baseline purple means the theme never reached the presented root",
        )
        assertNotEquals(null, seenSurface)
    }

    @Test
    fun replacingTheExplicitEnvironmentUpdatesThemeAndBothOwners() = runComposeUiTest {
        val first = TestOwner()
        val second = TestOwner()
        val environment = mutableStateOf(NativePresentationEnvironment(first, first) { body ->
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF008577)), content = body)
        })
        var seenPrimary: Color? = null
        var seenStore: ViewModelStoreOwner? = null
        var seenLifecycle: LifecycleOwner? = null
        setSheetContent {
            SheetHost(environment) {
                seenPrimary = MaterialTheme.colorScheme.primary
                seenStore = LocalViewModelStoreOwner.current
                seenLifecycle = LocalLifecycleOwner.current
                Text("live environment")
            }
        }
        onNodeWithText("live environment").assertExists()
        assertSame(first, seenStore)
        assertEquals(Color(0xFF008577), seenPrimary)
        environment.value = NativePresentationEnvironment(second, second) { body ->
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFFFF9800)), content = body)
        }
        waitForIdle()
        assertSame(second, seenStore)
        assertSame(second, seenLifecycle)
        assertEquals(Color(0xFFFF9800), seenPrimary)
        onNodeWithText("live environment").assertExists()
    }
}
