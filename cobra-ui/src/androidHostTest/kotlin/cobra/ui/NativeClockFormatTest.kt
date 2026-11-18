package cobra.ui

import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NativeClockFormatTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle get() = registry
    }

    @Test
    fun theDeviceClockIsReadAgainOnResume() = runComposeUiTest {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val original = Settings.System.getString(resolver, Settings.System.TIME_12_24)
        val owner = Owner()
        var uses24Hour = true
        try {
            Settings.System.putString(resolver, Settings.System.TIME_12_24, "12")
            setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    uses24Hour = rememberNativeUses24HourClock()
                }
            }
            waitForIdle()
            assertFalse(uses24Hour)

            runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
            Settings.System.putString(resolver, Settings.System.TIME_12_24, "24")
            runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
            waitForIdle()
            assertTrue(uses24Hour)
        } finally {
            Settings.System.putString(resolver, Settings.System.TIME_12_24, original)
        }
    }
}
