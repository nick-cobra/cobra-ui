package cobra.ui

import kotlin.test.Test
import kotlin.test.assertFailsWith

class NativeSegmentsTest {
    private fun segments(count: Int) = List(count) { NativeSegment("id$it", "Label $it") }

    private fun assertRefused(segments: List<NativeSegment>, selectedId: String = "id0") {
        assertFailsWith<IllegalArgumentException> { requireSegments(segments, selectedId) }
    }

    @Test fun oneSegmentIsRefused() = assertRefused(segments(1))

    @Test fun sixSegmentsAreRefused() = assertRefused(segments(6))

    @Test fun aRepeatedIdIsRefused() = assertRefused(segments(2) + NativeSegment("id0", "Another label"))

    @Test fun anUnknownSelectedIdIsRefused() = assertRefused(segments(3), selectedId = "id3")

    @Test fun twoSegmentsAreAccepted() = requireSegments(segments(2), "id1")

    @Test fun fiveSegmentsAreAccepted() = requireSegments(segments(5), "id4")

    @Test fun equalLabelsAreAccepted() = requireSegments(listOf(NativeSegment("a", "Same"), NativeSegment("b", "Same")), "a")
}
