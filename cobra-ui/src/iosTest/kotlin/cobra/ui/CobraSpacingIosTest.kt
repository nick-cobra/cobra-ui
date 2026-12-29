package cobra.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSIndexPath
import platform.UIKit.UICollectionLayoutListAppearance
import platform.UIKit.UICollectionLayoutListConfiguration
import platform.UIKit.UICollectionLayoutListFooterMode
import platform.UIKit.UICollectionLayoutListHeaderMode
import platform.UIKit.UICollectionView
import platform.UIKit.UICollectionViewCell
import platform.UIKit.UICollectionViewCompositionalLayout
import platform.UIKit.UICollectionViewDataSourceProtocol
import platform.UIKit.UICollectionViewListCell
import platform.UIKit.UIContentSizeCategoryAccessibilityExtraExtraExtraLarge
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UIListContentConfiguration
import platform.UIKit.UIListContentView
import platform.UIKit.UIWindow
import platform.UIKit.indexPathForItem
import platform.UIKit.layoutWithListConfiguration
import platform.UIKit.systemMinimumLayoutMargins
import platform.darwin.NSInteger
import platform.darwin.NSObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@OptIn(ExperimentalForeignApi::class)
private class ProbeListDataSource : NSObject(), UICollectionViewDataSourceProtocol {
    override fun numberOfSectionsInCollectionView(collectionView: UICollectionView): NSInteger = 2
    override fun collectionView(collectionView: UICollectionView, numberOfItemsInSection: NSInteger): NSInteger = 1
    override fun collectionView(
        collectionView: UICollectionView,
        cellForItemAtIndexPath: NSIndexPath,
    ): UICollectionViewCell {
        val cell = collectionView.dequeueReusableCellWithReuseIdentifier(
            "cell",
            forIndexPath = cellForItemAtIndexPath,
        ) as UICollectionViewListCell
        val configuration = UIListContentConfiguration.cellConfiguration()
        configuration.text = "Row"
        cell.contentConfiguration = configuration
        return cell
    }
}

private data class MountedListMetrics(val sectionGap: Double, val listItemLeading: Double)

@OptIn(ExperimentalForeignApi::class, ExperimentalTestApi::class)
class CobraSpacingIosTest {
    @Test
    fun sectionVerticalAndListItemHorizontalMatchUIKit() {
        var seen: CobraSpacing? = null
        composeWindow({ CobraTheme { seen = CobraTheme.spacing } }) {
            val expected = measureMountedInsetGroupedList(window)
            val spacing = assertNotNull(seen)
            assertEquals(expected.sectionGap, spacing.sectionVertical.value.toDouble(), 0.5, "sectionVertical")
            assertEquals(expected.listItemLeading, spacing.listItemHorizontal.value.toDouble(), 0.5, "listItemHorizontal")
        }
    }

    @Test
    fun screenHorizontalMatchesControllersWithSystemMargin16And20() {
        var narrowSeen: CobraSpacing? = null
        composeWindow({ CobraTheme { narrowSeen = CobraTheme.spacing } }, width = 375.0) {
            val expected = window.rootViewController!!.systemMinimumLayoutMargins.useContents { leading }
            assertEquals(16.0, expected, 0.5, "narrow window system margin")
            assertEquals(expected, narrowSeen!!.screenHorizontal.value.toDouble(), 0.5, "narrow screenHorizontal")
        }

        var wideSeen: CobraSpacing? = null
        composeWindow({ CobraTheme { wideSeen = CobraTheme.spacing } }, width = 820.0) {
            val expected = window.rootViewController!!.systemMinimumLayoutMargins.useContents { leading }
            assertEquals(20.0, expected, 0.5, "wide window system margin")
            assertEquals(expected, wideSeen!!.screenHorizontal.value.toDouble(), 0.5, "wide screenHorizontal")
        }
    }

    @Test
    fun screenHorizontalFollowsWindowWidthWithoutRecreatingContent() {
        var created = 0
        var remembered = 0
        var seen: CobraSpacing? = null
        composeWindow({
            CobraTheme {
                remembered = remember { ++created }
                seen = CobraTheme.spacing
            }
        }, width = 375.0) {
            assertEquals(16.dp, seen!!.screenHorizontal, "narrow start")

            setWidth(820.0)
            assertEquals(20.dp, seen!!.screenHorizontal, "widened")

            setWidth(375.0)
            assertEquals(16.dp, seen!!.screenHorizontal, "narrowed again")
            assertEquals(1, remembered, "content kept")
            assertEquals(1, created, "content created once")
        }
    }

    @Test
    fun textSizeDoesNotChangeSpacing() {
        var seen: CobraSpacing? = null
        composeWindow({ CobraTheme { seen = CobraTheme.spacing } }, width = 375.0) {
            setTextSize(UIContentSizeCategoryLarge!!)
            val atDefault = assertNotNull(seen)

            setTextSize(UIContentSizeCategoryAccessibilityExtraExtraExtraLarge!!)
            val atLargest = assertNotNull(seen)

            assertEquals(atDefault, atLargest)
        }
    }

    @Test
    fun outsideAThemeSpacingUsesTheDefaultValues() = runComposeUiTest {
        var fallback: CobraSpacing? = null
        setContent { fallback = CobraTheme.spacing }
        waitForIdle()

        val spacing = assertNotNull(fallback)
        assertEquals(16.dp, spacing.screenHorizontal)
        assertEquals(24.dp, spacing.sectionVertical)
        assertEquals(16.dp, spacing.listItemHorizontal)
    }

    @OptIn(BetaInteropApi::class)
    private fun measureMountedInsetGroupedList(window: UIWindow): MountedListMetrics {
        val config = UICollectionLayoutListConfiguration(
            appearance = UICollectionLayoutListAppearance.UICollectionLayoutListAppearanceInsetGrouped,
        ).apply {
            headerMode = UICollectionLayoutListHeaderMode.UICollectionLayoutListHeaderModeNone
            footerMode = UICollectionLayoutListFooterMode.UICollectionLayoutListFooterModeNone
        }
        val layout = UICollectionViewCompositionalLayout.layoutWithListConfiguration(config)
        val list = UICollectionView(frame = CGRectMake(0.0, 0.0, 390.0, 400.0), collectionViewLayout = layout)
        val dataSource = ProbeListDataSource()
        list.registerClass(UICollectionViewListCell.`class`(), forCellWithReuseIdentifier = "cell")
        list.dataSource = dataSource
        window.addSubview(list)
        try {
            list.layoutIfNeeded()
            val firstPath = NSIndexPath.indexPathForItem(0, inSection = 0)
            val secondPath = NSIndexPath.indexPathForItem(0, inSection = 1)
            val firstCell = assertNotNull(list.cellForItemAtIndexPath(firstPath) as? UICollectionViewListCell)
            val secondCell = assertNotNull(list.cellForItemAtIndexPath(secondPath) as? UICollectionViewListCell)
            firstCell.layoutIfNeeded()
            val firstBottom = firstCell.frame.useContents { origin.y + size.height }
            val secondTop = secondCell.frame.useContents { origin.y }
            val contentView = assertNotNull(firstCell.contentView as? UIListContentView)
            val cellLeading = contentView.directionalLayoutMargins.useContents { leading }
            return MountedListMetrics(
                sectionGap = secondTop - firstBottom,
                listItemLeading = cellLeading,
            )
        } finally {
            list.dataSource = null
            list.removeFromSuperview()
        }
    }
}
