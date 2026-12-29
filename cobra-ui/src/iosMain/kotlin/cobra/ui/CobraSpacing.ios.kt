package cobra.ui

import androidx.compose.ui.unit.Dp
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
import platform.UIKit.UIContentSizeCategoryLarge
import platform.UIKit.UIListContentConfiguration
import platform.UIKit.UIListContentView
import platform.UIKit.UIViewController
import platform.UIKit.indexPathForItem
import platform.UIKit.layoutWithListConfiguration
import platform.UIKit.systemMinimumLayoutMargins
import platform.darwin.NSInteger
import platform.darwin.NSObject

@OptIn(ExperimentalForeignApi::class)
private class ListMetricsProbeDataSource : NSObject(), UICollectionViewDataSourceProtocol {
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

private data class IosListMetrics(val sectionVertical: Dp, val listItemHorizontal: Dp)

@OptIn(ExperimentalForeignApi::class)
private val CachedIosListMetrics: IosListMetrics by lazy { measureIosListMetrics() }

@OptIn(ExperimentalForeignApi::class)
internal fun UIViewController.leadingSystemMinimumMargin(): Dp {
    val leading = systemMinimumLayoutMargins.useContents { leading }
    return if (leading > 0.0) leading.toFloat().dp else DefaultCobraSpacing.screenHorizontal
}

@OptIn(ExperimentalForeignApi::class)
internal fun resolveIosSpacing(screenHorizontal: Dp): CobraSpacing = CobraSpacing(
    screenHorizontal = screenHorizontal,
    sectionVertical = CachedIosListMetrics.sectionVertical,
    listItemHorizontal = CachedIosListMetrics.listItemHorizontal,
)

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun measureIosListMetrics(): IosListMetrics {
    val config = UICollectionLayoutListConfiguration(
        appearance = UICollectionLayoutListAppearance.UICollectionLayoutListAppearanceInsetGrouped,
    ).apply {
        headerMode = UICollectionLayoutListHeaderMode.UICollectionLayoutListHeaderModeNone
        footerMode = UICollectionLayoutListFooterMode.UICollectionLayoutListFooterModeNone
    }
    val layout = UICollectionViewCompositionalLayout.layoutWithListConfiguration(config)
    val list = UICollectionView(frame = CGRectMake(0.0, 0.0, 390.0, 400.0), collectionViewLayout = layout)
    // Pin the default text size so Dynamic Type cannot alter the measured metrics.
    list.traitOverrides.setPreferredContentSizeCategory(UIContentSizeCategoryLarge!!)
    val dataSource = ListMetricsProbeDataSource()
    list.registerClass(UICollectionViewListCell.`class`(), forCellWithReuseIdentifier = "cell")
    list.dataSource = dataSource
    list.layoutIfNeeded()
    val firstPath = NSIndexPath.indexPathForItem(0, inSection = 0)
    val secondPath = NSIndexPath.indexPathForItem(0, inSection = 1)
    val firstCell = list.cellForItemAtIndexPath(firstPath) as? UICollectionViewListCell
    val secondCell = list.cellForItemAtIndexPath(secondPath) as? UICollectionViewListCell
    firstCell?.layoutIfNeeded()
    val gap = if (firstCell != null && secondCell != null) {
        secondCell.frame.useContents { origin.y } - firstCell.frame.useContents { origin.y + size.height }
    } else {
        0.0
    }
    val leading = (firstCell?.contentView as? UIListContentView)
        ?.directionalLayoutMargins?.useContents { leading }
        ?: UIListContentConfiguration.cellConfiguration().directionalLayoutMargins.useContents { leading }
    list.dataSource = null
    return IosListMetrics(
        sectionVertical = if (gap > 0.0) gap.toFloat().dp else DefaultCobraSpacing.sectionVertical,
        listItemHorizontal = if (leading > 0.0) leading.toFloat().dp else DefaultCobraSpacing.listItemHorizontal,
    )
}
