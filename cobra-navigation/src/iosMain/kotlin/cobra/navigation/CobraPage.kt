package cobra.navigation

import platform.UIKit.UIViewController

/**
 * One page for the Swift view `CobraTabStacks`, made in Kotlin.
 *
 * @param toolbar the navigation bar title and trailing actions for this page.
 * @param controller a new controller for each page.
 * @param mayClose called before Back closes the page. `false` keeps it.
 * @param askToClose called once after [mayClose] returned `false`, to show the app's question.
 */
public class CobraPage(
    public val toolbar: CobraToolbar,
    public val controller: UIViewController,
    mayClose: () -> Boolean = { true },
    askToClose: () -> Unit = {},
) {
    /**
     * One page for the Swift view `CobraTabStacks`, made in Kotlin with a fixed title and no bar buttons.
     *
     * @param title the title in the navigation bar.
     * @param controller a new controller for each page.
     * @param mayClose called before Back closes the page. `false` keeps it.
     * @param askToClose called once after [mayClose] returned `false`, to show the app's question.
     */
    public constructor(
        title: String,
        controller: UIViewController,
        mayClose: () -> Boolean = { true },
        askToClose: () -> Unit = {},
    ) : this(
        toolbar = CobraToolbar(title),
        controller = controller,
        mayClose = mayClose,
        askToClose = askToClose,
    )

    private val mayCloseNow = mayClose
    private val ask = askToClose

    public val title: String
        get() = toolbar.title

    public fun mayClose(): Boolean = mayCloseNow()

    public fun askToClose(): Unit = ask()
}
