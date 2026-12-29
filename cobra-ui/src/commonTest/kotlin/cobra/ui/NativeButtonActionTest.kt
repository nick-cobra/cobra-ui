package cobra.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class NativeButtonActionTest {
    @Test
    fun onlyTheCurrentCallbackOfAMountedButtonThatAcceptsTapsIsCalled() {
        val calls = mutableListOf<String>()
        val action = NativeButtonAction()
        action()
        action.update({ calls += "first" }, acceptsTaps = true)
        action()
        action.update({ calls += "second" }, acceptsTaps = true)
        action()
        action.update({ calls += "refused" }, acceptsTaps = false)
        action()
        action.update({ calls += "third" }, acceptsTaps = true)
        action()
        action.retire()
        action()
        assertEquals(listOf("first", "second", "third"), calls)
    }
}
