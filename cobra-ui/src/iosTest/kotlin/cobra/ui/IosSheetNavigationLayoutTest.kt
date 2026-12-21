package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectGetMaxY
import platform.CoreGraphics.CGRectGetMinY
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UILabel
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.navigationController
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosSheetNavigationLayoutTest {
    @Test
    fun aNativeDismissBarKeepsTheSheetHeaderBelowItsControlsInCompactAndWideWindows() {
        for (width in listOf(402.0, 951.0)) {
            val host = UIViewController(nibName = null, bundle = null)
            val content = UIViewController(nibName = null, bundle = null)
            // The real sheet body starts with its existing 20pt grabber clearance.
            val header = UILabel(frame = CGRectMake(24.0, 20.0, width - 48.0, 24.0)).apply { text = "Sheet title" }
            content.view.addSubview(header)
            val presenter = IosSheetPresenter(
                host = host,
                onDismissedByUser = {},
                controllerFactory = { content },
                dismissButtonTitle = "Close",
                presentationHost = IosPresentationHost(
                    root = host, presentedController = { null }, isDismissing = { false }, isAttachedToWindow = { true },
                ),
                presentController = { _, _, onPresented -> onPresented() },
            )
            assertFalse(presenter.present(NativeSheetDetent.Large))
            assertTrue(presenter.present(NativeSheetDetent.Large))
            val navigation = assertNotNull(content.navigationController)
            val window = UIWindow(frame = CGRectMake(0.0, 0.0, width, 669.0))
            try {
                window.rootViewController = navigation
                window.hidden = false
                navigation.view.layoutIfNeeded()
                val barBottom = CGRectGetMaxY(navigation.navigationBar.frame)
                val headerTop = CGRectGetMinY(header.convertRect(header.bounds, toView = navigation.view))
                assertTrue(barBottom > 0.0, "The real native bar must participate in this layout")
                assertTrue(
                    headerTop >= barBottom,
                    "Sheet header overlaps native controls at width $width: top=$headerTop, bar bottom=$barBottom",
                )
            } finally {
                window.hidden = true
                window.rootViewController = null
                presenter.dispose()
            }
        }
    }
}
