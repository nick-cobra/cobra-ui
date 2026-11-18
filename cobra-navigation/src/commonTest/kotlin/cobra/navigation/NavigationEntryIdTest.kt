package cobra.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class NavigationEntryIdTest {
    @Test
    fun identityIsOpaqueAndHasValueEquality() {
        assertEquals(NavigationEntryId("tasks/1"), NavigationEntryId("tasks/1"))
        assertNotEquals(NavigationEntryId("tasks/1"), NavigationEntryId("tasks/2"))
        assertEquals("context:mount:entry", NavigationEntryId("context:mount:entry").value)
    }
}
