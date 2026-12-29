package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals

private const val CLEAR = "Clear"
private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

private enum class PickerSurface(vararg val actions: String) {
    DateDialog(labels.confirm, labels.cancel),
    DateDialogWithClear(labels.confirm, CLEAR),
    TimeDialog(labels.confirm, labels.cancel),
    DateContent(labels.confirm, CLEAR),
    TimeContent(labels.confirm),
}

/** The colours of the words on the picker's buttons. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativePickerColoursAndroidTest {
    private val day = LocalDate(2026, 8, 14)

    @Composable
    private fun Picker(surface: PickerSurface, initial: LocalDate? = day) = when (surface) {
        PickerSurface.DateDialog, PickerSurface.DateDialogWithClear -> NativeDatePickerSheet(
            title = "Date", initial = initial, environment = rememberNativePresentationEnvironment { it() }, labels = labels,
            clearActionLabel = CLEAR.takeIf { it in surface.actions }, onClear = {}.takeIf { CLEAR in surface.actions },
            onPicked = {}, onDismissRequest = {},
        )
        PickerSurface.TimeDialog -> NativeTimePickerSheet(
            title = "Time", initial = LocalTime(18, 5), environment = rememberNativePresentationEnvironment { it() },
            labels = labels, onPicked = {}, onDismissRequest = {},
        )
        PickerSurface.DateContent -> NativeDatePickerContent(
            initial = initial, labels = labels, clearActionLabel = CLEAR, onClear = {}, onPicked = {},
        )
        PickerSurface.TimeContent -> NativeTimePickerContent(initial = LocalTime(18, 5), labels = labels, onPicked = {})
    }

    private fun ComposeUiTest.labelColour(label: String): Color = textLayout(label).layoutInput.style.color

    @Test
    fun aHighContrastSchemeKeepsEveryActionReadable() {
        val unreadable = mutableListOf<String>()
        for ((name, scheme) in listOf("light" to HighContrastLight, "dark" to HighContrastDark)) {
            val surface = scheme.surfaceContainerHigh
            for (picker in PickerSurface.entries) runComposeUiTest {
                setContent { MaterialTheme(scheme) { Surface(color = surface) { Picker(picker) } } }
                for (label in picker.actions) {
                    onNodeWithText(label).assertIsEnabled()
                    val contrast = contrast(labelColour(label), surface)
                    if (contrast < 4.5f) unreadable += "$name $picker $label: $contrast"
                }
            }
        }
        assertEquals(emptyList(), unreadable)
    }

    private fun contrast(first: Color, second: Color): Float {
        val (a, b) = first.luminance() to second.luminance()
        return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
    }

    @Test
    fun actionsHaveThePrimaryColourAndADisabledConfirmIsUnchanged() {
        val wrong = mutableListOf<String>()
        for (dark in listOf(false, true)) for (accent in listOf(null, Color(0xFF0052CC))) {
            val name = "${if (dark) "dark" else "light"}, accent $accent"
            var primary = Color.Unspecified
            var disabled = Color.Unspecified
            @Composable
            fun Themed(picker: @Composable () -> Unit) = Theme(dark, accent) {
                primary = MaterialTheme.colorScheme.primary
                // The colours the buttons were given before.
                disabled = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer).disabledContentColor
                Column { picker() }
            }
            for (picker in PickerSurface.entries) runComposeUiTest {
                setContent { Themed { Picker(picker) } }
                for (label in picker.actions) {
                    onNodeWithText(label).assertIsEnabled()
                    val colour = labelColour(label)
                    if (colour != primary) wrong += "$name $picker $label: $colour instead of $primary"
                }
            }
            if (accent != null) assertEquals(accent, primary)
            for (picker in listOf(PickerSurface.DateDialog, PickerSurface.DateContent)) runComposeUiTest {
                setContent { Themed { Picker(picker, initial = null) } }
                onNodeWithText(labels.confirm).assertIsNotEnabled()
                assertEquals(disabled, labelColour(labels.confirm), "$name $picker")
            }
        }
        assertEquals(emptyList(), wrong)
    }

    /** Material's own default scheme, or the library's theme with an [accent]. */
    @Composable
    private fun Theme(dark: Boolean, accent: Color?, content: @Composable () -> Unit) = if (accent == null) {
        MaterialTheme(if (dark) darkColorScheme() else lightColorScheme(), content = content)
    } else {
        CobraTheme(darkTheme = dark, accent = accent, content = content)
    }
}
