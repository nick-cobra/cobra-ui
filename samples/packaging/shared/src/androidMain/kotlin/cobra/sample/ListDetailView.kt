package cobra.sample

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import cobra.navigation.CobraListDetail
import cobra.navigation.CobraListDetailHost
import cobra.navigation.NavigationContextId
import cobra.navigation.NavigationDestinationKey
import cobra.navigation.NavigationEntry
import cobra.navigation.NavigationEntryAddress
import cobra.navigation.NavigationEntryId
import cobra.navigation.NavigationHostId
import cobra.navigation.NavigationMountId
import cobra.navigation.NavigationOperation
import cobra.navigation.NavigationOperationId
import cobra.navigation.NavigationRequest
import cobra.navigation.NavigationRequestIdentity
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.createCobraUIContentView
import java.util.UUID

private data class RecipeKey(val entry: NavigationEntry) : NavKey

private val recipesRoot = NavigationEntry(NavigationEntryId("recipes"), NavigationDestinationKey("Recipes"), null)

/** Keeps the open pages over a new activity. */
private val recipeStackSaver = listSaver<NavBackStack<RecipeKey>, String>(
    save = { stack -> stack.flatMap { listOf(it.entry.id.value, it.entry.destination.value, it.entry.parentId?.value.orEmpty()) } },
    restore = { saved ->
        NavBackStack(*saved.chunked(3).map { (id, destination, parent) ->
            RecipeKey(NavigationEntry(NavigationEntryId(id), NavigationDestinationKey(destination),
                parent.ifEmpty { null }?.let(::NavigationEntryId)))
        }.toTypedArray())
    },
)

/** Recipes beside the open one, or one of them at a time in a narrow window. */
fun createListDetailView(context: Context) = createCobraUIContentView(context) {
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface { Recipes() }
    }
}

@Composable
private fun Recipes() {
    val stack = rememberSaveable(saver = recipeStackSaver) { NavBackStack(RecipeKey(recipesRoot)) }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var comment by rememberSaveable { mutableStateOf("") }
    var answer by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val host = remember(stack) {
        CobraListDetailHost(
            identity = NavigationHostId(NavigationContextId("recipes"), NavigationMountId(UUID.randomUUID().toString())),
            backStack = stack, owner = owner, scope = scope, resolve = { it.entry }, key = ::RecipeKey,
            mayLeaveDetail = { _, reply -> if (comment.isEmpty()) reply(true) else answer = reply },
            onSelectionChange = { comment = "" },
        )
    }
    DisposableEffect(host) { onDispose { host.retire() } }
    fun perform(source: NavigationEntry, operation: NavigationOperation) = host.navigation.execute(NavigationRequest(
        NavigationRequestIdentity(NavigationEntryAddress(host.navigation.identity, source.id),
            NavigationOperationId(UUID.randomUUID().toString())),
        operation,
    ))

    CobraListDetail(host, emptyDetail = { NoRecipe() }) { key ->
        val entry = key.entry
        val recipe = host.selection?.destination?.value.orEmpty()
        fun close() = perform(entry, NavigationOperation.Pop(requireNotNull(entry.parentId)))
        when {
            entry == recipesRoot -> RecipePage("Recipes", null) {
                RecipeList(host.selection?.destination?.value, isLong = false) { host.select(NavigationDestinationKey(it)) }
            }
            entry.parentId == recipesRoot.id -> {
                fun back() = if (comment.isEmpty()) close() else answer = { if (it) close() }
                // Beside the list, Back does not close the recipe, so there is nothing to ask.
                BackHandler(enabled = !host.showsListAndDetail && comment.isNotEmpty() && stack.last() == key, onBack = ::back)
                RecipePage(entry.destination.value, if (host.showsListAndDetail) null else ::back) {
                    RecipeDetail(entry.destination.value, onComment = { comment = it }, onOpenHistory = {
                        perform(entry, NavigationOperation.Push(NavigationEntry(
                            NavigationEntryId(UUID.randomUUID().toString()), NavigationDestinationKey("Earlier versions"), entry.id)))
                    })
                }
            }
            else -> RecipePage(entry.destination.value, ::close) { RecipeHistory(recipe) }
        }
    }
    answer?.let { reply ->
        fun finish(discard: Boolean) { answer = null; reply(discard) }
        NativeAlertDialog(
            title = "Discard your comment?",
            text = "It has not been saved.",
            confirm = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive) { finish(true) },
            dismiss = NativeDialogAction("Keep editing", NativeDialogActionStyle.Cancel) { finish(false) },
            onDismissRequest = { finish(false) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecipePage(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = { if (onBack != null) TextButton(onBack) { Text("Back") } })
    }) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) { content() }
    }
}
