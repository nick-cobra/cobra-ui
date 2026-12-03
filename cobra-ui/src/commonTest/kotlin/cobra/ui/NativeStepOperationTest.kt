package cobra.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The native operation that mirrors a caller-owned stack. None of them is a user pop. */
class NativeStepOperationTest {
    @Test
    fun anUnchangedStackNeedsNoNativeOperation() {
        assertEquals(NativeStepOperation.Keep, nativeStepOperation(listOf("a", "b"), listOf("a", "b")))
    }

    @Test
    fun appendingOneStepPushesIt() {
        assertEquals(NativeStepOperation.Push, nativeStepOperation(listOf("a"), listOf("a", "b")))
    }

    @Test
    fun removingFromTheTopPopsBackToWhatRemains() {
        assertEquals(NativeStepOperation.PopTo(1), nativeStepOperation(listOf("a", "b"), listOf("a")))
        assertEquals(NativeStepOperation.PopTo(1), nativeStepOperation(listOf("a", "b", "c"), listOf("a")))
        assertEquals(NativeStepOperation.PopTo(2), nativeStepOperation(listOf("a", "b", "c"), listOf("a", "b")))
    }

    @Test
    fun replacingBelowTheTopSetsTheStackWithoutAnimation() {
        assertEquals(
            NativeStepOperation.SetStack(animated = false),
            nativeStepOperation(listOf("a", "b", "c"), listOf("a", "x", "c")),
        )
        assertEquals(
            NativeStepOperation.SetStack(animated = false),
            nativeStepOperation(listOf("a", "b", "c"), listOf("x", "c")),
        )
        assertEquals(
            NativeStepOperation.SetStack(animated = false),
            nativeStepOperation(listOf("c"), listOf("a", "c")),
        )
    }

    @Test
    fun replacingTheTopSetsTheStackWithAnimation() {
        assertEquals(
            NativeStepOperation.SetStack(animated = true),
            nativeStepOperation(listOf("a", "b"), listOf("a", "c")),
        )
        assertEquals(NativeStepOperation.SetStack(animated = true), nativeStepOperation(listOf("a"), listOf("b")))
    }

    @Test
    fun appendingSeveralStepsSetsTheStackWithAnimation() {
        assertEquals(
            NativeStepOperation.SetStack(animated = true),
            nativeStepOperation(listOf("a"), listOf("a", "b", "c")),
        )
    }

    @Test
    fun anEmptyStackIsRejected() {
        assertFailsWith<IllegalArgumentException> { nativeStepOperation(listOf("a"), emptyList()) }
    }
}
