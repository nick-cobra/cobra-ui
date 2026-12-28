package cobra.ui

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class NativeIconTest {
    private fun image(name: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).build()

    @Test
    fun iconsWithTheSameImagesAreEqual() {
        val icon = NativeIcon("trash", image("a"))
        assertEquals(icon, NativeIcon("trash", image("a")))
        assertEquals(icon.hashCode(), NativeIcon("trash", image("a")).hashCode())
        assertNotEquals(icon, NativeIcon("folder", image("a")))
        assertNotEquals(icon, NativeIcon("trash", image("b")))
    }

    @Test
    fun aCopiedItemKeepsItsIcon() {
        val item = NativeMenuItem("Delete", {}, icon = NativeIcon("trash", image("a")))
        assertEquals(item.icon, item.copy(enabled = false).icon)
        assertEquals(null, item.copy(icon = null).icon)
    }
}
