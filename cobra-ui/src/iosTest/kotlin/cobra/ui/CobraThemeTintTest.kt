package cobra.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.setValue
import platform.UIKit.UIColor
import platform.UIKit.UITraitCollection
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.systemBlueColor
import platform.UIKit.systemGreenColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The accent of a [CobraTheme] in a page whose tint UIKit dims, as it does behind an alert, or the app changes. */
class CobraThemeTintTest {
    private var shown by mutableStateOf(true)
    private var dark by mutableStateOf<Boolean?>(false)
    private var seen: Color? = null

    @Test
    fun theAccentIsGreyOnlyWhileThePageIsDimmed() = themeWindow(UIColor.greenColor) {
        assertEquals(Color.Green, seen)

        dimTint(true)
        assertGrey()

        dimTint(false)
        assertEquals(Color.Green, seen, "no longer dimmed")
    }

    @Test
    fun aThemeThatChangesWhileThePageIsDimmedHasItsColourAfterwards() = themeWindow(UIColor.systemGreenColor) {
        val darkAccent = recordDarkAccent()
        assertNotEquals(darkAccent, seen)

        dimTint(true)
        changeToDark()
        assertGrey()

        dimTint(false)
        assertEquals(darkAccent, seen, "no longer dimmed")
    }

    @Test
    fun aThemeFirstShownWhileThePageIsDimmedHasItsColourAfterwards() {
        var darkAccent: Color? = null
        themeWindow(UIColor.systemGreenColor) { darkAccent = recordDarkAccent() }
        seen = null
        shown = false
        dark = true
        themeWindow(UIColor.systemGreenColor) {
            dimTint(true)
            assertNull(seen, "no theme yet")

            shown = true
            settle()
            assertGrey()

            dimTint(false)
            assertEquals(darkAccent, seen, "no longer dimmed")
        }
    }

    @Test
    fun theGreyIsThatOfThePageWhenTheSystemGoesDark() {
        dark = null
        themeWindow(UIColor.systemGreenColor) {
            setStyle(UIUserInterfaceStyle.UIUserInterfaceStyleLight)
            dimTint(true)
            val lightGrey = tint
            setStyle(UIUserInterfaceStyle.UIUserInterfaceStyleDark)
            assertNotEquals(lightGrey, tint)
            assertGrey()
        }
    }

    @Test
    fun theAccentFollowsANewTint() = themeWindow(UIColor.greenColor) {
        assertEquals(Color.Green, seen)

        setTint(UIColor.redColor)
        assertEquals(Color.Red, seen)
    }

    @Test
    fun aNewTintWhileThePageIsDimmedIsTheAccentAfterwards() = themeWindow(UIColor.greenColor) {
        dimTint(true)
        setTint(UIColor.redColor)
        dimTint(false)
        assertEquals(Color.Red, seen)
    }

    @Test
    fun anAppsOwnAccentIgnoresTheTint() {
        val accent = Color(0xFF0052CC)
        themeWindow(UIColor.systemGreenColor, accent) {
            assertEquals(accent, seen, "light")
            assertEquals(accent, recordDarkAccent(), "dark")
            assertEquals(accent, seen, "light again")
            dimTint(true)
            assertEquals(accent, seen, "dimmed")
            changeToDark()
            assertEquals(accent, seen, "dark while dimmed")
            setTint(UIColor.redColor)
            assertEquals(accent, seen, "a new tint while dimmed")
            dimTint(false)
            assertEquals(accent, seen, "no longer dimmed")
            setTint(UIColor.greenColor)
            assertEquals(accent, seen, "a new tint")

            dark = null
            setStyle(UIUserInterfaceStyle.UIUserInterfaceStyleLight)
            assertEquals(accent, seen, "the page is light")
            dimTint(true)
            assertEquals(accent, seen, "the light page is dimmed")
            setStyle(UIUserInterfaceStyle.UIUserInterfaceStyleDark)
            assertEquals(accent, seen, "the page goes dark while dimmed")
            dimTint(false)
            assertEquals(accent, seen, "the dark page is no longer dimmed")
        }
    }

    @Test
    fun withoutATintTheAccentIsSystemBlue() {
        val controller = UIViewController(nibName = null, bundle = null)
        themeIn({ controller }) {
            assertNull(controller.viewIfLoaded, "no view, so no tint")
            assertEquals(systemBlue(UIUserInterfaceStyle.UIUserInterfaceStyleLight), seen, "light")
            changeToDark()
            assertEquals(systemBlue(UIUserInterfaceStyle.UIUserInterfaceStyleDark), seen, "dark")
        }
    }

    /** The theme reads the tint while it is composed. Its observer joins the view after that. */
    @Test
    fun theAccentStartsWithTheTintAndIsReadAgainWhenTheObserverIsAdded() {
        val controller = UIViewController(nibName = null, bundle = null)
        controller.view.tintColor = UIColor.greenColor
        val accents = mutableListOf<Color>()
        buttonWindow({
            CompositionLocalProvider(LocalUIViewController provides controller) {
                CobraTheme(darkTheme = false) {
                    accents += CobraTheme.colors.accent
                    controller.view.tintColor = UIColor.redColor
                }
            }
        }) {
            assertEquals(listOf(Color.Green, Color.Red), accents.distinct())
        }
    }

    /** The observer's own tint is system blue before and after it joins this view, so UIKit does not report it. */
    @Test
    fun aTintTakenAwayBeforeTheObserverIsAddedIsNotTheAccent() {
        val controller = UIViewController(nibName = null, bundle = null)
        controller.view.tintColor = UIColor.greenColor
        val accents = mutableListOf<Color>()
        buttonWindow({
            CompositionLocalProvider(LocalUIViewController provides controller) {
                CobraTheme(darkTheme = false) {
                    accents += CobraTheme.colors.accent
                    controller.view.setValue(null, forKey = "tintColor")
                }
            }
        }) {
            val systemBlue = systemBlue(UIUserInterfaceStyle.UIUserInterfaceStyleLight)
            assertEquals(listOf(Color.Green, systemBlue), accents.distinct())
        }
    }

    @Test
    fun theAccentIsTheTintOfTheThemesOwnController() {
        val (first, second) = listOf(UIColor.greenColor, UIColor.redColor).map { tint ->
            UIViewController(nibName = null, bundle = null).apply { view.tintColor = tint }
        }
        var controller by mutableStateOf(first)
        val accentsOfTheSecond = mutableListOf<Color>()
        buttonWindow({
            CompositionLocalProvider(LocalUIViewController provides controller) {
                CobraTheme(darkTheme = false) {
                    seen = CobraTheme.colors.accent
                    if (LocalUIViewController.current === second) accentsOfTheSecond += CobraTheme.colors.accent
                }
            }
        }) {
            assertEquals(Color.Green, seen, "the first controller")
            controller = second
            settle()
            assertEquals(listOf(Color.Red), accentsOfTheSecond.distinct(), "every accent of the second controller")
            first.view.tintColor = UIColor.blueColor
            settle()
            assertEquals(Color.Red, seen, "a new tint in the first controller")
            second.view.tintColor = UIColor.blueColor
            settle()
            assertEquals(Color.Blue, seen, "a new tint in the second controller")
        }
    }

    @Test
    fun aViewThatLoadsWhileTheThemeIsFirstComposedIsFollowed() {
        val controller = UIViewController(nibName = null, bundle = null)
        val accents = mutableListOf<Color>()
        buttonWindow({
            CompositionLocalProvider(LocalUIViewController provides controller) {
                CobraTheme(darkTheme = false) {
                    accents += CobraTheme.colors.accent
                    if (controller.viewIfLoaded == null) controller.view.tintColor = UIColor.greenColor
                }
            }
        }) {
            val systemBlue = systemBlue(UIUserInterfaceStyle.UIUserInterfaceStyleLight)
            assertEquals(listOf(systemBlue, Color.Green), accents.distinct(), "the tint of the view that was loaded")

            controller.view.tintColor = UIColor.redColor
            settle()
            assertEquals(Color.Red, accents.last(), "a new tint")
        }
    }

    @Test
    fun aViewThatLoadsLaterGivesItsTintWhenTheThemeChanges() = lateViewWindow {
        changeToDark()
        assertEquals(Color.Green, seen)
    }

    @Test
    fun theAccentFollowsALateViewFirstSeenWhileThePageIsDimmed() = lateViewWindow {
        dimTint(true)
        changeToDark()
        assertGrey()

        dimTint(false)
        assertEquals(Color.Green, seen, "no longer dimmed")

        setTint(UIColor.redColor)
        assertEquals(Color.Red, seen, "a new tint")
    }

    /** The theme's controller loads its view, in a window with a green tint, only after the theme was first shown. */
    @OptIn(ExperimentalForeignApi::class)
    private fun lateViewWindow(inspect: ButtonWindow.() -> Unit) {
        val controller = UIViewController(nibName = null, bundle = null)
        themeIn({ controller }) {
            assertEquals(systemBlue(UIUserInterfaceStyle.UIUserInterfaceStyleLight), seen, "no tint yet")
            assertNull(controller.viewIfLoaded)
            val window = UIWindow(frame = CGRectMake(0.0, 0.0, 402.0, 874.0))
            window.tintColor = UIColor.greenColor
            window.rootViewController = controller
            window.hidden = false
            try {
                ButtonWindow(window, controller.view).apply {
                    settle()
                    inspect()
                }
            } finally {
                window.hidden = true
                window.rootViewController = null
            }
        }
    }

    private fun themeIn(controller: () -> UIViewController, inspect: ButtonWindow.() -> Unit) = buttonWindow({
        CompositionLocalProvider(LocalUIViewController provides controller()) {
            CobraTheme(darkTheme = dark) { seen = CobraTheme.colors.accent }
        }
    }, inspect = inspect)

    private fun systemBlue(style: UIUserInterfaceStyle): Color =
        UIColor.systemBlueColor.toComposeColor(UITraitCollection.traitCollectionWithUserInterfaceStyle(style))

    private fun themeWindow(tint: UIColor, accent: Color? = null, inspect: ButtonWindow.() -> Unit) = buttonWindow({
        if (shown) CobraTheme(darkTheme = dark, accent = accent) { seen = CobraTheme.colors.accent }
    }, tint = tint, inspect = inspect)

    /** Leaves the theme light. */
    private fun ButtonWindow.recordDarkAccent(): Color? {
        val light = seen
        changeToDark()
        val recorded = seen
        dark = false
        settle()
        assertEquals(light, seen)
        return recorded
    }

    private fun ButtonWindow.changeToDark() {
        dark = true
        settle()
    }

    /** The accent is the page's own tint, and UIKit has taken the colour out of that. */
    private fun ButtonWindow.assertGrey() {
        assertEquals(tint.red, tint.green, "the page's tint is grey")
        assertEquals(tint.green, tint.blue, "the page's tint is grey")
        assertEquals(tint, seen, "dimmed")
    }
}
