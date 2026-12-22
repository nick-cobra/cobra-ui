package cobra.sample

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import cobra.ui.UIKitContentSizeChangeObserver
import cobra.ui.nativePresentationAppearance
import cobra.ui.createCobraUIContentController
import platform.UIKit.UIFont
import platform.UIKit.UIFontTextStyleBody
import platform.UIKit.UIViewController

fun createPackagingTaskController(
    taskId: String,
    tasks: PackagingTaskState,
    draft: PackagingTaskDraft?,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDraftChange: () -> Unit,
): UIViewController = createCobraUIContentController {
    val platform = nativePresentationAppearance()
    PackagingTheme(dark = platform.dark) {
        TaskNavigationContent(taskId, tasks, draft, onEdit, onSave, onDiscard, onDraftChange)
    }
}

fun createPackagingGalleryController(
    state: PackagingGalleryState,
    onAppearanceChanged: () -> Unit,
    onTaskRemoved: () -> Unit,
): UIViewController = createCobraUIContentController {
    val platform = nativePresentationAppearance()
    val dark = when (state.appearance) { "Light" -> false; "Dark" -> true; else -> platform.dark }
    PackagingTheme(dark = dark) {
        GalleryContent(state, onAppearanceChanged, onTaskRemoved)
    }
}

fun createPackagingTaskListController(
    tasks: PackagingTaskState,
    confirmation: PackagingConfirmationState,
    menus: PackagingMenuState,
    onOpenTask: (String) -> Unit,
): UIViewController = createCobraUIContentController {
    val platform = nativePresentationAppearance()
    PackagingTheme(dark = platform.dark) {
        TaskListContent(tasks, menus.sort, onOpenTask)
        ConfirmationDemonstration(confirmation)
    }
}

/** The sample owns typography; the reusable controller factory supplies no application theme. */
@Composable
internal fun PackagingTheme(dark: Boolean, content: @Composable () -> Unit) {
    val controller = LocalUIViewController.current
    val revision = remember { mutableIntStateOf(0) }
    DisposableEffect(controller) {
        val stop = UIKitContentSizeChangeObserver.observe { revision.intValue += 1 }
        onDispose(stop)
    }
    val bodySize = remember(controller, revision.intValue) {
        UIFont.preferredFontForTextStyle(
            style = UIFontTextStyleBody,
            compatibleWithTraitCollection = controller.traitCollection,
        ).pointSize.toFloat()
    }
    PackagingPresentationTheme(
        colours = if (dark) darkColorScheme() else lightColorScheme(),
        fontScale = bodySize / 17f,
        content = content,
    )
}
