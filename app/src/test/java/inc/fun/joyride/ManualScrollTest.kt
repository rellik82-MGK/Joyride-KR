package inc.`fun`.joyride.skydive

import org.junit.Assert.*
import org.junit.Test

class ManualScrollTest {
    private val manual = ManualScroll()
    private val page = ByteArray(96 * 144)
    private val next = page.copyOf().apply { fill(100, 3500, 4700) }

    @Test fun resumesOnceWithoutAccessibilityEventsAfterNewFrame() {
        manual.begin(page)
        assertFalse(manual.settled(100, next))
        assertFalse(manual.settled(280, next))
        assertTrue(manual.settled(460, next))
        manual.awaitFrame(7)
        assertTrue(manual.blocked)
        assertFalse(manual.consume(6))
        assertTrue(manual.consume(7))
        assertFalse(manual.consume(7))
        assertFalse(manual.blocked)
    }
    @Test fun tapBannerAndArrowAloneNeverResume() {
        manual.begin(page)
        manual.motion(100)
        val overlay = page.copyOf().apply {
            fill(120, 0, 96 * 25)
            for (row in 70..120) fill(90, row * 96 + 43, row * 96 + 54)
        }
        for (time in 200L..7500L step 180) assertFalse(manual.settled(time, overlay))
    }
    @Test fun bounceBackAndWindowChangeCancelContinuation() {
        manual.begin(page)
        assertFalse(manual.settled(100, next))
        assertFalse(manual.settled(240, page))
        assertFalse(manual.settled(800, page))
        manual.awaitFrame(3)
        manual.clear()
        assertFalse(manual.consume(3))
    }
    @Test fun waitsForFlingToSettle() {
        manual.begin(page)
        manual.settled(0, next)
        manual.motion(320)
        assertFalse(manual.settled(360, next))
        assertTrue(manual.settled(720, next))
    }
}
