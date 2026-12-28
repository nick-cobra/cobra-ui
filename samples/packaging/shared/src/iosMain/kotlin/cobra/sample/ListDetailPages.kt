package cobra.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

private val recipes = listOf("Apple cake", "Bean soup", "Carrot salad", "Dumplings", "Egg curry")
private var pagesMade = 0

/** The item that the list marks. */
class ListDetailSelection {
    var recipe by mutableStateOf<String?>(null)
}

/** [isLong] adds recipes, so that a test can scroll the list. */
fun createRecipeList(selection: ListDetailSelection, isLong: Boolean, onSelect: (String) -> Unit): UIViewController = page {
    val rows = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().testTag("list from ${rows.firstVisibleItemIndex + 1}"), rows) {
        items(if (isLong) recipes + (1..40).map { "Soup $it" } else recipes) { recipe ->
            val selected = selection.recipe == recipe
            ListItem(
                headlineContent = { Text(recipe) },
                supportingContent = { Text("Serves four") },
                colors = ListItemDefaults.colors(
                    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.selectable(selected) { onSelect(recipe) }
            )
        }
    }
}

/** Plain `remember` on purpose: a page that is made again loses its comment and its place in the steps. */
fun createRecipeDetail(recipe: String, onComment: (String) -> Unit, onOpenHistory: () -> Unit): UIViewController = page {
    val number = remember { ++pagesMade }
    var comment by remember { mutableStateOf("") }
    val steps = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = comment,
            onValueChange = { comment = it; onComment(it) },
            label = { Text("Your comment") },
            modifier = Modifier.fillMaxWidth().padding(16.dp).testTag("comment")
        )
        TextButton(onOpenHistory, Modifier.padding(horizontal = 4.dp)) { Text("Earlier versions") }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("page $number, step ${steps.firstVisibleItemIndex + 1}"), steps) {
            items(60) { Text("Step ${it + 1} for $recipe", Modifier.fillMaxWidth().padding(16.dp)) }
        }
    }
}

fun createRecipeHistory(recipe: String): UIViewController = page {
    LazyColumn(Modifier.fillMaxSize()) {
        items(listOf("Third", "Second", "First")) { version ->
            ListItem(headlineContent = { Text("$version version") }, supportingContent = { Text(recipe) })
        }
    }
}

fun createNoRecipe(): UIViewController = page {
    Text("Choose a recipe", Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun page(content: @Composable BoxScope.() -> Unit): UIViewController = ComposeUIViewController {
    // The colours of UIKit's bars above the pages.
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme(surface = Color.Black) else lightColorScheme(surface = Color.White)) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}
