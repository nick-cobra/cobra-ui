package cobra.reference

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Scrolls inside the space the bars and the keyboard leave, so every field and button is reachable. */
@Composable
internal fun FormColumn(content: @Composable ColumnScope.() -> Unit) {
    val focus = LocalFocusManager.current
    Column(
        // A tap beside the fields closes the keyboard, which covers the tabs on iOS.
        Modifier.fillMaxSize().pointerInput(focus) { detectTapGestures { focus.clearFocus() } }
            .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

/** The button that starts an operation, with that operation's hint or error and its progress beside it. */
@Composable
internal fun SubmitButton(
    label: String,
    runningLabel: String,
    hint: String,
    isRunning: Boolean,
    error: String?,
    isEnabled: Boolean = !isRunning,
    onClick: () -> Unit,
) {
    val visibility = remember { BringIntoViewRequester() }
    LaunchedEffect(error) { if (error != null) visibility.bringIntoView() }
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(visibility), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // The error replaces the hint in one element. VoiceOver keeps the order it has already read, so it
        // would announce an element that was just added but then skip it.
        Text(
            error ?: hint,
            if (error == null) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (error == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        Button(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = isEnabled) {
            if (isRunning) {
                CircularProgressIndicator(
                    Modifier.padding(end = 12.dp).size(20.dp).clearAndSetSemantics {},
                    color = LocalContentColor.current, strokeWidth = 2.dp,
                )
            }
            Text(if (isRunning) runningLabel else label)
        }
    }
}

/** An action beside the main one. It keeps the theme's action colour, so it does not look disabled. */
@Composable
internal fun SecondaryButton(label: String, isEnabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = isEnabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
    ) { Text(label) }
}
