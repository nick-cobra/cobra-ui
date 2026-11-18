package cobra.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class NativeAlertArchitectureTest {
    @Test
    fun iosUsesTheSharedSceneHostAndKeysItsLifetimeOnThePresenter() {
        val code = File("src/iosMain/kotlin/cobra/ui/NativeAlertDialog.ios.kt").readText()
        assertTrue(code.contains("LocalUIViewController.current"))
        assertTrue(code.contains("IosPresentationHost(hostController)"))
        assertTrue(code.contains("UIAlertController.alertControllerWithTitle"))
        assertTrue(code.contains("LaunchedEffect(presenter, spec)"))
        assertTrue(code.contains("DisposableEffect(presenter)"))
        assertTrue(!code.contains("UIApplication"))
    }

    @Test
    fun androidKeepsMaterialActionModifiersAndDestructiveColourMapping() {
        val code = File("src/androidMain/kotlin/cobra/ui/NativeAlertDialog.android.kt").readText()
        assertTrue(code.contains("AlertDialog("))
        assertTrue(code.contains("modifier = action.modifier"))
        assertTrue(code.contains("MaterialTheme.colorScheme.error"))
        listOf("androidConfirmButton", "androidAdditionalButton", "androidDismissButton")
            .forEach { assertTrue(code.contains("$it?.invoke()")) }
    }
}
