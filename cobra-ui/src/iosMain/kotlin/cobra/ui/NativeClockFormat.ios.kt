package cobra.ui

import androidx.compose.runtime.Composable
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

/**
 * The CLDR skeleton asking for "the locale's preferred hour field". Resolving it yields a real date
 * pattern, from which the presence of the meridiem symbol tells us the cycle.
 *
 * See http://www.unicode.org/reports/tr35/tr35-31/tr35-dates.html#Date_Format_Patterns
 */
private const val PREFERRED_HOUR_TEMPLATE = "j"

/** The meridiem (am/pm) field in a resolved date pattern; its presence means a 12-hour locale. */
private const val MERIDIEM_PATTERN_CHAR = 'a'

@Composable
internal actual fun platformUsesNative24HourClock(): Boolean {
    // `currentLocale`, not `preferredLanguages`: the *24-Hour Time* toggle is an override folded into the
    // current locale's hour cycle, and a locale rebuilt from a bare language tag would not carry it.
    val pattern = NSDateFormatter.dateFormatFromTemplate(
        PREFERRED_HOUR_TEMPLATE,
        0UL,
        NSLocale.currentLocale,
    )
    // An unresolvable template leaves the cycle genuinely unknown; read it as 12-hour rather than let an
    // unknown silently promote itself to the denser 24-hour form.
    return pattern != null && !pattern.contains(MERIDIEM_PATTERN_CHAR)
}
