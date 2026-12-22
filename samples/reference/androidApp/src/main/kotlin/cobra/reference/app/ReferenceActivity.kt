package cobra.reference.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import cobra.reference.ReferenceApp
import cobra.ui.createCobraUIContentView

class ReferenceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val state = (application as ReferenceApplication).state
        setContentView(createCobraUIContentView(this) { ReferenceApp(state) })
    }
}
