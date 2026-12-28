package cobra.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.navigation.CobraPage
import cobra.ui.NativeAlertDialog
import cobra.ui.NativeDialogAction
import cobra.ui.NativeDialogActionStyle
import cobra.ui.createCobraUIContentController
import platform.UIKit.UIViewController

/** The pages of the short setup. The Swift file `ShortSetup.swift` asks for them by destination. */
class IosApp {
    fun page(destination: String, open: (String) -> Unit, close: () -> Unit): CobraPage = when (destination) {
        "recipes" -> CobraPage("Recipes", screen { RecipeList(null, isLong = false, onSelect = { open("edit/$it") }) })
        "settings" -> CobraPage("Settings", screen { Text("Settings", Modifier.padding(16.dp)) })
        else -> editPage(destination.removePrefix("edit/"), close)
    }

    private fun editPage(recipe: String, close: () -> Unit): CobraPage {
        var note by mutableStateOf("")
        var asks by mutableStateOf(false)
        return CobraPage(
            title = recipe,
            controller = screen {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Your note") }, singleLine = true)
                    Button(close, Modifier.padding(top = 16.dp)) { Text("Save") }
                }
                if (asks) {
                    NativeAlertDialog(
                        title = "Discard your note?",
                        text = null,
                        confirm = NativeDialogAction("Discard", NativeDialogActionStyle.Destructive) { asks = false; close() },
                        dismiss = NativeDialogAction("Keep editing", NativeDialogActionStyle.Cancel) { asks = false },
                        onDismissRequest = { asks = false }
                    )
                }
            },
            mayClose = { note.isEmpty() },
            askToClose = { asks = true }
        )
    }

    private fun screen(content: @Composable () -> Unit): UIViewController = createCobraUIContentController {
        MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) { content() } }
        }
    }
}
