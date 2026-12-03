package cobra.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class NativeStepSheetArchitectureTest {
    private val ios: String by lazy {
        listOf("NativeStepSheet.ios.kt", "IosStepSheetPresenter.kt").joinToString("\n") { name ->
            val file = File("src/iosMain/kotlin/cobra/ui/$name")
            check(file.isFile) { "Missing owning source: $file" }
            file.readLines().filterNot {
                val line = it.trimStart()
                line.startsWith("import ") || line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")
            }.joinToString("\n")
        }
    }

    @Test
    fun theRootUsesTheSystemCloseItem() {
        assertTrue(ios.contains("barButtonSystemItem = UIBarButtonSystemItemClose"))
        assertTrue(Regex("UIBarButtonItem\\(").findAll(ios).count() == 1, "the system close is the only bar item")
    }

    @Test
    fun noBackImageTitleOrTintReplacesTheSystemBack() {
        listOf(
            "backButtonTitle", "backBarButtonItem", "backIndicatorImage", "backIndicatorTransitionMaskImage",
            "backButtonDisplayMode", "setBackIndicator", "tintColor", "setTintColor", "UIBarAppearance",
            "UINavigationBarAppearance", "UIImage", "customView", "hidesBackButton",
        ).forEach { forbidden -> assertTrue(!ios.contains(forbidden), "the step bar must stay system drawn: $forbidden") }
    }
}
