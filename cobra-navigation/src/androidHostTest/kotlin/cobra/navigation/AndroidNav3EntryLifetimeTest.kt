package cobra.navigation

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalTestApi::class)
class AndroidNav3EntryLifetimeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private data class Key(val entry: NavigationEntry) : NavKey
    private class DraftModel : ViewModel() {
        var cleared = false
        override fun onCleared() { cleared = true }
    }
    private val identity = NavigationHostId(NavigationContextId("tasks"), NavigationMountId("lifetime"))
    private val root = NavigationEntry(NavigationEntryId("root"), NavigationDestinationKey("list"), null)
    private val first = NavigationEntry(NavigationEntryId("first"), NavigationDestinationKey("editor"), root.id)
    private val models = mutableMapOf<NavigationEntryId, DraftModel>()
    private lateinit var host: AndroidNav3NavigationHost<Key>
    private var next = 0

    private fun mount() {
        compose.setContent {
            val stack = remember { NavBackStack(Key(root)) }
            val scope = rememberCoroutineScope()
            val owner = LocalLifecycleOwner.current
            val mounted = remember { AndroidNav3NavigationHost(identity, stack, owner, scope, {}, { it.entry }, ::Key) }
            host = mounted
            val entries = rememberDecoratedNavEntries(entries = mounted.entries { key ->
                if (key.entry.id == root.id) Text("Tasks") else {
                    val model = viewModel { DraftModel() }
                    models[key.entry.id] = model
                    var draft by rememberSaveable { mutableStateOf("Initial title") }
                    OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text("Draft title") })
                }
            }, entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()))
            NavDisplay(entries = entries, onBack = mounted::onBack)
            DisposableEffect(mounted) { onDispose { mounted.retire() } }
        }
        compose.onNodeWithText("Tasks").assertIsDisplayed()
    }

    private fun push(source: NavigationEntryId, target: NavigationEntry) {
        compose.runOnIdle { host.execute(NavigationRequest(NavigationRequestIdentity(
            NavigationEntryAddress(identity, source), NavigationOperationId("push-${++next}")), NavigationOperation.Push(target))) }
        compose.onNodeWithText("Draft title").assertIsDisplayed()
    }

    @Test fun actualDecoratorsRetainCoveredDraftThenClearPoppedOwnerAndCreateAFreshSameDestination() {
        mount()
        push(root.id, first)
        compose.onNodeWithText("Draft title").performTextReplacement("Retained draft")
        val original = requireNotNull(models[first.id])
        val child = first.copy(id = NavigationEntryId("child"), parentId = first.id)
        push(first.id, child)
        compose.onNodeWithText("Initial title").assertIsDisplayed()
        val childModel = requireNotNull(models[child.id])
        compose.runOnIdle { assertFalse(original.cleared); host.onBack() }
        compose.onNodeWithText("Retained draft").assertIsDisplayed()
        compose.runOnIdle {
            assertSame(original, models[first.id])
            assertTrue(childModel.cleared)
            assertFalse(original.cleared)
            host.onBack()
        }
        compose.onNodeWithText("Tasks").assertIsDisplayed()
        compose.runOnIdle { assertTrue(original.cleared) }
        val fresh = first.copy(id = NavigationEntryId("fresh"))
        push(root.id, fresh)
        compose.onNodeWithText("Initial title").assertIsDisplayed()
        compose.runOnIdle {
            assertNotSame(original, models[fresh.id])
            assertFalse(requireNotNull(models[fresh.id]).cleared)
        }
    }

    @Test fun cancelledRealGestureRetainsTheActualDraftAndViewModel() {
        mount()
        push(root.id, first)
        compose.onNodeWithText("Draft title").performTextReplacement("Interrupted draft")
        val original = requireNotNull(models[first.id])
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(80f, 100f, .35f, BackEventCompat.EDGE_LEFT))
        }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Interrupted draft").assertIsDisplayed()
        compose.runOnIdle {
            assertSame(original, models[first.id])
            assertFalse(original.cleared)
            assertEquals(NavigationEntryAddress(identity, first.id), host.visibleEntry)
        }
    }
}
