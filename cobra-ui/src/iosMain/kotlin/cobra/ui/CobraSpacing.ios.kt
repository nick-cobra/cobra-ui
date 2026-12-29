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
import platform.UIKit.UIViewController
import platform.UIKit.indexPathForItem
import platform.UIKit.layoutWithListConfiguration
import platform.UIKit.systemMinimumLayoutMargins
import platform.darwin.NSInteger
import platform.darwin.NSObject

@OptIn(ExperimentalForeignApi::class)
private class SectionGapProbeDataSource : NSObject(), UICollectionViewDataSourceProtocol {
    override fun numberOfSectionsInCollectionView(collectionView: UICollectionView): NSInteger = 2
    override fun collectionView(collectionView: UICollectionView, numberOfItemsInSection: NSInteger): NSInteger = 1
    override fun collectionView(
        collectionView: UICollectionView,
        cellForItemAtIndexPath: NSIndexPath,
    ): UICollectionViewCell =
        collectionView.dequeueReusableCellWithReuseIdentifier("cell", forIndexPath = cellForItemAtIndexPath)
}

@OptIn(ExperimentalForeignApi::class)
private val IosSectionVertical: Dp by lazy { measureIosSectionVertical() }

@OptIn(ExperimentalForeignApi::class)
private val IosListItemHorizontal: Dp by lazy { measureIosListItemHorizontal() }

@OptIn(ExperimentalForeignApi::class)
internal fun UIViewController.leadingSystemMinimumMargin(): Dp {
    val leading = systemMinimumLayoutMargins.useContents { leading }
    return if (leading > 0.0) leading.toFloat().dp else DefaultCobraSpacing.screenHorizontal
}

@OptIn(ExperimentalForeignApi::class)
internal fun resolveIosSpacing(screenHorizontal: Dp): CobraSpacing = CobraSpacing(
    screenHorizontal = screenHorizontal,
    sectionVertical = IosSectionVertical,
    listItemHorizontal = IosListItemHorizontal,
)

@OptIn(ExperimentalForeignApi::class)
private fun measureIosListItemHorizontal(): Dp {
    val leading = UIListContentConfiguration.cellConfiguration().directionalLayoutMargins.useContents { leading }
    return if (leading > 0.0) leading.toFloat().dp else DefaultCobraSpacing.listItemHorizontal
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun measureIosSectionVertical(): Dp {
    val config = UICollectionLayoutListConfiguration(
        appearance = UICollectionLayoutListAppearance.UICollectionLayoutListAppearanceInsetGrouped,
    ).apply {
        headerMode = UICollectionLayoutListHeaderMode.UICollectionLayoutListHeaderModeNone
        footerMode = UICollectionLayoutListFooterMode.UICollectionLayoutListFooterModeNone
    }
    val layout = UICollectionViewCompositionalLayout.layoutWithListConfiguration(config)
    val list = UICollectionView(frame = CGRectMake(0.0, 0.0, 390.0, 400.0), collectionViewLayout = layout)
    // Pin the default text size so Dynamic Type cannot alter the measured section gap.
    list.traitOverrides.setPreferredContentSizeCategory(UIContentSizeCategoryLarge!!)
    val dataSource = SectionGapProbeDataSource()
    list.registerClass(UICollectionViewListCell.`class`(), forCellWithReuseIdentifier = "cell")
    list.dataSource = dataSource
    list.layoutIfNeeded()
    val first = list.layoutAttributesForItemAtIndexPath(NSIndexPath.indexPathForItem(0, inSection = 0))
    val second = list.layoutAttributesForItemAtIndexPath(NSIndexPath.indexPathForItem(0, inSection = 1))
    val gap = if (first != null && second != null) {
        second.frame.useContents { origin.y } - first.frame.useContents { origin.y + size.height }
    } else {
        0.0
    }
    list.dataSource = null
    return if (gap > 0.0) gap.toFloat().dp else DefaultCobraSpacing.sectionVertical
}
