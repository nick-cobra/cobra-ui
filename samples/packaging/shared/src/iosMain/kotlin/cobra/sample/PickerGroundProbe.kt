package cobra.sample

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import cobra.ui.CobraTheme
import cobra.ui.NativeDatePickerContent
import cobra.ui.NativeDatePickerSheet
import cobra.ui.NativeDismissResult
import cobra.ui.NativePickerLabels
import cobra.ui.NativeSheet
import cobra.ui.NativeSheetBackground
import cobra.ui.NativeStepSheet
import cobra.ui.NativeTimePickerContent
import cobra.ui.NativeTimePickerSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import platform.UIKit.UIView
import platform.UIKit.UIViewController

public enum class PickerGroundPlace { DateSheet, DateClearSheet, DateLongTitleSheet, TimeSheet, DateStep, TimeStep, OwnView, MaterialSheet, CloseSheet, MaterialCloseSheet }

/** Opens one UIKit view in a sheet or step, so that a test can compare its ground, or that of the bar, with the colour around it. */
public class PickerGroundProbe(private val place: PickerGroundPlace, private val usesCobraTheme: Boolean) {
    /** An app's own view, clear like the pickers. */
    public val ownView: UIView = UIView()
    private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

    /** The day of 2026 that a date picker opens with. */
    public var month: Int = 8
    public var day: Int = 14
    private val date get() = LocalDate(2026, month, day)
    private val time = LocalTime(18, 30)

    public fun createPage(): UIViewController = createCobraUIContentController {
        val environment = rememberNativePresentationEnvironment { body -> Theme { body() } }
        when (place) {
            PickerGroundPlace.DateSheet ->
                NativeDatePickerSheet("Date", date, environment, labels, onPicked = {}, onDismissRequest = {})
            PickerGroundPlace.DateClearSheet -> NativeDatePickerSheet(
                "Date", date, environment, labels, clearActionLabel = "Clear", onClear = {}, onPicked = {}, onDismissRequest = {},
            )
            PickerGroundPlace.DateLongTitleSheet -> NativeDatePickerSheet(
                "Last day to register for the season", date, environment, labels, onPicked = {}, onDismissRequest = {},
            )
            PickerGroundPlace.TimeSheet ->
                NativeTimePickerSheet("Time", time, environment, labels, onPicked = {}, onDismissRequest = {})
            PickerGroundPlace.DateStep, PickerGroundPlace.TimeStep -> NativeStepSheet(
                steps = listOf(place),
                onBackRequested = {},
                onDismissRequest = { NativeDismissResult.Refused },
                stepTitle = { it.name },
                dismissButtonTitle = "Close",
                environment = environment,
            ) { step ->
                if (step == PickerGroundPlace.DateStep) {
                    NativeDatePickerContent(date, labels, onPicked = {})
                } else {
                    NativeTimePickerContent(time, labels, onPicked = {})
                }
            }
            PickerGroundPlace.OwnView -> NativeSheet({}, environment) { OwnView() }
            PickerGroundPlace.MaterialSheet ->
                NativeSheet({}, environment, background = NativeSheetBackground.SystemMaterial) { OwnView() }
            PickerGroundPlace.CloseSheet -> NativeSheet({}, environment, dismissButtonTitle = "Close") { Form() }
            PickerGroundPlace.MaterialCloseSheet -> NativeSheet(
                onDismissRequest = {},
                environment = environment,
                dismissButtonTitle = "Close",
                background = NativeSheetBackground.SystemMaterial,
            ) { OwnView() }
        }
    }

    @Composable
    private fun OwnView() {
        Box(Modifier.padding(24.dp)) { UIKitView(factory = { ownView }, modifier = Modifier.size(120.dp)) }
    }

    @Composable
    private fun Form() {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("New player", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField("", {}, label = { Text("Name") })
            Button({}) { Text("Save") }
        }
    }

    /** Material's own colours for a sheet are neither black nor white. */
    @Composable
    private fun Theme(body: @Composable () -> Unit) {
        if (usesCobraTheme) {
            CobraTheme { body() }
        } else {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) { body() }
        }
    }
}
