package cobra.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.datetime.LocalDate
import platform.CoreFoundation.CFNotificationCenterGetDarwinNotifyCenter
import platform.CoreFoundation.CFNotificationCenterPostNotification
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierBuddhist
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSCalendarUnitDay
import platform.Foundation.NSCalendarUnitMonth
import platform.Foundation.NSCalendarUnitYear
import platform.Foundation.NSCalendarDayChangedNotification
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRunLoop
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUserDefaults
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.defaultTimeZone
import platform.Foundation.localeIdentifier
import platform.Foundation.runUntilDate
import platform.Foundation.setDefaultTimeZone
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT
import platform.Foundation.timeZoneWithName
import platform.UIKit.UIApplicationSignificantTimeChangeNotification
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIDatePicker
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.accessibilityActivate
import platform.UIKit.accessibilityElements
import platform.UIKit.accessibilityLabel
import platform.darwin.NSObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

private const val REGION_KEY = "AppleLocale"
private const val REGION_CHANGED = "AppleDatePreferencesChangedNotification"
private const val MONDAY = 2uL
private const val HOUR = 3600L

/** The hosted production picker keeps the device's own calendar and local day, and no civil day is lost. */
@OptIn(ExperimentalForeignApi::class)
class NativeDatePickerSystemCalendarTest {
    private val labels = NativePickerLabels(confirm = "Apply", cancel = "Cancel", done = "Done")

    @Test
    fun theWeekAndLocaleAreTheSystemCalendars() = withRegion("AU") {
        hosted(initial = LocalDate(2026, 12, 10)) { picker ->
            assertEquals(MONDAY, picker.calendar.firstWeekday)
            assertEquals(NSCalendar.currentCalendar.calendarIdentifier, picker.calendar.calendarIdentifier)
            assertEquals(NSLocale.currentLocale.localeIdentifier, picker.calendar.locale?.localeIdentifier)
        }
    }

    @Test
    fun aRegionSavedForTheAppIsPutBack() {
        val defaults = NSUserDefaults.standardUserDefaults
        val previous = regionCode()
        val original = explicitRegion()
        defaults.setObject("en_NZ", REGION_KEY)
        try {
            awaitRegion("NZ")
            withRegion("TH") {}
            assertEquals("en_NZ", explicitRegion())
        } finally {
            if (original == null) defaults.removeObjectForKey(REGION_KEY) else defaults.setObject(original, REGION_KEY)
            awaitRegion(previous)
        }
    }

    @Test
    fun aBuddhistCalendarIsShownWhileTheConfirmedDateStaysIso() = withRegion("TH") {
        withZone(zone("Asia/Bangkok")) {
            val picked = mutableListOf<LocalDate>()
            hosted(initial = LocalDate(2026, 12, 10), confirmed = picked) { picker ->
                assertEquals(NSCalendarIdentifierBuddhist, picker.calendar.calendarIdentifier)
                assertEquals(2569L, picker.calendar.component(NSCalendarUnitYear, picker.date))

                val nextDay = picker.date.timeIntervalSince1970 + 24 * HOUR
                picker.setDate(NSDate.dateWithTimeIntervalSince1970(nextDay), animated = false)
                picker.reportValueChanged()
            }
            assertEquals(listOf(LocalDate(2026, 12, 11)), picked)
        }
    }

    @Test
    fun theDayIsLocalOnASydneyMorning() = withZone(zone("Australia/Sydney")) {
        // 20 December 2026 23:00 UTC is 10:00 on the 21st in Sydney.
        hosted(initial = null) { picker -> assertEquals(LocalDate(2026, 12, 21), picker.dayAt(1_797_807_600.0)) }
    }

    @Test
    fun theDayIsLocalOnALosAngelesEvening() = withZone(zone("America/Los_Angeles")) {
        // 21 December 2026 05:00 UTC is 21:00 on the 20th in Los Angeles.
        hosted(initial = null) { picker -> assertEquals(LocalDate(2026, 12, 20), picker.dayAt(1_797_829_200.0)) }
    }

    @Test
    fun aBlankPickerRestsOnTheLocalDayWhenUtcIsOnAnother() {
        val zone = zoneOnAnotherDayThanUtc()
        withZone(zone) {
            hosted(initial = null) { picker ->
                assertNotEquals(dayIn(utc, NSDate()), dayIn(zone, NSDate()))
                assertEquals(dayIn(zone, NSDate()), picker.shownDay())
            }
        }
    }

    @Test
    fun aDayTheZoneSkippedIsShownAndConfirmedUnchanged() = withZone(zone("Pacific/Apia")) {
        val skipped = LocalDate(2011, 12, 30)
        val picked = mutableListOf<LocalDate>()
        hosted(initial = skipped, confirmed = picked) { picker ->
            assertEquals(skipped, picker.shownDay())
            picker.reportValueChanged()
        }
        assertEquals(listOf(skipped), picked)
    }

    @Test
    fun datesAndBoundsRoundTripBehindAndAheadOfUtc() {
        listOf("America/Los_Angeles", "Australia/Sydney", "Pacific/Apia").forEach { name ->
            withZone(zone(name)) {
                listOf(
                    LocalDate(2011, 12, 30),
                    LocalDate(2026, 3, 8),
                    LocalDate(2026, 4, 5),
                    LocalDate(2026, 10, 4),
                    LocalDate(2026, 11, 1),
                ).forEach { date ->
                    val before = LocalDate.fromEpochDays(date.toEpochDays() - 3)
                    val after = LocalDate.fromEpochDays(date.toEpochDays() + 3)
                    hosted(initial = date, bounds = before..after) { picker ->
                        assertEquals(date, picker.shownDay(), name)
                        assertEquals(before, picker.dayOf(assertNotNull(picker.minimumDate)), name)
                        assertEquals(after, picker.dayOf(assertNotNull(picker.maximumDate)), name)
                    }
                }
            }
        }
    }

    /** Sydney and Los Angeles are on opposite sides of daylight saving, so one of each pair is out of season today. */
    @Test
    fun aDayChosenAcrossADaylightSavingChangeIsTheDayReturned() {
        listOf("Australia/Sydney", "America/Los_Angeles").forEach { name ->
            withZone(zone(name)) {
                listOf(LocalDate(2026, 1, 15), LocalDate(2026, 7, 15)).forEach { day ->
                    listOf(0L, 24 * HOUR - 1).forEach { secondOfDay ->
                        val picked = mutableListOf<LocalDate>()
                        hosted(initial = LocalDate(2026, 5, 1), confirmed = picked) { picker ->
                            picker.choose(day, secondOfDay)
                        }
                        assertEquals(listOf(day), picked, "$name at second $secondOfDay")
                    }
                }
            }
        }
    }

    @Test
    fun theReturnedDayDoesNotDependOnTheOffsetThePickerOpenedWith() {
        val day = LocalDate(2026, 7, 15)
        val offsets = listOf(-11, -8, 0, 10, 11, 14).map { NSTimeZone.timeZoneForSecondsFromGMT(it * HOUR) }
        offsets.forEach { opened ->
            offsets.forEach { current ->
                withZone(opened) {
                    val untouched = mutableListOf<LocalDate>()
                    hosted(initial = day, confirmed = untouched) { NSTimeZone.setDefaultTimeZone(current) }
                    assertEquals(listOf(day), untouched, "stored day, $opened then $current")
                }
                withZone(opened) {
                    val chosen = mutableListOf<LocalDate>()
                    hosted(initial = null, confirmed = chosen) { picker ->
                        NSTimeZone.setDefaultTimeZone(current)
                        picker.choose(day, secondOfDay = 0)
                    }
                    assertEquals(listOf(day), chosen, "chosen day, $opened then $current")
                }
            }
        }
    }

    /** UIKit is told that the date changed, as it is at midnight, while the picker is open. */
    @Test
    fun aPickerLeftOpenAcrossMidnightKeepsTheChosenDay() = withZone(zone("Australia/Sydney")) {
        val day = LocalDate(2026, 7, 15)
        val picked = mutableListOf<LocalDate>()
        hosted(initial = null, confirmed = picked) { picker ->
            picker.choose(day, secondOfDay = 24 * HOUR - 1)
            NSNotificationCenter.defaultCenter.postNotificationName(NSCalendarDayChangedNotification, null)
            NSNotificationCenter.defaultCenter.postNotificationName(UIApplicationSignificantTimeChangeNotification, null)
            repeat(2) { settle() }
            assertEquals(day, picker.shownDay())
        }
        assertEquals(listOf(day), picked)
    }

    /** Sets a day as UIKit does for a tap, in the zone the picker shows, and reports it. */
    private fun UIDatePicker.choose(day: LocalDate, secondOfDay: Long) {
        val calendar = NSCalendar(NSCalendarIdentifierGregorian).apply {
            timeZone = this@choose.timeZone ?: this@choose.calendar.timeZone
        }
        val midnight = checkNotNull(
            calendar.dateFromComponents(
                NSDateComponents().apply {
                    year = day.year.toLong()
                    month = day.monthNumber.toLong()
                    setDay(day.dayOfMonth.toLong())
                },
            ),
        )
        setDate(NSDate.dateWithTimeIntervalSince1970(midnight.timeIntervalSince1970 + secondOfDay), animated = false)
        reportValueChanged()
    }

    /** Runs the picker's registered value-changed action; this process has no UIApplication to dispatch it. */
    private fun UIDatePicker.reportValueChanged() {
        val target = allTargets.single() as PickerChangeTarget
        assertEquals(listOf<Any?>("pickerChanged:"), actionsForTarget(target, UIControlEventValueChanged))
        target.pickerChanged(this)
    }

    private val utc = NSTimeZone.timeZoneForSecondsFromGMT(0)

    private fun zone(name: String): NSTimeZone = checkNotNull(NSTimeZone.timeZoneWithName(name))

    /** Eighteen hours ahead covers UTC from 06:00, and eighteen behind covers it until 18:00. */
    private fun zoneOnAnotherDayThanUtc(): NSTimeZone =
        listOf(18 * HOUR, -18 * HOUR).map { NSTimeZone.timeZoneForSecondsFromGMT(it) }
            .first { dayIn(it, NSDate()) != dayIn(utc, NSDate()) }

    private fun dayIn(zone: NSTimeZone, instant: NSDate): LocalDate {
        val calendar = NSCalendar(NSCalendarIdentifierGregorian).apply { timeZone = zone }
        return LocalDate(
            calendar.component(NSCalendarUnitYear, instant).toInt(),
            calendar.component(NSCalendarUnitMonth, instant).toInt(),
            calendar.component(NSCalendarUnitDay, instant).toInt(),
        )
    }

    /** What UIKit shows: the picker's own zone, or its calendar's when it has none. */
    private fun UIDatePicker.dayOf(instant: NSDate) = dayIn(timeZone ?: calendar.timeZone, instant)
    private fun UIDatePicker.shownDay() = dayOf(date)
    private fun UIDatePicker.dayAt(epochSeconds: Double) = dayOf(NSDate.dateWithTimeIntervalSince1970(epochSeconds))

    private fun withZone(zone: NSTimeZone, test: () -> Unit) {
        val previous = NSTimeZone.defaultTimeZone
        NSTimeZone.setDefaultTimeZone(zone)
        try {
            test()
        } finally {
            NSTimeZone.setDefaultTimeZone(previous)
        }
    }

    /** Runs [test] with the device region set; the app bundle decides the language, so only the region is checked. */
    private fun withRegion(region: String, test: () -> Unit) {
        val previous = regionCode()
        val explicit = explicitRegion()
        try {
            NSUserDefaults.standardUserDefaults.setObject("en_$region", REGION_KEY)
            awaitRegion(region)
            test()
        } finally {
            if (explicit == null) {
                NSUserDefaults.standardUserDefaults.removeObjectForKey(REGION_KEY)
            } else {
                NSUserDefaults.standardUserDefaults.setObject(explicit, REGION_KEY)
            }
            awaitRegion(previous)
        }
    }

    /** The region saved for this app itself, leaving out the device-wide one that `objectForKey` would also find. */
    private fun explicitRegion(): Any? {
        val domain = NSBundle.mainBundle.bundleIdentifier ?: NSProcessInfo.processInfo.processName
        return NSUserDefaults.standardUserDefaults.persistentDomainForName(domain)?.get(REGION_KEY)
    }

    private fun regionCode(): String =
        NSLocale.currentLocale.localeIdentifier.substringBefore('@').substringAfterLast('_')

    private fun awaitRegion(region: String) {
        val name = CFStringCreateWithCString(null, REGION_CHANGED, kCFStringEncodingUTF8)
        CFNotificationCenterPostNotification(CFNotificationCenterGetDarwinNotifyCenter(), name, null, null, true)
        repeat(20) { if (regionCode() != region) settle() }
        assertEquals(region, regionCode(), "the region did not change")
    }

    private fun settle() = NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.05))

    private fun UIView.datePickers(): List<UIDatePicker> =
        listOfNotNull(this as? UIDatePicker) + subviews.flatMap { (it as UIView).datePickers() }

    private fun NSObject.element(label: String): NSObject? {
        if (accessibilityLabel == label) return this
        val children = accessibilityElements ?: (this as? UIView)?.subviews ?: return null
        return children.firstNotNullOfOrNull { (it as? NSObject)?.element(label) }
    }

    /** Runs [inspect] on the production picker, then presses Done when [confirmed] is given to collect the result. */
    private fun hosted(
        initial: LocalDate?,
        bounds: ClosedRange<LocalDate>? = null,
        confirmed: MutableList<LocalDate>? = null,
        inspect: (UIDatePicker) -> Unit,
    ) {
        val controller = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
            MaterialTheme {
                NativeDatePickerContent(
                    initial = initial, labels = labels, bounds = bounds, onPicked = { confirmed?.add(it) },
                )
            }
        }
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.rootViewController = controller
        window.hidden = false
        try {
            repeat(40) {
                if (controller.view.datePickers().isEmpty()) {
                    window.layoutIfNeeded()
                    settle()
                }
            }
            repeat(2) { settle() }
            inspect(controller.view.datePickers().single())
            if (confirmed != null) {
                repeat(2) { settle() }
                assertNotNull(controller.view.element(labels.done), "Done is not reachable").accessibilityActivate()
                repeat(2) { settle() }
            }
        } finally {
            window.hidden = true
            window.rootViewController = null
        }
    }
}
