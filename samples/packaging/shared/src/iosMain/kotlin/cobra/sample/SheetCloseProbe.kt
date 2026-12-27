package cobra.sample

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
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

/** A sheet that stays up for as long as [open] is true, whatever its Close asks for, so that a test decides. */
public class SheetCloseProbe {
    public var open: Boolean by mutableStateOf(false)
    public var title: String? by mutableStateOf("Close")

    /** How often the library has run `onDismissRequest`. */
    public var requests: Int = 0
        private set

    /** The draft that the sheet on screen remembers. */
    public var draft: SheetDraft? = null
        private set

    public fun createScreen(): UIViewController = createCobraUIContentController {
        if (!open) return@createCobraUIContentController
        NativeSheet(
            onDismissRequest = { requests++ },
            environment = rememberNativePresentationEnvironment { MaterialTheme(content = it) },
            dismissButtonTitle = title,
        ) {
            val remembered = remember { SheetDraft() }
            SideEffect { draft = remembered }
            OutlinedTextField(remembered.text, { remembered.text = it }, label = { Text("Draft") })
        }
    }
}
