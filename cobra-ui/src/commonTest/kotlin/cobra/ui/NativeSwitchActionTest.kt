package cobra.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class NativeSwitchActionTest {
    @Test
    fun onlyTheCurrentCallbackOfAMountedEnabledSwitchIsCalled() {
        val calls = mutableListOf<String>()
        val action = NativeSwitchAction()
        action(true)
        action.update({ calls += "first $it" }, enabled = true)
        action(true)
        action.update({ calls += "second $it" }, enabled = true)
        action(false)
        action.update({ calls += "disabled $it" }, enabled = false)
        action(true)
        action.update(null, enabled = true)
        action(true)
        action.update({ calls += "third $it" }, enabled = true)
        action(true)
        action.retire()
        action(false)
        assertEquals(listOf("first true", "second false", "third true"), calls)
    }
}
