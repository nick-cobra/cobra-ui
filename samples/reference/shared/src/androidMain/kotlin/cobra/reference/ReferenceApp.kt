package cobra.reference

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import cobra.navigation.AndroidNav3NavigationHost
import cobra.navigation.NavigationContextId
import cobra.navigation.NavigationEntryAddress
import cobra.navigation.NavigationHostId
import cobra.navigation.NavigationMountId
import cobra.navigation.NavigationOperation
import cobra.navigation.NavigationOperationId
import cobra.navigation.NavigationRequest
import cobra.navigation.NavigationRequestIdentity
import cobra.navigation.NavigationTabKey
import java.util.UUID

/** Shows the state the Application holds. Recreating the activity rebuilds this from that state. */
@Composable
fun ReferenceApp(state: ReferenceState) {
    val session by state.session.collectAsState()
    ReferenceTheme {
        Surface(Modifier.fillMaxSize()) {
            when (val current = session) {
                null -> SignInScreen(state)
                else -> key(current.id) { SignedInScreens(state, current) }
            }
        }
    }
}

@Composable
private fun SignedInScreens(state: ReferenceState, session: Session) {
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val host = remember(session, owner) {
        AndroidNav3NavigationHost(
            NavigationHostId(
                NavigationContextId(session.id), NavigationMountId(UUID.randomUUID().toString()),
                NavigationTabKey("tasks"),
            ),
            session.history, owner, scope, onOutcome = {}, resolve = TaskRoute::entry, key = session::route,
        )
    }
    DisposableEffect(host) { onDispose(host::retire) }

    val entries = rememberDecoratedNavEntries(
        entries = host.entries { route -> TaskStep(state, session, host, route) },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
    )
    BackHandler(enabled = session.selectedTab == ReferenceTab.Account) { session.selectedTab = ReferenceTab.Tasks }
    Scaffold(bottomBar = {
        // The form covers the tabs, so a running save cannot be left by switching tab or signing out.
        if (session.history.last().form == null) ReferenceTabs(session)
    }) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            when (session.selectedTab) {
                ReferenceTab.Tasks -> NavDisplay(entries = entries, onBack = {
                    // Back can arrive before a change to the form has reached the step's own BackHandler.
                    val form = session.history.last().form
                    if (form == null || form.canLeave) host.onBack() else form.askToDiscard()
                })
                ReferenceTab.Account -> TitledStep("Account", onBack = null) { AccountScreen(state, session) }
            }
        }
    }
}

@Composable
private fun ReferenceTabs(session: Session) {
    NavigationBar {
        for (tab in ReferenceTab.entries) {
            NavigationBarItem(
                selected = session.selectedTab == tab, onClick = { session.selectedTab = tab },
                icon = {
                    Icon(if (tab == ReferenceTab.Tasks) ReferenceIcons.Tasks else ReferenceIcons.Account, null)
                },
                label = { Text(tab.name) },
            )
        }
    }
}

@Composable
private fun TaskStep(
    state: ReferenceState,
    session: Session,
    host: AndroidNav3NavigationHost<TaskRoute>,
    route: TaskRoute,
) {
    val address = NavigationEntryAddress(host.identity, route.entry.id)
    fun request(operation: NavigationOperation) = host.execute(NavigationRequest(
        NavigationRequestIdentity(address, NavigationOperationId(UUID.randomUUID().toString())), operation,
    ))
    fun open(destination: String, taskId: String) {
        // A tap can land just after another tab was chosen. Nothing may open behind that tab.
        if (session.selectedTab != ReferenceTab.Tasks) return
        request(NavigationOperation.Push(session.newEntry(destination, taskId, route.entry.id)))
    }
    fun close() = request(NavigationOperation.Pop(requireNotNull(route.entry.parentId)))

    val taskId = route.taskId
    val form = route.form
    when {
        taskId == null -> TitledStep("Tasks", onBack = null) {
            TaskListScreen(session, onOpen = { open(Session.DETAIL, it) })
        }
        form == null -> TitledStep("Task detail", ::close) {
            TaskDetailScreen(session, taskId, onEdit = { open(Session.EDIT, taskId) })
        }
        else -> {
            // A form that was left stays on the screen until its transition ends. Its buttons do nothing then.
            fun back() {
                if (!session.shows(form)) return
                if (form.canLeave) close() else form.askToDiscard()
            }
            BackHandler(enabled = session.history.last() === route && !form.canLeave, onBack = ::back)
            if (form.isSaved) {
                // Waits for this step to be the settled one, so a save that finished while the activity
                // was away still returns to the detail, once.
                LaunchedEffect(host) { host.visibleEntries.collect { if (it == address) close() } }
            }
            TitledStep("Edit task", ::back) {
                EditTaskScreen(
                    form, onSave = { if (session.shows(form)) state.save(session, form) },
                    onDiscard = { session.discard(form); close() },
                    onChooseDate = { if (session.shows(form)) form.chooseDate() },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TitledStep(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = {
            if (onBack != null) IconButton(onBack) { Icon(ReferenceIcons.Back, "Back") }
        })
    }) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) { content() }
    }
}
