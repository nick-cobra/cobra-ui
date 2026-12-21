package cobra.ui

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectGetMaxX
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.addChildViewController
import platform.UIKit.additionalSafeAreaInsets
import platform.UIKit.didMoveToParentViewController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalForeignApi::class)
class SheetClearanceTest {
    @Test
    fun aDetachedOrEmptyRootUsesTheFallback() {
        val page = UIViewController(nibName = null, bundle = null)
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 900.0, 640.0))
        page.view.setFrame(CGRectMake(0.0, 0.0, 400.0, 400.0))
        assertNull(page.view.sheetClearance())
        window.addSubview(page.view)
        try {
            page.view.setFrame(CGRectMake(0.0, 0.0, 0.0, 400.0))
            assertNull(page.view.sheetClearance())
            page.view.setFrame(CGRectMake(0.0, 0.0, 400.0, 0.0))
            assertNull(page.view.sheetClearance())
        } finally {
            page.view.removeFromSuperview()
        }
    }

    @Test
    fun theSamePresentedViewFollowsLocalClearanceAndAResize() {
        val root = UIViewController(nibName = null, bundle = null)
        val page = UIViewController(nibName = null, bundle = null)
        val window = UIWindow(frame = CGRectMake(0.0, 0.0, 900.0, 640.0))
        window.rootViewController = root
        window.hidden = false
        try {
            root.addChildViewController(page)
            page.view.setFrame(CGRectMake(150.0, 80.0, 400.0, 400.0))
            root.view.addSubview(page.view)
            page.didMoveToParentViewController(root)
            fun checkEdges(left: Double, right: Double) {
                page.additionalSafeAreaInsets = UIEdgeInsetsMake(0.0, left, 0.0, right)
                page.view.setNeedsLayout()
                page.view.layoutIfNeeded()
                assertEquals(SheetClearance(left, right), page.view.sheetClearance())
            }
            checkEdges(0.0, 0.0)
            checkEdges(20.0, 0.0)
            checkEdges(0.0, 84.0)
            checkEdges(16.0, 32.0)
            // Keep the parent safe edge fixed. Only the child width changes.
            page.additionalSafeAreaInsets = UIEdgeInsetsMake(0.0, 0.0, 0.0, 0.0)
            root.additionalSafeAreaInsets = UIEdgeInsetsMake(0.0, 0.0, 0.0, 80.0)
            root.view.setNeedsLayout()
            root.view.layoutIfNeeded()
            val safeRight = CGRectGetMaxX(root.view.safeAreaLayoutGuide.layoutFrame)
            fun resize(width: Double, expectedRight: Double) {
                page.view.setFrame(CGRectMake(safeRight - 180.0, 80.0, width, 240.0))
                page.view.setNeedsLayout()
                page.view.layoutIfNeeded()
                assertEquals(SheetClearance(0.0, expectedRight), page.view.sheetClearance())
            }
            resize(220.0, 40.0)
            resize(160.0, 0.0)
            resize(204.0, 24.0)
        } finally {
            window.hidden = true
            window.rootViewController = null
        }
    }
}
