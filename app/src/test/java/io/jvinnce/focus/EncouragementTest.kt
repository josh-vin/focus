package io.jvinnce.focus

import io.jvinnce.focus.core.Encouragement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncouragementTest {
    private val dayMs = 86_400_000L

    @Test
    fun countsDays() {
        assertEquals(0, Encouragement.day(0, 5 * dayMs))
        assertEquals(1, Encouragement.day(dayMs, dayMs))
        assertEquals(1, Encouragement.day(dayMs, 0)) // the date was set back
        assertEquals(12, Encouragement.day(dayMs, 12 * dayMs + 5))
    }

    @Test
    fun repeatsOnlyWhatTheyWrote() {
        assertNull(Encouragement.reminder("  "))
        assertTrue(Encouragement.beforeLeaving("Time with the kids", 12).contains("You wrote: “Time with the kids”"))
        assertTrue(Encouragement.beforeLeaving("", 12).contains("day 12"))
        assertFalse(Encouragement.beforeLeaving("", 1).contains("You wrote"))
        assertFalse(Encouragement.beforeLeaving("", 1).contains("day 1"))
    }
}
