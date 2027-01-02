package cobra.sample

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import cobra.ui.CobraThemeFromMaterial
import cobra.ui.createCobraUIContentView

@OptIn(ExperimentalMaterial3Api::class)
fun createSettingsSectionView(context: Context, showStatus: Boolean = false) = createCobraUIContentView(context) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = scheme) {
        CobraThemeFromMaterial {
            val state = remember { ListSectionDemonstrationState() }
            Scaffold(
                topBar = {
                    LargeTopAppBar(title = { Text("Settings") })
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    ListSectionSettingsPage(
                        state = state,
                        showStatus = showStatus,
                        extraScrollRoom = false,
                    )
                }
            }
        }
    }
}
