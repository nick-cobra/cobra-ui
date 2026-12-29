package cobra.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.ComposeUIViewController
import cobra.ui.nativePresentationAppearance
import platform.UIKit.UITextContentTypeName
import platform.UIKit.UITextContentTypePassword
import platform.UIKit.UITextContentTypeUsername
import platform.UIKit.UIViewController

/** The app side of the trial. It owns the text, whichever form shows it. */
class TextFieldTrialDemo {
    /** Shows form B, the embedded UIKit fields, instead of form A, Compose's own. */
    var embedded: Boolean by mutableStateOf(false)
    var emailError: Boolean by mutableStateOf(false)

    // The app refuses a name with a digit in it.
    private val name = TextFieldTrialField("Name", UITextContentTypeName, imeAction = ImeAction.Next) { text ->
        text.none(Char::isDigit)
    }

    // AutoFill pairs a saved password with a username field, even when the username is an email address.
    private val email = TextFieldTrialField("Email", UITextContentTypeUsername, KeyboardType.Email, ImeAction.Next)
    private val password =
        TextFieldTrialField("Password", UITextContentTypePassword, KeyboardType.Password, ImeAction.Done)

    // Return starts a new line here, so this field has no Next or Done.
    private val notes = TextFieldTrialField("Notes", contentType = null, lines = 3)

    internal val fields = listOf(name, email, password, notes)

    fun capitaliseName() {
        name.change(name.text.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } })
    }

    fun text(label: String): String = field(label).text

    /** Where the app's own state says the cursor is. */
    fun cursor(label: String): Int = field(label).state.selection.start

    /**
     * What the field last answered its parent, in pixels: minimum and maximum width, minimum and maximum
     * height, then the height it was given.
     */
    fun sizes(label: String): List<Int> = field(label).sizes

    internal fun error(field: TextFieldTrialField): String? =
        "Enter an email address".takeIf { emailError && field === email }

    private fun field(label: String) = fields.first { it.label == label }
}

internal class TextFieldTrialField(
    val label: String,
    val contentType: String?,
    val keyboardType: KeyboardType = KeyboardType.Text,
    val imeAction: ImeAction = ImeAction.Default,
    val lines: Int = 1,
    val accepts: (String) -> Boolean = { true },
) {
    val state = TextFieldState()
    val text: String get() = state.text.toString()
    val secure: Boolean get() = keyboardType == KeyboardType.Password
    var sizes: List<Int> = emptyList()

    /** Changes the text from Kotlin and leaves the cursor at its offset. */
    fun change(text: String) {
        if (text == this.text) return
        state.edit {
            val cursor = selection
            replace(0, length, text)
            selection = TextRange(cursor.start.coerceAtMost(length), cursor.end.coerceAtMost(length))
        }
    }

    /** Compose 1.13 does not pass its `error` semantics to iOS, so both forms say the error in the label. */
    fun spokenLabel(error: String?): String = if (error == null) label else "$label. $error"
}

// The form ends at the keyboard. With Compose's default, the whole page would also move up for a covered field.
fun createTextFieldTrialController(demo: TextFieldTrialDemo): UIViewController = ComposeUIViewController(
    configure = { onFocusBehavior = OnFocusBehavior.DoNothing },
) {
    PackagingTheme(dark = nativePresentationAppearance().dark) { TextFieldTrialPage(demo) }
}

@Composable
private fun TextFieldTrialPage(demo: TextFieldTrialDemo) {
    val scroll = rememberScrollState()
    Surface(Modifier.fillMaxSize()) {
        // The safe drawing area ends at the keyboard, so the part that scrolls does too.
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(scroll).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Text field trial", style = MaterialTheme.typography.headlineSmall)
            Text(if (demo.embedded) "Form B: embedded UIKit fields" else "Form A: Compose fields")
            Button({ demo.embedded = !demo.embedded }) { Text(if (demo.embedded) "Show form A" else "Show form B") }
            Button({ demo.emailError = !demo.emailError }) {
                Text(if (demo.emailError) "Clear the email error" else "Show an email error")
            }
            Button(demo::capitaliseName) { Text("Capitalise the name") }
            if (demo.embedded) {
                EmbeddedTrialFields(demo, scroll)
            } else {
                demo.fields.forEach { ComposeTrialField(it, demo.error(it)) }
            }
            repeat(ROWS) { Text("Example row ${it + 1}", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** The label, the focus mark and the error are the same in both forms, so captures compare only the fields. */
@Composable
internal fun TrialFieldFrame(
    field: TextFieldTrialField,
    error: String?,
    focused: Boolean,
    content: @Composable (Modifier) -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // The field itself says its label and its error.
        Text(field.label, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(colours.surfaceVariant),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(if (focused) colours.primary else colours.outline))
            content(Modifier.weight(1f).recordSizes(field))
        }
        if (error != null) Text(error, Modifier.clearAndSetSemantics {}, color = colours.error)
    }
}

/** Asks for every intrinsic size, as a parent may. */
private fun Modifier.recordSizes(field: TextFieldTrialField): Modifier = layout { measurable, constraints ->
    val widths = listOf(
        measurable.minIntrinsicWidth(Constraints.Infinity), measurable.maxIntrinsicWidth(Constraints.Infinity),
    )
    val heights = listOf(
        measurable.minIntrinsicHeight(constraints.maxWidth), measurable.maxIntrinsicHeight(constraints.maxWidth),
    )
    val placeable = measurable.measure(constraints)
    field.sizes = widths + heights + placeable.height
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Form A. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ComposeTrialField(field: TextFieldTrialField, error: String?) {
    var focused by remember { mutableStateOf(false) }
    val keyboard = remember(field) {
        KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = field.keyboardType,
            imeAction = field.imeAction,
            platformImeOptions = PlatformImeOptions {
                usingNativeTextInput(true)
                field.contentType?.let { textContentType(it) }
            },
        )
    }
    val filter = remember(field) {
        InputTransformation { if (!field.accepts(asCharSequence().toString())) revertAllChanges() }
    }
    val decorator = TextFieldDecorator { text ->
        Box(Modifier.heightIn(min = 44.dp).padding(vertical = 11.dp)) { text() }
    }
    val style = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = TRIAL_FONT_SIZE.sp)
    val cursor = SolidColor(MaterialTheme.colorScheme.primary)
    TrialFieldFrame(field, error, focused) { modifier ->
        val fieldModifier = modifier.onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = field.spokenLabel(error) }
        if (field.secure) {
            BasicSecureTextField(
                state = field.state, modifier = fieldModifier, inputTransformation = filter, textStyle = style,
                keyboardOptions = keyboard, cursorBrush = cursor, decorator = decorator,
            )
        } else {
            BasicTextField(
                state = field.state, modifier = fieldModifier, inputTransformation = filter, textStyle = style,
                keyboardOptions = keyboard, cursorBrush = cursor, decorator = decorator,
                lineLimits = if (field.lines == 1) {
                    TextFieldLineLimits.SingleLine
                } else {
                    TextFieldLineLimits.MultiLine(minHeightInLines = field.lines)
                },
            )
        }
    }
}

internal const val TRIAL_FONT_SIZE = 17
private const val ROWS = 40
