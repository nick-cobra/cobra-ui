package cobra.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

/** The item that the list marks. */
class ListDetailSelection {
    var recipe by mutableStateOf<String?>(null)
}

/** [isLong] adds recipes, so that a test can scroll the list. */
fun createRecipeList(selection: ListDetailSelection, isLong: Boolean, onSelect: (String) -> Unit): UIViewController =
    page { RecipeList(selection.recipe, isLong, onSelect) }

fun createRecipeDetail(recipe: String, onComment: (String) -> Unit, onOpenHistory: () -> Unit): UIViewController =
    page { RecipeDetail(recipe, onComment, onOpenHistory) }

fun createRecipeHistory(recipe: String): UIViewController = page { RecipeHistory(recipe) }

fun createNoRecipe(): UIViewController = page { NoRecipe() }

private fun page(content: @Composable () -> Unit): UIViewController = ComposeUIViewController {
    // The colours of UIKit's bars above the pages.
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme(surface = Color.Black) else lightColorScheme(surface = Color.White)) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}
