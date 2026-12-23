package cobra.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.awaitCancellation
import platform.CoreGraphics.CGRectGetHeight
import platform.CoreGraphics.CGRectGetWidth
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSRunLoop
import platform.Foundation.NSValue
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runUntilDate
import platform.UIKit.UIKeyboardAnimationDurationUserInfoKey
import platform.UIKit.UIKeyboardFrameEndUserInfoKey
import platform.UIKit.UIKeyboardWillHideNotification
import platform.UIKit.UIKeyboardWillShowNotification
import platform.UIKit.UIScreen
import platform.UIKit.UIWindow
import platform.UIKit.valueWithCGRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
class SheetKeyboardTest {
    @Test
    fun aFieldTallerThanTheSheetDoesNotMoveTheSheetsContentAwayFromTheKeyboard() {
        var top = Float.NaN
        var bottom = Float.NaN
        val focus = FocusRequester()
        val controller = ComposeUIViewController(configure = {
            enforceStrictPlistSanityCheck = false
            showSheetContent(transparent = false)
        }) {
            val density = LocalDensity.current.density
            val environment = NativePresentationEnvironment(LocalViewModelStoreOwner.current!!, LocalLifecycleOwner.current) { it() }
            SheetHost(rememberUpdatedState(environment)) {
                Column(
                    Modifier.fillMaxSize().onGloballyPositioned {
                        top = it.positionInWindow().y / density
                        bottom = top + it.size.height / density
                    }.verticalScroll(rememberScrollState()),
                ) {
                    // Keeps the real keyboard away. Its own notifications would compete with those of this test.
                    InterceptPlatformTextInput({ _, _ -> awaitCancellation() }) {
                        BasicTextField(List(80) { "Line $it" }.joinToString("\n"), {}, Modifier.focusRequester(focus))
                    }
                }
            }
        }
        val window = UIWindow(frame = UIScreen.mainScreen.bounds)
        window.rootViewController = controller
        window.makeKeyAndVisible()
        try {
            waitUntil("the sheet was not laid out") { !top.isNaN() }
            val topBefore = top
            val bottomBefore = bottom
            focus.requestFocus()
            keyboard(UIKeyboardWillShowNotification!!, height = 300.0)
            waitUntil("the keyboard did not reach the sheet") { bottom < bottomBefore - 200 }
            // Compose moves the content in the same pass or a later one.
            repeat(10) { runLoop() }
            assertEquals(topBefore, top, "the sheet's content moved")
            assertEquals(bottomBefore - 300, bottom, "the sheet's content does not end at the keyboard")
        } finally {
            // Compose keeps the state of the keyboard for the next test.
            keyboard(UIKeyboardWillHideNotification!!, height = 0.0)
            window.hidden = true
            window.rootViewController = null
        }
    }

    private fun keyboard(name: String, height: Double) {
        val screen = UIScreen.mainScreen.bounds
        NSNotificationCenter.defaultCenter.postNotificationName(
            name, `object` = UIScreen.mainScreen,
            userInfo = mapOf<Any?, Any?>(
                UIKeyboardFrameEndUserInfoKey to NSValue.valueWithCGRect(CGRectMake(0.0, CGRectGetHeight(screen) - height, CGRectGetWidth(screen), height)),
                UIKeyboardAnimationDurationUserInfoKey to 0.25,
            ),
        )
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        repeat(100) {
            if (condition()) return
            runLoop()
        }
        assertTrue(condition(), message)
    }

    private fun runLoop() = NSRunLoop.mainRunLoop.runUntilDate(NSDate.dateWithTimeIntervalSinceNow(0.1))
}
