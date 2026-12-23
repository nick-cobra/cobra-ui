package cobra.sample

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import cobra.ui.NativeDismissResult
import cobra.ui.NativeSheet
import cobra.ui.NativeSheetDetent
import cobra.ui.NativeStepPresentation
import cobra.ui.NativeStepSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import platform.UIKit.UIViewController

private const val FIELDS = 20
private const val NOTE_LINES = 80

/**
 * Forms that a UI test opens to see where they are while the keyboard is up. [container] is "page", "padded-page",
 * "sheet", "steps" or "full-screen", which is a step flow too.
 * A form holds a field with long notes if [tall], or else a list of short fields. "page" has one short field.
 */
public fun createKeyboardForm(container: String, medium: Boolean, tall: Boolean): UIViewController =
    if (container == "padded-page") createPaddedPage(tall) else createCobraUIContentController {
        MaterialTheme {
            val detent = if (medium) NativeSheetDetent.Medium else NativeSheetDetent.Large
            var open by remember { mutableStateOf(true) }
            when (container) {
                "page" -> LowField()
                "sheet" -> if (open) {
                    NativeSheet(
                        onDismissRequest = { open = false },
                        environment = rememberNativePresentationEnvironment { MaterialTheme(content = it) },
                        detent = detent,
                    ) { SheetForm(tall) }
                }
                "steps", "full-screen" -> NativeStepSheet(
                    steps = listOf("Form"),
                    onBackRequested = {},
                    stepTitle = { it },
                    onDismissRequest = { open = false; NativeDismissResult.Accepted },
                    dismissButtonTitle = "Close",
                    environment = rememberNativePresentationEnvironment { MaterialTheme(content = it) },
                    presentation = if (container == "steps") NativeStepPresentation.Sheet(detent) else NativeStepPresentation.FullScreen,
                    presented = open,
                    onDismissed = {},
                ) { SheetForm(tall) }
                else -> error("There is no container $container")
            }
            if (!open) Text("The form is closed", Modifier.safeDrawingPadding())
        }
    }

/** A page that ends at the keyboard itself, made as the documentation of [createCobraUIContentController] says. */
@OptIn(ExperimentalComposeUiApi::class)
private fun createPaddedPage(tall: Boolean): UIViewController =
    ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
        MaterialTheme { Box(Modifier.safeDrawingPadding()) { SheetForm(tall) } }
    }

/** A page that does nothing about the keyboard, with a field where the keyboard appears. */
@Composable
private fun LowField() = Box(Modifier.fillMaxSize().systemBarsPadding(), Alignment.BottomCenter) { Field("Field 1", "") }

/** The two lines of text do not scroll, so they show where the content begins and ends. */
@Composable
private fun SheetForm(tall: Boolean) = Column(Modifier.fillMaxSize()) {
    Text("Start of the form")
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        if (tall) {
            Field("Notes", List(NOTE_LINES) { "Line ${it + 1}" }.joinToString("\n"), singleLine = false)
        } else {
            repeat(FIELDS) { Field("Field ${it + 1}", "") }
        }
    }
    Text("End of the form")
}

@Composable
private fun Field(label: String, initial: String, singleLine: Boolean = true) {
    var text by remember { mutableStateOf(initial) }
    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine)
}
