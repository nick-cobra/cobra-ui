package cobra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * True when the device is set to a 24-hour clock, false when it is set to a 12-hour (am/pm) clock.
 *
 * This is a device *preference*, not a locale inference: on Android it is Settings → System → Date &
 * time → *Use 24-hour format*, and on iOS it is Settings → General → Date & Time → *24-Hour Time*.
 *
 * Deliberately not delegating to Material3's `is24HourFormat` default, which is only correct on one
 * platform. Its iOS actual resolves through a locale rebuilt from `NSLocale.preferredLanguages` — a
 * language list that carries no hour-cycle keyword — so it reports the *region* default and misses the
 * user's explicit toggle. The override lives on `NSLocale.currentLocale`, which the actual here reads.
 * Owning the lookup also lets the non-`@Composable` display formatters take the same value.
 */
@Composable
public fun rememberNativeUses24HourClock(): Boolean {
    // The setting can only change while the app is backgrounded (the user leaves for system Settings),
    // and on neither platform is it a configuration change — so nothing would ever invalidate a cached
    // read. Re-keying on a resume counter re-evaluates the OS value at the one moment it can have moved.
    var resumeEpoch by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumeEpoch++
        onPauseOrDispose { }
    }
    return key(resumeEpoch) { platformUsesNative24HourClock() }
}

/** The raw per-platform read behind [rememberNativeUses24HourClock]. Has no refresh behaviour of its own. */
@Composable
internal expect fun platformUsesNative24HourClock(): Boolean
