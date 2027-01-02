package cobra.sample

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import cobra.ui.CobraTheme
import cobra.ui.createCobraUIContentController
import platform.UIKit.UINavigationController
import platform.UIKit.UIViewController

fun createSettingsSectionController(showStatus: Boolean = true): UIViewController {
    val content = createCobraUIContentController {
        CobraTheme {
            val state = remember { ListSectionDemonstrationState() }
            ListSectionSettingsPage(
                state = state,
                showStatus = showStatus,
                extraScrollRoom = true,
                modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            )
        }
    }
    content.title = "Settings"
    return UINavigationController(rootViewController = content).apply {
        navigationBar.prefersLargeTitles = true
    }
}
