package cobra.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class NativeSheetArchitectureTest {
    private fun source(path: String, fileName: String? = null): String {
        val directory = File("src/$path/kotlin/cobra/ui")
        check(directory.isDirectory) { "Missing owning source directory: $directory" }
        return directory.walkTopDown().filter {
            it.extension == "kt" && (fileName == null || it.name == fileName)
        }.joinToString("\n") { file ->
            file.readLines().filterNot {
                val line = it.trimStart()
                line.startsWith("import ") || line.startsWith("//") || line.startsWith("*") || line.startsWith("/*")
            }.joinToString("\n")
        }
    }

    @Test
    fun thePresentedRootReceivesOnlyExplicitThemeAndFeatureOwners() {
        val code = source("iosMain", "NativeSheet.ios.kt")
        assertTrue(code.contains("ComposeUIViewController("))
        assertTrue(code.contains("opaque = !transparent"))
        assertTrue(code.contains("SheetHost(environment, transparent = transparent) { content.value() }"))
        assertTrue(code.contains("LocalNativeSheetDismissButton provides hasDismissButton"))
        assertTrue(code.contains("current.themedRoot {"))
        assertTrue(code.contains("LocalViewModelStoreOwner provides current.viewModelStoreOwner"))
        assertTrue(code.contains("LocalLifecycleOwner provides current.lifecycleOwner"))
        assertTrue(!code.contains("currentCompositionLocalContext"))
        val common = source("commonMain", "NativePresentationEnvironment.kt")
        assertTrue(common.contains("LocalViewModelStoreOwner.current"))
        assertTrue(common.contains("LocalLifecycleOwner.current"))
    }

    /** `SheetKeyboardTest` covers what the setting does. This covers that both sheets use it. */
    @Test
    fun bothSheetsLeaveTheKeyboardToTheirHost() {
        val sheet = source("iosMain", "NativeSheet.ios.kt")
        assertTrue(sheet.contains("onFocusBehavior = OnFocusBehavior.DoNothing"))
        assertTrue(sheet.contains("configure = { showSheetContent(transparent) }"))
        assertTrue(source("iosMain", "NativeStepSheet.ios.kt").contains("configure = { showSheetContent(transparent) }"))
    }

    /** A sample UI test covers what the default does. This covers that the function keeps it and names both choices. */
    @Test
    fun thePublicControllerKeepsComposesFocusBehaviourAndNamesBothChoices() {
        val file = File("src/iosMain/kotlin/cobra/ui/CobraUIContentController.kt").readText()
        val (documentation, function) = file.substringAfter("/**").split("*/", limit = 2)
        assertTrue(documentation.contains("OnFocusBehavior.FocusableAboveKeyboard"))
        assertTrue(documentation.contains("OnFocusBehavior.DoNothing"))
        assertTrue(function.trim().endsWith("ComposeUIViewController(content = content)"))
    }

    @Test
    fun theSheetUsesItsOwnSceneAndReplacesBothEffectsWithThePresenter() {
        val code = source("iosMain", "NativeSheet.ios.kt")
        val host = source("iosMain", "IosPresentationHost.kt")
        assertTrue(code.contains("LocalUIViewController.current"))
        assertTrue(code.contains("IosPresentationHost(host)"))
        assertTrue(host.contains("presentedViewController"))
        assertTrue(host.contains("isBeingDismissed"))
        assertTrue(!(code + host).contains("UIApplication"))
        val effects = code.split("LaunchedEffect(").drop(1).size
        val keyed = code.split("LaunchedEffect(presenter,").drop(1).size
        assertTrue(effects > 0 && effects == keyed)
    }

    @Test
    fun allProductionSourcesStayIndependentOfCobra() {
        listOf("commonMain", "androidMain", "iosMain").forEach { set ->
            File("src/$set").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
                val code = file.readText()
                listOf("app.cobrahq", "AppContainer", "ThemeMode", "cobrahq.shared.generated.resources", "ContextSelectorOption", "CobraIcons")
                    .forEach { forbidden -> assertTrue(!code.contains(forbidden), "$file contains $forbidden") }
            }
        }
    }
}
