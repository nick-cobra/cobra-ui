package cobra.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.CoroutineScope

internal data class AdoptionKey(val entry: NavigationEntry) : NavKey

internal class AdoptionModel : ViewModel() {
    var cleared = false
        private set
    override fun onCleared() { cleared = true }
}

internal data class AdoptionOwner(val key: AdoptionKey, val store: ViewModelStoreOwner, val model: AdoptionModel)

internal class AdoptionTab(val index: Int) {
    val root = NavigationEntry(NavigationEntryId("root-$index"), NavigationDestinationKey("root"), null)
    val detail = NavigationEntry(NavigationEntryId("detail-$index"), NavigationDestinationKey("detail"), root.id)
    val child = NavigationEntry(NavigationEntryId("child-$index"), NavigationDestinationKey("child"), detail.id)
    val stack = NavBackStack(AdoptionKey(root))
    var identity by mutableStateOf(
        NavigationHostId(
            NavigationContextId("workspace"),
            NavigationMountId("mount-$index"),
            NavigationTabKey("tab-$index"),
        )
    )
    lateinit var host: AndroidNav3NavigationHost<AdoptionKey>
    lateinit var lifecycle: LifecycleOwner
    lateinit var scope: CoroutineScope
    val owners = mutableMapOf<NavigationEntryId, AdoptionOwner>()
    val outcomes = mutableListOf<NavigationOutcome>()
    private var operation = 0

    fun request(source: NavigationEntryId, command: NavigationOperation, address: NavigationHostId = identity) =
        NavigationRequest(
            NavigationRequestIdentity(
                NavigationEntryAddress(address, source),
                NavigationOperationId("operation-$index-${++operation}")
            ),
            command
        )
}

/** Caller-owned stacks/decorators remain composed; only the selected tab renders a NavDisplay. */
@OptIn(ExperimentalTestApi::class)
internal class AndroidNav3RootAdoptionFixture(private val compose: ComposeContentTestRule, count: Int = 1) {
    val tabs = List(count, ::AdoptionTab)
    private var selected by mutableIntStateOf(0)

    fun mount() {
        compose.setContent {
            val lifecycle = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            tabs.forEach { tab ->
                key(tab.index) {
                    tab.lifecycle = lifecycle
                    tab.scope = scope
                    val host = remember(tab.stack, tab.identity) {
                        AndroidNav3NavigationHost(
                            tab.identity,
                            tab.stack,
                            lifecycle,
                            scope,
                            tab.outcomes::add,
                            { it.entry },
                            ::AdoptionKey
                        )
                    }
                    tab.host = host
                    val entries = rememberDecoratedNavEntries(
                        entries = host.entries { actual -> Entry(tab, actual) },
                        entryDecorators = listOf(
                            rememberSaveableStateHolderNavEntryDecorator(),
                            rememberViewModelStoreNavEntryDecorator()
                        )
                    )
                    if (selected == tab.index) NavDisplay(entries = entries, onBack = host::onBack)
                    DisposableEffect(host) { onDispose { host.retire() } }
                }
            }
        }
        compose.onNodeWithText("Root 0 count 0").assertIsDisplayed()
    }

    fun select(index: Int) {
        compose.runOnIdle { selected = index }
        compose.waitForIdle()
    }

    fun push(tab: AdoptionTab, entry: NavigationEntry) {
        compose.runOnIdle { tab.host.execute(tab.request(tab.stack.last().entry.id, NavigationOperation.Push(entry))) }
        compose.onNodeWithText(if (entry == tab.detail) "Original detail ${tab.index}" else "Detail child ${tab.index}")
            .assertIsDisplayed()
    }

    fun pop(tab: AdoptionTab, parent: NavigationEntryId) {
        compose.runOnIdle { tab.host.execute(tab.request(tab.stack.last().entry.id, NavigationOperation.Pop(parent))) }
        compose.waitForIdle()
    }

    @Composable
    private fun Entry(tab: AdoptionTab, actual: AdoptionKey) {
        val store = checkNotNull(LocalViewModelStoreOwner.current)
        val model = viewModel { AdoptionModel() }
        SideEffect { tab.owners[actual.entry.id] = AdoptionOwner(actual, store, model) }
        if (actual.entry.id == tab.root.id) {
            var count by rememberSaveable { mutableIntStateOf(0) }
            Column {
                Text("Root ${tab.index} count $count")
                Button(onClick = { count++ }) { Text("Increment root") }
            }
        } else {
            var draft by rememberSaveable { mutableStateOf("Initial draft ${tab.index}") }
            Column {
                Text(
                    if (actual.entry.id == tab.detail.id) "Original detail ${tab.index}" else "Detail child ${tab.index}"
                )
                OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text("Draft title") })
            }
        }
    }
}
