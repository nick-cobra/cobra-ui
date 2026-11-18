package cobra.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativePickerArchitectureTest {
    @Test
    fun iosActualUsesRealUIKitPickersInsideTheMediumNativeSheet() {
        val rawSource = File("src/iosMain/kotlin/cobra/ui/NativePickerSheets.ios.kt").readText()
        val source = codeOf(rawSource)

        assertTrue(source.contains("UIKitView("))
        assertTrue(source.contains("UIDatePicker("))
        assertTrue(source.contains("UIDatePickerStyleInline"))
        assertTrue(source.contains("UIDatePickerStyleWheels"))
        assertTrue(source.contains("NativeSheet("))
        assertTrue(source.contains("detent: NativeSheetDetent = NativeSheetDetent.Medium"))
        assertTrue(source.contains("NativeSheetDetent.Large"))
        assertTrue(source.contains("NativePickerPresentationState("))
        assertTrue(source.contains("NativePickerCallbackWiring("))
        assertEquals(2, Regex("val session = remember \\{").findAll(source).count())
        assertTrue(source.contains("SideEffect {"))
        assertTrue(source.contains("target = session.changeTarget"))
        assertTrue(source.contains("modifier = Modifier.weight(1f)"))
        assertTrue(source.contains("disabledContentColor = MaterialTheme.colorScheme.onSurface"))
        assertTrue(!source.contains("UIApplication"))
        assertTrue(!source.contains("overrideUserInterfaceStyle"))
        assertTrue(!rawSource.lineSequence().any { it.trim().startsWith("locale =") })
    }

    @Test
    fun androidActualRetainsTheExistingMaterialContainersAndClockCycleRekey() {
        val source = codeOf(File("src/androidMain/kotlin/cobra/ui/NativePickerSheets.android.kt").readText())

        assertTrue(source.contains("DatePickerDialog("))
        assertTrue(source.contains("DatePicker(state ="))
        assertTrue(source.contains("AlertDialog("))
        assertTrue(source.contains("TimeInput(state ="))
        assertTrue(source.contains("rememberNativeUses24HourClock()"))
        assertTrue(source.contains("key(initial, uses24Hour)"))
        assertTrue(source.contains("if (!committed)"))
    }

    private fun codeOf(rawSource: String): String = rawSource.lines()
        .map { it.trimStart() }
        .filterNot { it.startsWith("import ") || it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
        .joinToString("\n")
}
