package cobra.sample

import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private val recipes = listOf("Apple cake", "Bean soup", "Carrot salad", "Dumplings", "Egg curry")
private var pagesMade = 0

@Composable
internal fun RecipeList(selected: String?, isLong: Boolean, onSelect: (String) -> Unit) {
    val rows = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().testTag("list from ${rows.firstVisibleItemIndex + 1}"), rows) {
        items(if (isLong) recipes + (1..40).map { "Soup $it" } else recipes) { recipe ->
            val isSelected = selected == recipe
            ListItem(
                headlineContent = { Text(recipe) },
                supportingContent = { Text("Serves four") },
                colors = ListItemDefaults.colors(
                    containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.selectable(isSelected) { onSelect(recipe) }
            )
        }
    }
}

/** On iOS a page that is made again has no saved state, so it loses its comment and its place in the steps. */
@Composable
internal fun RecipeDetail(recipe: String, onComment: (String) -> Unit, onOpenHistory: () -> Unit) {
    val number = remember { ++pagesMade }
    var comment by rememberSaveable { mutableStateOf("") }
    val steps = rememberLazyListState()
    // A restored comment is news for the app.
    LaunchedEffect(Unit) { if (comment.isNotEmpty()) onComment(comment) }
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

@Composable
internal fun RecipeHistory(recipe: String) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(listOf("Third", "Second", "First")) { version ->
            ListItem(headlineContent = { Text("$version version") }, supportingContent = { Text(recipe) })
        }
    }
}

@Composable
internal fun NoRecipe() {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Text("Choose a recipe", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
