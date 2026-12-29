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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.navigation.CobraPage
import cobra.navigation.CobraToolbar
import cobra.navigation.CobraToolbarAction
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

    /** Same short setup with Kotlin-described native navigation bar buttons (`--toolbar`). */
    fun toolbarPage(destination: String, open: (String) -> Unit, close: () -> Unit): CobraPage = when (destination) {
        "recipes" -> CobraPage(
            toolbar = CobraToolbar(
                title = "Recipes",
                actions = listOf(
                    CobraToolbarAction(
                        id = "add",
                        label = "Add",
                        systemImage = "plus",
                        onClick = { open("edit/New recipe") },
                    ),
                ),
            ),
            controller = screen { RecipeList(null, isLong = false, onSelect = { open("edit/$it") }) },
        )
        "settings" -> {
            var infoShown by mutableStateOf(false)
            CobraPage(
                toolbar = CobraToolbar(
                    title = "Settings",
                    actions = listOf(
                        CobraToolbarAction(
                            id = "about",
                            label = "About",
                            systemImage = "info.circle",
                            onClick = { infoShown = !infoShown },
                        ),
                    ),
                ),
                controller = screen {
                    Column(Modifier.padding(16.dp)) {
                        Text("Settings")
                        if (infoShown) Text("Cobra UI short setup", Modifier.padding(top = 8.dp))
                    }
                },
            )
        }
        else -> editToolbarPage(destination.removePrefix("edit/"), close)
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

    private fun editToolbarPage(recipe: String, close: () -> Unit): CobraPage {
        var note by mutableStateOf("")
        var saving by mutableStateOf(false)
        var asks by mutableStateOf(false)
        lateinit var toolbar: CobraToolbar

        fun syncToolbar() {
            toolbar.actions = listOf(
                CobraToolbarAction(
                    id = "save",
                    label = "Save",
                    enabled = note.isNotBlank() && !saving,
                    busy = saving,
                    busyLabel = "Saving",
                    onClick = { saving = true },
                ),
            )
        }

        toolbar = CobraToolbar(
            title = recipe,
            actions = listOf(
                CobraToolbarAction(
                    id = "save",
                    label = "Save",
                    enabled = false,
                    busy = false,
                    busyLabel = "Saving",
                    onClick = { saving = true },
                ),
            ),
        )
        return CobraPage(
            toolbar = toolbar,
            controller = screen {
                val currentNote = note
                val currentSaving = saving
                SideEffect {
                    // Keeps toolbar action enabled/busy state synchronised with Compose state.
                    if (toolbar.actions.singleOrNull()?.let { it.enabled == (currentNote.isNotBlank() && !currentSaving) && it.busy == currentSaving } != true) {
                        syncToolbar()
                    }
                }
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = currentNote,
                        onValueChange = { note = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Your note") },
                        enabled = !currentSaving,
                        singleLine = true,
                    )
                    if (currentSaving) {
                        Text("Saving note…", Modifier.padding(top = 16.dp))
                        Button(
                            onClick = {
                                saving = false
                                close()
                            },
                            modifier = Modifier.padding(top = 8.dp),
                        ) { Text("Finish saving") }
                    }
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
            mayClose = { note.isEmpty() && !saving },
            askToClose = { asks = true },
        )
    }

    private fun screen(content: @Composable () -> Unit): UIViewController = createCobraUIContentController {
        MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) { content() } }
        }
    }
}
