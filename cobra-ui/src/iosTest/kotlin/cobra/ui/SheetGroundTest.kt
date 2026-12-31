package cobra.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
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
import kotlin.test.assertNull

private val LightSheet = Color(0xFF336699)
private val DarkSheet = Color(0xFF993366)

/** What shows where Compose leaves a hole in its drawing for a UIKit view: the views without Compose's own picture. */
@OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class)
class SheetGroundTest {
    private var dark by mutableStateOf(false)

    @Test
    fun theGroundStaysWhenTheHeightChangesItsSizeClass() = inSheet { controller ->
        assertEquals(LightSheet.toArgb(), ground(controller))
        for (sizeClass in listOf(UIUserInterfaceSizeClassCompact, UIUserInterfaceSizeClassRegular)) {
            setHeight(sizeClass)
            assertEquals(LightSheet.toArgb(), ground(controller), "after size class $sizeClass")
        }
    }

    @Test
    fun theGroundFollowsTheThemeAfterSuchAChange() = inSheet { controller ->
        setHeight(UIUserInterfaceSizeClassCompact)
        assertEquals(LightSheet.toArgb(), ground(controller), "before the theme changes")
        dark = true
        settle()
        assertEquals(DarkSheet.toArgb(), ground(controller))
    }

    /** Compose ends its composition when a sheet leaves the window, and begins a new one when the sheet returns. */
    @Test
    fun aSheetThatReturnsHasOneGround() = inSheet { controller ->
        val first = groundViews(controller).single()
        window.rootViewController = UIViewController(nibName = null, bundle = null)
        settle()
        assertNull(controller.view.window, "The sheet has left the window")
        assertNull(first.superview, "Its ground has gone with the composition")
        assertEquals(0, groundViews(controller).size)
        window.rootViewController = controller
        settle()
        assertEquals(window, controller.view.window, "The sheet is back")
        assertEquals(1, groundViews(controller).size)
        assertEquals(LightSheet.toArgb(), ground(controller))
    }

    private fun groundViews(controller: UIViewController): List<UIView> =
        controller.view.subviews.map { it as UIView }.filter { it.backgroundColor == LightSheet.toUIColor() }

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
                val colors = if (dark) darkColorScheme(surfaceContainerLow = DarkSheet) else lightColorScheme(surfaceContainerLow = LightSheet)
                MaterialTheme(colors) { body() }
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
