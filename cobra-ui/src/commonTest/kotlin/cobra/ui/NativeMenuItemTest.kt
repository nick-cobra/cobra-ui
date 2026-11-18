package cobra.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NativeMenuItemTest {

    @Test
    fun staleGenerationCannotDispatchAnOldAction() {
        val currentItems = listOf(
            NativeMenuItem(label = "Delete", id = "delete", onClick = {}),
        )

        assertNull(
            resolveNativeMenuItem(
                currentItems = currentItems,
                actionItemId = "delete",
                actionGeneration = 1,
                currentGeneration = 2,
            ),
        )
    }

    @Test
    fun currentActionResolvesByStableIdAfterRowsMove() {
        val currentItems = listOf(
            NativeMenuItem(label = "Archive", id = "archive", onClick = {}),
            NativeMenuItem(label = "Delete", id = "delete", onClick = {}),
        )

        assertEquals(
            "delete",
            resolveNativeMenuItem(
                currentItems = currentItems,
                actionItemId = "delete",
                actionGeneration = 3,
                currentGeneration = 3,
            )?.id,
        )
    }

    @Test
    fun anActionWhoseItemIsNoLongerInTheMenuCannotDispatch() {
        // The drop path #4024 suspected and instrumentation cleared: UIKit can invoke an action for a
        // row Compose has since removed — the drills item is built conditionally, so it is the one that
        // can vanish. The resolver must find nothing rather than dispatch by position.
        val currentItems = listOf(
            NativeMenuItem(label = "Archive", id = "archive", onClick = {}),
        )

        assertNull(
            resolveNativeMenuItem(
                currentItems = currentItems,
                actionItemId = "drills-library",
                actionGeneration = 5,
                currentGeneration = 5,
            ),
        )
    }

    @Test
    fun disabledCurrentActionCannotDispatch() {
        val currentItems = listOf(
            NativeMenuItem(label = "Delete", id = "delete", enabled = false, onClick = {}),
        )

        assertNull(
            resolveNativeMenuItem(
                currentItems = currentItems,
                actionItemId = "delete",
                actionGeneration = 4,
                currentGeneration = 4,
            ),
        )
    }
}
