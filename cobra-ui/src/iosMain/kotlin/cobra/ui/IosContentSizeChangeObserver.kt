package cobra.ui

import platform.Foundation.NSNotification
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIContentSizeCategoryDidChangeNotification

/** Subscribe on the main queue; the returned function removes this subscription. */
public fun interface IosContentSizeChangeObserver {
    public fun observe(onChange: () -> Unit): () -> Unit
}

public val UIKitContentSizeChangeObserver: IosContentSizeChangeObserver = IosContentSizeChangeObserver { onChange ->
    val observer = NSNotificationCenter.defaultCenter.addObserverForName(
        name = UIContentSizeCategoryDidChangeNotification,
        `object` = null,
        queue = NSOperationQueue.mainQueue,
    ) { _: NSNotification? -> onChange() }
    val dispose: () -> Unit = { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    dispose
}
