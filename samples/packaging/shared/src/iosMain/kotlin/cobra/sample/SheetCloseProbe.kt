package cobra.sample

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import cobra.ui.NativeSheet
import cobra.ui.createCobraUIContentController
import cobra.ui.rememberNativePresentationEnvironment
import platform.UIKit.UIViewController

/** What only the content of the sheet remembers. */
public class SheetDraft {
    public var text: String by mutableStateOf("")
}

/** A sheet that stays up for as long as [open] is true, so that a test decides. Close ends it only with [accepts]. */
public class SheetCloseProbe {
    public var open: Boolean by mutableStateOf(false)
    public var title: String? by mutableStateOf("Close")

    /** Whether the caller closes the sheet when it is asked to. */
    public var accepts: Boolean = false

    /** How often the library has run `onDismissRequest`. */
    public var requests: Int = 0
        private set

    /** The draft that the newest sheet remembers, and null once its content has gone. */
    public var draft: SheetDraft? = null
        private set

    public fun createScreen(): UIViewController = createCobraUIContentController {
        if (!open) return@createCobraUIContentController
        NativeSheet(
            onDismissRequest = {
                requests++
                if (accepts) open = false
            },
            environment = rememberNativePresentationEnvironment { MaterialTheme(content = it) },
            dismissButtonTitle = title,
        ) {
            val remembered = remember { SheetDraft() }
            DisposableEffect(remembered) {
                draft = remembered
                onDispose { if (draft === remembered) draft = null }
            }
            OutlinedTextField(remembered.text, { remembered.text = it }, label = { Text("Draft") })
        }
    }
}
