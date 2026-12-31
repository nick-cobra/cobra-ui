package cobra.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIUserInterfaceSizeClass
import platform.UIKit.UIUserInterfaceSizeClassCompact
import platform.UIKit.UIUserInterfaceSizeClassRegular
import platform.UIKit.UIView
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import kotlin.test.Test
import kotlin.test.assertEquals

/** What shows where Compose leaves a hole in its drawing for a UIKit view: the views without Compose's own picture. */
@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
class SheetGroundTest {
    private var sheetColor by mutableStateOf(Color(0xFF336699))

    @Test
    fun theGroundStaysWhenTheHeightChangesItsSizeClass() = inSheet { controller ->
        assertEquals(Color(0xFF336699).toArgb(), ground(controller))
        for (sizeClass in listOf(UIUserInterfaceSizeClassCompact, UIUserInterfaceSizeClassRegular)) {
            setHeight(sizeClass)
            assertEquals(Color(0xFF336699).toArgb(), ground(controller), "after size class $sizeClass")
        }
    }

    @Test
    fun theGroundFollowsTheThemeAfterSuchAChange() = inSheet { controller ->
        setHeight(UIUserInterfaceSizeClassCompact)
        sheetColor = Color(0xFF993366)
        settle()
        assertEquals(Color(0xFF993366).toArgb(), ground(controller))
    }

    /** Compose ends its composition when a sheet leaves the window, and begins a new one when the sheet returns. */
    @Test
    fun aSheetThatReturnsHasOneGround() = inSheet { controller ->
        val views = controller.view.subviews.size
        window.rootViewController = UIViewController(nibName = null, bundle = null)
        settle()
        window.rootViewController = controller
        settle()
        assertEquals(views, controller.view.subviews.size)
        setHeight(UIUserInterfaceSizeClassCompact)
        assertEquals(Color(0xFF336699).toArgb(), ground(controller))
    }

    private fun ComposeWindow.setHeight(sizeClass: UIUserInterfaceSizeClass) {
        window.traitOverrides.setVerticalSizeClass(sizeClass)
        settle()
        assertEquals(sizeClass, window.rootViewController!!.view.traitCollection.verticalSizeClass)
    }

    private fun inSheet(inspect: ComposeWindow.(UIViewController) -> Unit) {
        val controller = ComposeUIViewController(configure = {
            enforceStrictPlistSanityCheck = false
            showSheetContent(transparent = false)
        }) {
            val environment = NativePresentationEnvironment(LocalViewModelStoreOwner.current!!, LocalLifecycleOwner.current) { body ->
                MaterialTheme(lightColorScheme(surfaceContainerLow = sheetColor)) { body() }
            }
            SheetHost(rememberUpdatedState(environment)) { UIKitView(factory = { UIView() }, modifier = Modifier.fillMaxSize()) }
        }
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
        window.traitOverrides.setVerticalSizeClass(UIUserInterfaceSizeClassRegular)
        window.rootViewController = controller
        window.hidden = false
        try {
            ComposeWindow(window).apply {
                settle()
                inspect(controller)
            }
        } finally {
            window.hidden = true
            window.rootViewController = null
        }
    }

    /** The colour in the middle, as ARGB. A layer does not draw what Metal shows. */
    private fun ground(controller: UIViewController): Int {
        val pixel = UByteArray(4)
        pixel.usePinned { bytes ->
            val space = CGColorSpaceCreateDeviceRGB()
            val context = CGBitmapContextCreate(
                bytes.addressOf(0), 1u, 1u, 8u, 4u, space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
            )
            CGContextTranslateCTM(context, -201.0, -437.0)
            controller.view.layer.renderInContext(context)
            CGContextRelease(context)
            CGColorSpaceRelease(space)
        }
        val (red, green, blue, alpha) = pixel.map { it.toInt() }
        return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
    }
}
