package cobra.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CobraTypographyTest {
    private val largeTitle = TextStyle(fontSize = 34.sp)
    private val title = TextStyle(fontSize = 22.sp)
    private val headline = TextStyle(fontSize = 17.sp)
    private val body = TextStyle(fontSize = 16.sp)
    private val secondary = TextStyle(fontSize = 15.sp)
    private val caption = TextStyle(fontSize = 13.sp)
    private val title1 = TextStyle(fontSize = 28.sp)
    private val title3 = TextStyle(fontSize = 20.sp)
    private val callout = TextStyle(fontSize = 16.5.sp)
    private val caption2 = TextStyle(fontSize = 11.sp)

    @Test
    fun sixArgSourceCallDefaultsTheFourNewStylesToExistingOnes() {
        val typography = CobraTypography(
            largeTitle = largeTitle,
            title = title,
            headline = headline,
            body = body,
            secondary = secondary,
            caption = caption,
        )

        assertEquals(title, typography.title1)
        assertEquals(title, typography.title3)
        assertEquals(body, typography.callout)
        assertEquals(caption, typography.caption2)
    }

    @Test
    fun tenArgConstructionCopyDestructuringAndEqualityIncludeAllTenStyles() {
        val full = CobraTypography(
            largeTitle = largeTitle,
            title = title,
            headline = headline,
            body = body,
            secondary = secondary,
            caption = caption,
            title1 = title1,
            title3 = title3,
            callout = callout,
            caption2 = caption2,
        )

        assertEquals(title1, full.title1)
        assertEquals(title3, full.title3)
        assertEquals(callout, full.callout)
        assertEquals(caption2, full.caption2)

        val (c1, c2, c3, c4, c5, c6, c7, c8, c9, c10) = full
        assertEquals(listOf(largeTitle, title, headline, body, secondary, caption, title1, title3, callout, caption2),
            listOf(c1, c2, c3, c4, c5, c6, c7, c8, c9, c10))

        val (p1, p2, p3, p4, p5, p6) = full
        assertEquals(listOf(largeTitle, title, headline, body, secondary, caption), listOf(p1, p2, p3, p4, p5, p6))

        val updatedBody = TextStyle(fontSize = 18.sp)
        val copied = full.copy(body = updatedBody)
        assertEquals(updatedBody, copied.body)
        assertEquals(title1, copied.title1)
        assertEquals(title3, copied.title3)
        assertEquals(callout, copied.callout)
        assertEquals(caption2, copied.caption2)
        assertNotEquals(full, copied)

        val updatedCaption2 = TextStyle(fontSize = 12.sp)
        val copiedNew = full.copy(caption2 = updatedCaption2)
        assertEquals(updatedCaption2, copiedNew.caption2)
        assertNotEquals(full, copiedNew)
        assertEquals(full, copiedNew.copy(caption2 = caption2))
        assertEquals(full.hashCode(), copiedNew.copy(caption2 = caption2).hashCode())
    }
}
