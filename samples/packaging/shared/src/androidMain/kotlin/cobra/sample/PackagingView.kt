package cobra.sample

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import cobra.navigation.AndroidNav3NavigationHost
import cobra.navigation.NavigationContextId
import cobra.navigation.NavigationDestinationKey
import cobra.navigation.NavigationEntry
import cobra.navigation.NavigationEntryAddress
import cobra.navigation.NavigationEntryId
import cobra.navigation.NavigationHostId
import cobra.navigation.NavigationMountId
import cobra.navigation.NavigationOperation
import cobra.navigation.NavigationOperationId
import cobra.navigation.NavigationOutcome
import cobra.navigation.NavigationRequest
import cobra.navigation.NavigationRequestIdentity
import cobra.navigation.NavigationTabKey
import cobra.ui.createCobraUIContentView
import cobra.ui.nativePresentationAppearance
import kotlinx.coroutines.flow.collect
import java.util.UUID

internal val SampleEditorSaveAction = SemanticsPropertyKey<() -> Unit>("SampleEditorSaveAction")

private data class TaskKey(val entry: NavigationEntry) : NavKey
private class TaskDraftModel(val draft: PackagingTaskDraft) : ViewModel()
private val nav3TasksRoot = NavigationEntry(NavigationEntryId("tasks"), NavigationDestinationKey("tasks"), null)

/** Independent consumer whose Tasks entries own drafts and whose local data owns saved values. */
@OptIn(ExperimentalMaterial3Api::class)
fun createPackagingView(
    context: Context,
    tasks: PackagingTaskState = PackagingTaskState(),
    onNavigationOutcome: (NavigationOutcome) -> Unit = {},
) = createCobraUIContentView(context) {
    val stack = remember { NavBackStack(TaskKey(nav3TasksRoot)) }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var mountId by remember { mutableStateOf(NavigationMountId(UUID.randomUUID().toString())) }
    val host = remember(stack, mountId) {
        AndroidNav3NavigationHost(
            NavigationHostId(NavigationContextId("local-tasks"), mountId,
                NavigationTabKey("tasks")),
            stack, owner, scope, onNavigationOutcome, { it.entry }, ::TaskKey,
        )
    }
    val gallery = remember(tasks) { PackagingGalleryState(tasks) }
    var selectedTab by remember { mutableStateOf("gallery") }
    fun showGallery() {
        host.retire()
        selectedTab = "gallery"
        mountId = NavigationMountId(UUID.randomUUID().toString())
    }
    fun showTasks() {
        if (stack.drop(1).any { !tasks.contains(it.entry.destination.value.substringAfter('/')) }) {
            host.retire()
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
            mountId = NavigationMountId(UUID.randomUUID().toString())
        }
        selectedTab = "tasks"
    }
    BackHandler(enabled = selectedTab == "tasks" && stack.size == 1, onBack = ::showGallery)
    val appearance = nativePresentationAppearance()
    val dark = when (gallery.appearance) { "Light" -> false; "Dark" -> true; else -> appearance.dark }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        // Decorator owners survive a tab switch; only actual removed entry lifetimes are cleared.
        val entries = rememberDecoratedNavEntries(entries = host.entries { key ->
            val entry = key.entry
            val source = NavigationEntryAddress(host.identity, entry.id)
            when {
                entry == nav3TasksRoot -> TaskListContent(tasks, gallery.menus.sort) { taskId ->
                    host.perform(source, NavigationOperation.Push(NavigationEntry(
                        NavigationEntryId("detail-${UUID.randomUUID()}"), NavigationDestinationKey("detail/$taskId"), entry.id,
                    )))
                }
                entry.destination.value.startsWith("detail/") -> {
                    val taskId = entry.destination.value.substringAfter('/')
                    Scaffold(topBar = {
                        TopAppBar(title = { Text("Task detail") }, navigationIcon = {
                            TextButton(onClick = { host.perform(source, NavigationOperation.Pop(requireNotNull(entry.parentId))) }) {
                                Text("Back")
                            }
                        })
                    }) { padding ->
                        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                            TaskNavigationContent(taskId, tasks, null, onEdit = {
                                host.perform(source, NavigationOperation.Push(NavigationEntry(
                                    NavigationEntryId("editor-${UUID.randomUUID()}"),
                                    NavigationDestinationKey("editor/$taskId"), entry.id,
                                )))
                            }, onSave = {}, onDiscard = {}, onDraftChange = {})
                        }
                    }
                }
                else -> Nav3TaskEditor(key, stack.lastOrNull() == key, host, tasks)
            }
        }, entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()))
        Scaffold(bottomBar = {
            NavigationBar {
                for (tab in listOf("gallery", "tasks")) {
                    NavigationBarItem(selected = selectedTab == tab, onClick = {
                        if (tab != selectedTab) {
                            if (tab == "gallery") showGallery() else showTasks()
                        }
                    },
                        icon = { Text(if (tab == "gallery") "◫" else "☑") },
                        label = { Text(if (tab == "gallery") "Gallery" else "Tasks") })
                }
            }
        }) { padding ->
            Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                if (selectedTab == "gallery") GalleryContent(gallery, {})
                else NavDisplay(entries = entries, onBack = host::onBack)
            }
        }
    }
    DisposableEffect(host) { onDispose { host.retire() } }
}

private fun AndroidNav3NavigationHost<TaskKey>.perform(source: NavigationEntryAddress, operation: NavigationOperation) {
    execute(NavigationRequest(NavigationRequestIdentity(source, NavigationOperationId(UUID.randomUUID().toString())), operation))
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun Nav3TaskEditor(
    key: TaskKey,
    ownsEntry: Boolean,
    host: AndroidNav3NavigationHost<TaskKey>,
    tasks: PackagingTaskState,
) {
    val entry = key.entry
    val taskId = entry.destination.value.substringAfter('/')
    val draft = viewModel(key = entry.id.value) { TaskDraftModel(tasks.draft(taskId)) }.draft
    val source = NavigationEntryAddress(host.identity, entry.id)
    fun currentEditor() = host.visibleEntry == source
    fun pop() = host.perform(source, NavigationOperation.Pop(requireNotNull(entry.parentId)))
    fun back() { if (currentEditor() && draft.requestExit(tasks, deferred = false)) pop() }
    fun save() { if (currentEditor() && tasks.save(draft) && !draft.exitHeld && !draft.childOpen) pop() }
    fun discard() {
        if (currentEditor() && !draft.exitHeld && !draft.childOpen) {
            draft.confirmExit = false
            pop()
        }
    }
    // Caller policy consumes guarded exits; unguarded Back remains NavDisplay's native gesture.
    PredictiveBackHandler(enabled = ownsEntry && (draft.childOpen || draft.exitHeld || draft.isDirty(tasks))) { progress ->
        progress.collect()
        back()
    }
    Scaffold(modifier = Modifier.semantics { this[SampleEditorSaveAction] = ::save }, topBar = {
        TopAppBar(title = { Text("Edit task") }, navigationIcon = {
            TextButton(onClick = ::back) { Text("Cancel") }
        }, actions = { TextButton(onClick = ::save, enabled = draft.canSave) { Text("Save") } })
    }) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            TaskNavigationContent(taskId, tasks, draft, {}, ::save, ::discard, {})
        }
    }
}
