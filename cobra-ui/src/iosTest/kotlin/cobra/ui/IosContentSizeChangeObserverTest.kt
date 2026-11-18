package cobra.ui

import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIContentSizeCategoryDidChangeNotification
import kotlin.test.Test
import kotlin.test.assertEquals

class IosContentSizeChangeObserverTest {
    @Test
    fun nativeNotificationsReachTheSubscriberOnlyUntilDisposal() {
        var changes = 0
        val dispose = UIKitContentSizeChangeObserver.observe { changes++ }
        try {
            notifyChange()
            assertEquals(1, changes)
        } finally {
            dispose()
        }
        notifyChange()
        assertEquals(1, changes)
    }

    private fun notifyChange() {
        NSNotificationCenter.defaultCenter.postNotificationName(
            aName = UIContentSizeCategoryDidChangeNotification,
            `object` = null,
        )
    }
}
