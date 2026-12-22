package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreFoundation.CFNotificationCenterGetDarwinNotifyCenter
import platform.CoreFoundation.CFNotificationCenterPostNotification
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSBundle
import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSUserDefaults
import platform.Foundation.calendarIdentifier
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.localeIdentifier
import platform.Foundation.runUntilDate
import kotlin.test.assertTrue

internal const val REGION_KEY = "AppleLocale"
internal const val LANGUAGES_KEY = "AppleLanguages"
private val LOCALE_KEYS = listOf(REGION_KEY, LANGUAGES_KEY)
private const val REGION_CHANGED = "AppleDatePreferencesChangedNotification"

/** Runs [test] with [locale], such as `th_TH`, as the current locale, then puts back what the app had saved. */
internal fun withLocale(locale: String, test: () -> Unit) {
    val defaults = NSUserDefaults.standardUserDefaults
    val previous = LocaleInUse.current()
    val saved = LOCALE_KEYS.associateWith(::savedForTheApp)
    try {
        defaults.setObject(locale, REGION_KEY)
        defaults.setObject(listOf(region(locale).replace('_', '-')), LANGUAGES_KEY)
        val wanted = NSLocale(localeIdentifier = locale)
        awaitLocale(wanted.localeIdentifier) {
            it.region == region(locale) && it.calendar == wanted.calendarIdentifier
        }
        test()
    } finally {
        saved.forEach { (key, value) ->
            if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, key)
        }
        awaitLocale(previous.toString()) { it == previous }
    }
}

/** The value saved for this app itself, leaving out the device-wide one that `objectForKey` would also find. */
internal fun savedForTheApp(key: String): Any? {
    val domain = NSBundle.mainBundle.bundleIdentifier ?: NSProcessInfo.processInfo.processName
    return NSUserDefaults.standardUserDefaults.persistentDomainForName(domain)?.get(key)
}

private fun region(locale: String): String = locale.substringBefore('@')

/** The calendar can change while the region stays the same, so a change is complete only when both have arrived. */
private data class LocaleInUse(val identifier: String, val calendar: String?) {
    val region: String get() = region(identifier)

    companion object {
        fun current() = LocaleInUse(NSLocale.currentLocale.localeIdentifier, NSCalendar.currentCalendar.calendarIdentifier)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun awaitLocale(description: String, arrived: (LocaleInUse) -> Boolean) {
    val name = CFStringCreateWithCString(null, REGION_CHANGED, kCFStringEncodingUTF8)
    CFNotificationCenterPostNotification(CFNotificationCenterGetDarwinNotifyCenter(), name, null, null, true)
    repeat(20) {
        if (!arrived(LocaleInUse.current())) {
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
        }
    }
    val current = LocaleInUse.current()
    assertTrue(arrived(current), "the locale is $current, not $description")
}
