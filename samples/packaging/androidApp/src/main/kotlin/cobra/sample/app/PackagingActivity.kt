package cobra.sample.app

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import cobra.sample.createBrandThemeView
import cobra.sample.createListDetailView
import cobra.sample.createPackagingView
import cobra.sample.createSettingsSectionView

class PackagingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val showsListDetail = intent.getBooleanExtra("list-detail", false)
        val showsBrandTheme = intent.getBooleanExtra("brand-theme", false)
        val showsSettings = intent.getBooleanExtra("settings-section", false)
        val overlay = intent.getStringExtra("brand-overlay")
        setContentView(
            when {
                showsBrandTheme -> createBrandThemeView(this, initialOverlay = overlay)
                showsListDetail -> createListDetailView(this)
                showsSettings -> createSettingsSectionView(this)
                else -> createPackagingView(this)
            },
        )
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

}
