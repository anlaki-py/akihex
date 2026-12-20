package hex.anlaki.dev

import org.junit.Assert.assertEquals
import org.junit.Test

class PillTest {
    @Test fun bothTipsRetainExactlyTheCenterRow() {
        for (width in listOf(25f, 44f, 64f, 68f)) {
            assertEquals(0f, pillHalfSpan(-1f, width, 13f), 0f)
            assertEquals(0f, pillHalfSpan(1f, width, 13f), 0f)
        }
    }

    @Test fun straightSectionStaysFullHeightAndCapsFollowTheCircle() {
        // With half-width 20 and radius 5, the cap begins at x = 15.
        assertEquals(5f, pillHalfSpan(0f, 20f, 5f), 0f)
        assertEquals(5f, pillHalfSpan(0.75f, 20f, 5f), 0f)
        assertEquals(4f, pillHalfSpan(0.9f, 20f, 5f), 0.0001f)
        assertEquals(4f, pillHalfSpan(-0.9f, 20f, 5f), 0.0001f)
    }
}
