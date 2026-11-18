package cobra.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Structural pins complement real UIKit action and installed-host layout tests. */
class NativeMenuArchitectureTest {
    @Test
    fun iosAnchorPresentsItsMenuFromASingleTapOnOneOverlay() {
        val anchor = sourceOf(rawSourceOf("NativeOverflowMenu.ios.kt").functionBody(IOS_ANCHOR))

        assertTrue(anchor.contains("UIKitView("))
        assertTrue(
            anchor.split("UIKitView(").drop(1).size == 1,
            "the iOS anchor must install exactly one interop overlay",
        )
        assertTrue(anchor.contains("contentAlignment = Alignment.Center"))
        assertTrue(
            anchor.indexOf("content()") < anchor.indexOf("UIKitView("),
            "the overlay must be laid over the content, not before it",
        )
        assertTrue(anchor.contains(".matchParentSize()"))
        assertTrue(!anchor.contains(".fillMaxSize()"))
    }

    @Test
    fun iosOverlayIsAMenuPresentingButtonAndNothingElse() {
        val host = sourceOf(rawSourceOf("NativeOverflowMenu.ios.kt").functionBody(IOS_HOST))

        assertTrue(
            host.contains("showsMenuAsPrimaryAction = true"),
            "without this the UIButton needs a second tap to open the menu and then a UIKit " +
                "hold-to-reveal gesture, which is not the Android contract",
        )
        assertTrue(host.contains("button.menu = currentMenu"))
        assertTrue(host.contains("UIMenu.menuWithTitle("))
        assertTrue(
            host.split("addAction(").drop(1).size == 2,
            "the overlay owns exactly one interaction: touch-down presents, touch-cancel clears",
        )
        assertTrue(host.contains("UIControlEventTouchDown"))
        assertTrue(host.contains("UIControlEventTouchCancel"))
        assertTrue(
            !host.contains("TouchUpInside"),
            "a touch-up handler would fire after the menu already opened, duplicating the interaction",
        )
    }

    @Test
    fun androidAnchorStaysPassiveSoTheContentKeepsTheOnlyTap() {
        val anchor = sourceOf(rawSourceOf("NativeOverflowMenu.android.kt").functionBody(ANDROID_ANCHOR))

        assertTrue(anchor.contains("content()"))
        assertTrue(anchor.contains("DropdownMenu("))
        assertTrue(
            !anchor.contains("clickable") && !anchor.contains("IconButton("),
            "the Android anchor renders no trigger of its own — the popup is laid over nothing and " +
                "the caller's affordance is the tap target. If the anchor ever grows one, the " +
                "call-site rule below is the wrong place to look for the bug.",
        )
    }

    @Test
    fun everySharedItemReachesTheUiMenuWithItsOwnState() {
        val host = sourceOf(rawSourceOf("NativeOverflowMenu.ios.kt").functionBody(IOS_HOST))

        assertTrue(
            host.contains("title = item.label"),
            "each NativeMenuItem must become a UIAction carrying its own label, or the iOS menu " +
                "silently shows a different list from the one commonMain built",
        )
        assertTrue(host.contains("!item.enabled -> UIMenuElementAttributesDisabled"))
        assertTrue(host.contains("item.destructive -> UIMenuElementAttributesDestructive"))
        assertTrue(
            host.contains("UIMenuElementState.UIMenuElementStateOn"),
            "a selected item must reach UIKit as on, not as an unmarked row",
        )
        // UIKit cannot group an action list without an inner UIMenu per group; the divider flag is
        // what turns one flat list into sections, so its loss would change the menu's shape silently.
        assertTrue(host.contains("item.dividerBefore && index > 0"))

    }

    private companion object {
        const val IOS_ANCHOR = "actual fun NativeMenuAnchor("
        const val IOS_HOST = "internal class IosNativeOverflowMenuHost("
        const val ANDROID_ANCHOR = "actual fun NativeMenuAnchor("
    }

    private fun rawSourceOf(fileName: String): String {
        val sourceSet = if (fileName.contains(".ios.")) "iosMain" else "androidMain"
        return File("src/$sourceSet/kotlin/cobra/ui/$fileName").readText()
    }

    /** The declaration from [signature] to its closing brace, found by brace matching. */
    private fun String.functionBody(signature: String): String {
        val start = indexOf(signature)
        check(start >= 0) { "$signature is missing — this rule exists to guard it" }
        val opening = indexOf('{', start)
        check(opening >= 0) { "$signature has no body" }

        var depth = 0
        for (index in opening..lastIndex) {
            when (this[index]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return substring(start, index + 1)
                }
            }
        }
        error("unbalanced braces after $signature")
    }

    private fun sourceOf(rawSource: String): String = rawSource.lines()
        .map { it.trimStart() }
        .filterNot {
            it.startsWith("import ") || it.startsWith("//") || it.startsWith("*") ||
                it.startsWith("/*")
        }
        .joinToString("\n")
}
