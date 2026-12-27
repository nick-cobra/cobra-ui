package cobra.sample

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cobra.navigation.NavigationActionId
import cobra.navigation.NavigationToolbarAction
import cobra.ui.createCobraUIContentController
import cobra.ui.nativePresentationAppearance
import platform.UIKit.UIViewController

/** The app side of the trial: it owns the values and describes them, and never sees a native bar. */
class ShellTrialDemo(solidBackground: Boolean) {
    var saves by mutableIntStateOf(0)
        private set

    /** Reported by the mounted page, whose field and scroll position live only in its composition. */
    var pageText: String = ""
        internal set
    var pageScroll: Int = 0
        internal set

    private val background = if (solidBackground) {
        ShellTrialBackground.Solid(ShellTrialColour(light = 0xFFFFD8A8, dark = 0xFF5A2E0C))
    } else {
        ShellTrialBackground.VerticalGradient(
            top = ShellTrialColour(light = 0xFF8FD3FF, dark = 0xFF0B3A6B),
            bottom = ShellTrialColour(light = 0xFFFFC48A, dark = 0xFF6B2F0B),
        )
    }

    val shell = ShellTrialShell(
        ShellTrialDescription(
            tabs = listOf(
                ShellTrialTab(
                    id = PLAN,
                    label = "Plan",
                    systemImage = "list.bullet",
                    title = "Weekly plan",
                    action = ShellTrialToolbarAction(
                        state = NavigationToolbarAction(NavigationActionId("save"), label = "Save"),
                        busyValue = "Saving",
                        onInvoke = { saves++ },
                    ),
                    background = background,
                ),
                ShellTrialTab(
                    id = UPDATES,
                    label = "Updates",
                    systemImage = "bell",
                    badge = 3,
                    title = "Updates",
                    background = background,
                ),
            ),
            selectedTab = PLAN,
        ),
    )

    fun changeTitle() = updateTab(PLAN) { it.copy(title = "Changed plan") }

    fun changeBadge() = updateTab(UPDATES) { it.copy(badge = it.badge + 1) }

    fun removeBadge() = updateTab(UPDATES) { it.copy(badge = 0) }

    fun toggleEnabled() = updateAction { it.copy(state = it.state.copy(enabled = !it.state.enabled)) }

    fun toggleBusy() = updateAction { it.copy(state = it.state.copy(busy = !it.state.busy)) }

    fun replaceCallback(onInvoke: () -> Unit) = updateAction { it.copy(onInvoke = onInvoke) }

    fun describeAction(id: String, label: String, onInvoke: () -> Unit) = updateAction {
        it.copy(state = NavigationToolbarAction(NavigationActionId(id), label), onInvoke = onInvoke)
    }

    private fun updateAction(change: (ShellTrialToolbarAction) -> ShellTrialToolbarAction) =
        updateTab(PLAN) { it.copy(action = it.action?.let(change)) }

    private fun updateTab(id: String, change: (ShellTrialTab) -> ShellTrialTab) = shell.update { current ->
        current.copy(tabs = current.tabs.map { if (it.id == id) change(it) else it })
    }

    internal companion object {
        const val PLAN = "plan"
        const val UPDATES = "updates"
    }
}

fun createShellTrialPage(demo: ShellTrialDemo, tabId: String): UIViewController = createCobraUIContentController {
    val dark = nativePresentationAppearance().dark
    PackagingTheme(dark = dark) {
        val background = demo.shell.description.tab(tabId)?.background
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            // The page fills its whole view, so the background is one drawing under both bars.
            Box(Modifier.fillMaxSize().then(background?.let { Modifier.background(it.brush(dark)) } ?: Modifier)) {
                val scroll = rememberScrollState()
                ReportScroll(demo.shell, tabId, scroll)
                if (tabId == ShellTrialDemo.PLAN) PlanPage(demo, scroll) else UpdatesPage(demo, scroll)
            }
        }
    }
}

private fun ShellTrialBackground.brush(dark: Boolean): Brush {
    fun ShellTrialColour.resolve() = Color(if (dark) this.dark else light)
    return when (this) {
        is ShellTrialBackground.Solid -> SolidColor(colour.resolve())
        is ShellTrialBackground.VerticalGradient -> Brush.verticalGradient(listOf(top.resolve(), bottom.resolve()))
    }
}

@Composable
private fun ReportScroll(shell: ShellTrialShell, tabId: String, scroll: ScrollState) {
    val density = LocalDensity.current.density
    val offset = scroll.value / density.toDouble()
    // The range is Int.MAX_VALUE until the first layout.
    val range = scroll.maxValue.takeIf { it != Int.MAX_VALUE }?.div(density.toDouble()) ?: 0.0
    SideEffect { shell.scrolled(tabId, offset, range) }
}

@Composable
private fun PlanPage(demo: ShellTrialDemo, scroll: ScrollState) {
    var note by remember { mutableStateOf("") }
    val offset = scroll.value
    SideEffect {
        demo.pageText = note
        demo.pageScroll = offset
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Session note") })
        Text("Save calls: ${demo.saves}")
        Button(demo::changeTitle) { Text("Change title") }
        Button(demo::changeBadge) { Text("Add to badge") }
        Button(demo::toggleEnabled) { Text("Toggle enabled") }
        Button(demo::toggleBusy) { Text("Toggle busy") }
        repeat(ROWS) { Text("Example session ${it + 1}", style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun UpdatesPage(demo: ShellTrialDemo, scroll: ScrollState) {
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(demo::removeBadge) { Text("Remove badge") }
        repeat(ROWS) { Text("Example update ${it + 1}", style = MaterialTheme.typography.titleMedium) }
    }
}

private const val ROWS = 40
