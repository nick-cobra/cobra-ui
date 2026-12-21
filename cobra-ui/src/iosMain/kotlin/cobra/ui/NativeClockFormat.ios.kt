package cobra.ui

import androidx.compose.runtime.Composable
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

/**
 * The CLDR skeleton asking for "the locale's preferred hour field". Resolving it yields a real date
 * pattern, from which the hour field symbol tells us the cycle.
 *
 * See http://www.unicode.org/reports/tr35/tr35-31/tr35-dates.html#Date_Format_Patterns
 */
private const val PREFERRED_HOUR_TEMPLATE = "j"

/**
 * Determines whether a resolved CLDR date pattern uses a 24-hour cycle by inspecting its unquoted
 * hour field symbol (`H`/`k` for 24-hour, `h`/`K` for 12-hour). Locales such as `zh_TW` (`Bh時`)
 * and `hi_IN` (`B h`) pair 12-hour `h` with flexible day period `B` instead of `a`.
 */
internal fun is24HourDateFormatPattern(pattern: String?): Boolean {
    if (pattern == null) return false
    var inQuotes = false
    var index = 0
    while (index < pattern.length) {
        val ch = pattern[index]
        if (ch == '\'') {
            if (index + 1 < pattern.length && pattern[index + 1] == '\'') {
                index += 2
                continue
            }
            inQuotes = !inQuotes
        } else if (!inQuotes) {
            when (ch) {
                'H', 'k' -> return true
                'h', 'K' -> return false
            }
        }
        index++
    }
    return false
}

@Composable
internal actual fun platformUsesNative24HourClock(): Boolean {
    // `currentLocale`, not `preferredLanguages`: the *24-Hour Time* toggle is an override folded into the
    // current locale's hour cycle, and a locale rebuilt from a bare language tag would not carry it.
    val pattern = NSDateFormatter.dateFormatFromTemplate(
        PREFERRED_HOUR_TEMPLATE,
        0UL,
        NSLocale.currentLocale,
    )
    return is24HourDateFormatPattern(pattern)
}
