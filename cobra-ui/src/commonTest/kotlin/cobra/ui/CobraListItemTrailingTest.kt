package cobra.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CobraListItemTrailingTest {
    @Test
    fun valueDefaultsToNoDisclosureAndImplementsValueEquality() {
        val plain = CobraListItemTrailing.Value("English")
        assertEquals("English", plain.text)
        assertFalse(plain.disclosure)
        assertEquals(CobraListItemTrailing.Value("English", disclosure = false), plain)
        assertEquals(CobraListItemTrailing.Value("English").hashCode(), plain.hashCode())
        assertNotEquals(CobraListItemTrailing.Value("English", disclosure = true), plain)
        assertNotEquals(CobraListItemTrailing.Value("French"), plain)
    }

    @Test
    fun switchImplementsEqualityAndInvokesCallback() {
        val received = mutableListOf<Boolean>()
        val callback: (Boolean) -> Unit = { received += it }
        val first = CobraListItemTrailing.Switch(true, callback)
        val same = CobraListItemTrailing.Switch(true, callback)
        val off = CobraListItemTrailing.Switch(false, callback)
        assertTrue(first.checked)
        assertEquals(same, first)
        assertEquals(same.hashCode(), first.hashCode())
        assertNotEquals(off, first)
        first.onChange(false)
        assertEquals(listOf(false), received)
    }

    @Test
    fun sealedSubtypesCoverAllFiveTrailingForms() {
        val all: List<CobraListItemTrailing> = listOf(
            CobraListItemTrailing.None,
            CobraListItemTrailing.Disclosure,
            CobraListItemTrailing.Checkmark,
            CobraListItemTrailing.Value("English", disclosure = true),
            CobraListItemTrailing.Switch(false) {},
        )
        val kinds = all.map { trailing ->
            when (trailing) {
                CobraListItemTrailing.None -> "none"
                CobraListItemTrailing.Disclosure -> "disclosure"
                CobraListItemTrailing.Checkmark -> "checkmark"
                is CobraListItemTrailing.Value -> "value:${trailing.text}:${trailing.disclosure}"
                is CobraListItemTrailing.Switch -> "switch:${trailing.checked}"
            }
        }
        assertEquals(
            listOf("none", "disclosure", "checkmark", "value:English:true", "switch:false"),
            kinds,
        )
    }
}
