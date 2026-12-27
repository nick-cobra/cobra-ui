package cobra.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cobra.ui.CobraTheme
import cobra.ui.NativeDatePickerSheet
import cobra.ui.NativeDismissResult
import cobra.ui.NativePickerLabels
import cobra.ui.NativeSheet
import cobra.ui.NativeStepSheet
import cobra.ui.NativeTimePickerSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import platform.UIKit.UIViewController

private val Recoloured = Color(0xFFC000C0)

/**
 * A page that opens a [surface] at once: "sheet", "steps", "date" or "time". Its [theme] is "cobra" or "material".
 * The surface gets that theme from the library, or from an environment of the app that repeats it if [repeatsTheme].
 * [changeSystem] runs for a button in the sheet and in the step. Another one gives the page [Recoloured] as its colour.
 */
public fun createThemedSheetPage(
    surface: String,
    theme: String,
    repeatsTheme: Boolean,
    changeSystem: () -> Unit,
): UIViewController = createCobraUIContentController {
    var recoloured by remember { mutableStateOf(false) }
    PageTheme(theme, recoloured) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(24.dp)) { Button(onClick = {}) { Text("On the page") } }
        }
        var open by remember { mutableStateOf(true) }
        val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")
        val environment = if (repeatsTheme) {
            rememberNativePresentationEnvironment { PageTheme(theme, recoloured, it) }
        } else {
            rememberNativePresentationEnvironment()
        }
        if (open) when (surface) {
            "sheet" -> if (repeatsTheme) {
                NativeSheet(onDismissRequest = { open = false }, environment = environment) { ThemedForm(changeSystem) { recoloured = true } }
            } else {
                NativeSheet(onDismissRequest = { open = false }) { ThemedForm(changeSystem) { recoloured = true } }
            }
            "steps" -> if (repeatsTheme) {
                NativeStepSheet(
                    steps = listOf("First", "Second"),
                    onBackRequested = {},
                    onDismissRequest = { open = false; NativeDismissResult.Accepted },
                    stepTitle = { it },
                    dismissButtonTitle = "Close",
                    environment = environment,
                ) { ThemedForm(changeSystem) { recoloured = true } }
            } else {
                NativeStepSheet(
                    steps = listOf("First", "Second"),
                    onBackRequested = {},
                    onDismissRequest = { open = false; NativeDismissResult.Accepted },
                    stepTitle = { it },
                    dismissButtonTitle = "Close",
                ) { ThemedForm(changeSystem) { recoloured = true } }
            }
            "date" -> NativeDatePickerSheet(
                title = "Due date", initial = LocalDate(2026, 12, 28), environment = environment, labels = labels,
                onPicked = { open = false }, onDismissRequest = { open = false },
            )
            "time" -> NativeTimePickerSheet(
                title = "Start", initial = LocalTime(18, 5), environment = environment, labels = labels,
                onPicked = { open = false }, onDismissRequest = { open = false },
            )
            else -> error("There is no surface $surface")
        }
    }
}

@Composable
private fun PageTheme(name: String, recoloured: Boolean, content: @Composable () -> Unit) = when (name) {
    "cobra" -> CobraTheme(accent = Recoloured.takeIf { recoloured }, content = content)
    "material" -> MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) {
            darkColorScheme(primary = if (recoloured) Recoloured else Color(0xFFFFB68F), background = Color(0xFF2A1A12), surfaceContainerLow = Color(0xFF2A1A12))
        } else {
            lightColorScheme(primary = if (recoloured) Recoloured else Color(0xFF9A3F12), background = Color(0xFFFFF1EA), surfaceContainerLow = Color(0xFFFFF1EA))
        },
        typography = Typography(
            titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 28.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 19.sp),
        ),
        shapes = Shapes(medium = RoundedCornerShape(2.dp)),
        content = content,
    )
    else -> error("There is no theme $name")
}

@Composable
private fun ThemedForm(changeSystem: () -> Unit, recolour: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(16.dp)) {
        Text("In the sheet", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Name") })
        Card(Modifier.fillMaxWidth()) { Text("A card with the shapes of the page", Modifier.padding(16.dp)) }
        Button(onClick = changeSystem) { Text("Light or dark") }
        Button(onClick = recolour) { Text("Another colour") }
    }
}
