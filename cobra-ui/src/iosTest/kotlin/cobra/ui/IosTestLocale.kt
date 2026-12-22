package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreFoundation.CFNotificationCenterGetDarwinNotifyCenter
import platform.CoreFoundation.CFNotificationCenterPostNotification
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSBundle
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSUserDefaults
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.localeIdentifier
import platform.Foundation.runUntilDate
import kotlin.test.assertEquals

internal const val REGION_KEY = "AppleLocale"
internal const val LANGUAGES_KEY = "AppleLanguages"
private val LOCALE_KEYS = listOf(REGION_KEY, LANGUAGES_KEY)
private const val REGION_CHANGED = "AppleDatePreferencesChangedNotification"

/** Runs [test] with [locale], such as `th_TH`, as the current locale, then puts back what the app had saved. */
internal fun withLocale(locale: String, test: () -> Unit) {
    val defaults = NSUserDefaults.standardUserDefaults
    val previous = currentLocale()
    val saved = LOCALE_KEYS.associateWith(::savedForTheApp)
    try {
        defaults.setObject(locale, REGION_KEY)
        defaults.setObject(listOf(locale.replace('_', '-')), LANGUAGES_KEY)
        awaitLocale(locale)
        test()
    } finally {
        saved.forEach { (key, value) ->
            if (value == null) defaults.removeObjectForKey(key) else defaults.setObject(value, key)
        }
        awaitLocale(previous)
    }
}

/** The value saved for this app itself, leaving out the device-wide one that `objectForKey` would also find. */
internal fun savedForTheApp(key: String): Any? {
    val domain = NSBundle.mainBundle.bundleIdentifier ?: NSProcessInfo.processInfo.processName
    return NSUserDefaults.standardUserDefaults.persistentDomainForName(domain)?.get(key)
}

private fun currentLocale(): String = NSLocale.currentLocale.localeIdentifier.substringBefore('@')

@OptIn(ExperimentalForeignApi::class)
private fun awaitLocale(locale: String) {
    val name = CFStringCreateWithCString(null, REGION_CHANGED, kCFStringEncodingUTF8)
    CFNotificationCenterPostNotification(CFNotificationCenterGetDarwinNotifyCenter(), name, null, null, true)
    repeat(20) {
        if (currentLocale() != locale) {
            NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))
        }
    }
    assertEquals(locale, currentLocale(), "the locale did not change")
}
