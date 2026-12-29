package cobra.sample

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import cobra.ui.NativeMenuAnchor
import cobra.ui.NativeMenuItem
import cobra.ui.createCobraUIContentController
import platform.UIKit.UIViewController

/** Hosted XCTest measures the real interop overlay alongside a weighted sibling. */
class MenuControllerProbe {
    var anchorWidth: Double = 0.0
        private set
    var siblingWidth: Double = 0.0
        private set
    var hasActions by mutableStateOf(true)
    var expandedEvents: List<String> = emptyList()
        private set

    fun createController(): UIViewController = createCobraUIContentController {
        val density = LocalDensity.current.density
        MaterialTheme {
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.width(280.dp)) {
                    Text(
                        "Sibling keeps its width",
                        Modifier.weight(1f).onGloballyPositioned { siblingWidth = (it.size.width / density).toDouble() },
                    )
                    NativeMenuAnchor(
                        contentDescription = "Probe actions",
                        items = if (hasActions) listOf(NativeMenuItem("Open", {}, id = "open")) else emptyList(),
                        selectedIndicator = { Text("✓") },
                        onExpandedChange = { expandedEvents += if (it) "opened" else "closed" },
                        nativeAccessibilityEnabled = true,
                        modifier = Modifier.size(48.dp).onGloballyPositioned { anchorWidth = (it.size.width / density).toDouble() },
                    ) {
                        Box(Modifier.size(48.dp).clearAndSetSemantics {}) { Text("Menu") }
                    }
                }
            }
        }
    }
}

/** Hosts the actual sample menu and its receiving state, without substituting its trigger. */
class PackagingMenuControllerProbe {
    val state = PackagingMenuState()

    fun createController(): UIViewController = createCobraUIContentController {
        MaterialTheme {
            Column { MenuDemonstration(state) }
        }
    }
}
