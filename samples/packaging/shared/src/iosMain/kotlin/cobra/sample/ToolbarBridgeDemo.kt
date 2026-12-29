package cobra.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cobra.navigation.CobraPage
import cobra.navigation.CobraToolbar
import cobra.navigation.CobraToolbarAction
import cobra.ui.createCobraUIContentController

/**
 * Real Kotlin [CobraPage] + [CobraToolbar] fixture mounted in Swift's `CobraTabStacks` by `ToolbarTests`.
 */
class ToolbarBridgeDemo {
    var noteText: String = ""
        private set
    var shareTaps: Int = 0
        private set
    var saveTaps: Int = 0
        private set
    var replacementTaps: Int = 0
        private set

    val toolbar: CobraToolbar = CobraToolbar(
        title = "Edit recipe",
        actions = listOf(
            CobraToolbarAction(
                id = "save",
                label = "Save",
                enabled = true,
                busy = false,
                busyLabel = "Saving",
                onClick = { saveTaps++ },
            ),
        ),
    )

    fun makeEditorPage(close: () -> Unit = {}): CobraPage = CobraPage(
        toolbar = toolbar,
        controller = createCobraUIContentController {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var note by remember { mutableStateOf("") }
                    SideEffect { noteText = note }
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Recipe note") },
                            singleLine = true,
                        )
                    }
                }
            }
        },
        mayClose = { true },
        askToClose = { close() },
    )

    fun showTwoActions(unknownSaveSymbol: Boolean = false) {
        toolbar.actions = listOf(
            CobraToolbarAction(
                id = "share",
                label = "Share",
                systemImage = "square.and.arrow.up",
                enabled = true,
                busy = false,
                onClick = { shareTaps++ },
            ),
            CobraToolbarAction(
                id = "save",
                label = "Save",
                systemImage = if (unknownSaveSymbol) "not.a.real.cobra.symbol" else null,
                enabled = true,
                busy = false,
                busyLabel = "Saving",
                onClick = { saveTaps++ },
            ),
        )
    }

    fun renameTitle(nextTitle: String) {
        toolbar.title = nextTitle
    }

    fun updateSave(
        label: String = "Save",
        systemImage: String? = null,
        enabled: Boolean = true,
        busy: Boolean = false,
        busyLabel: String? = "Saving",
        useReplacementCallback: Boolean = false,
    ) {
        toolbar.actions = listOf(
            CobraToolbarAction(
                id = "save",
                label = label,
                systemImage = systemImage,
                enabled = enabled,
                busy = busy,
                busyLabel = busyLabel,
                onClick = { if (useReplacementCallback) replacementTaps++ else saveTaps++ },
            ),
        )
    }

    fun clearActions() {
        toolbar.actions = emptyList()
    }
}
