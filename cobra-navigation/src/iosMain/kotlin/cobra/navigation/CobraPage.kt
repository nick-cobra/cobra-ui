package cobra.navigation

import platform.UIKit.UIViewController

/**
 * One page for the Swift view `CobraTabStacks`, made in Kotlin.
 *
 * @param title the title in the navigation bar.
 * @param controller a new controller for each page.
 * @param mayClose called before Back closes the page. `false` keeps it.
 * @param askToClose called once after [mayClose] returned `false`, to show the app's question.
 */
public class CobraPage(
    public val title: String,
    public val controller: UIViewController,
    mayClose: () -> Boolean = { true },
    askToClose: () -> Unit = {},
) {
    private val mayCloseNow = mayClose
    private val ask = askToClose

    public fun mayClose(): Boolean = mayCloseNow()

    public fun askToClose(): Unit = ask()
}
