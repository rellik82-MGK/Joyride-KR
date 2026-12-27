package inc.`fun`.joyride.skydive

import org.junit.Assert.*
import org.junit.Test

class ScrollWatchTest {
    private val watch = ScrollWatch()
    private val still = ByteArray(96 * 144) { 90 }
    private val moved = still.copyOf().apply { fill(180.toByte(), 4000, 4700) }

    private fun scroll(at: Long, y: Int = 500) {
        watch.start(270, 970, at)
        watch.finish(270, y, 540, 1170, at + 100)
    }

    @Test fun twoStalledSwipesShowOnlyOnceAfterSettling() {
        watch.sample(0, still)
        scroll(50)
        assertNull(watch.sample(500, still))
        scroll(750)
        assertNull(watch.sample(1199, still))
        val cursor = still.copyOf().apply { fill(0, 7200, 7310) }
        assertEquals(SwipeDirection.UP, watch.sample(1200, cursor))
        assertNull(watch.sample(1450, still))
    }

    @Test fun realMovementOrAnInterveningChangeRestartsCount() {
        watch.sample(0, still)
        scroll(100)
        watch.sample(600, still)
        watch.sample(850, moved)
        scroll(900)
        assertNull(watch.sample(1500, moved))
        scroll(1550)
        assertNull(watch.sample(2200, still))
    }

    @Test fun reversedSwipeAndChangedWindowNeverReusePreviousAttempt() {
        watch.sample(0, still)
        scroll(100)
        watch.sample(600, still)
        scroll(700, 1130)
        assertNull(watch.sample(1300, still))
        watch.reset()
        watch.sample(1350, still)
        scroll(1400, 1130)
        assertNull(watch.sample(1900, still))
    }

    @Test fun ignoresShortDragsAndUsesFingerDirection() {
        assertNull(ScrollWatch.direction(1, 16, 540, 1170))
        assertNull(ScrollWatch.direction(180, 170, 540, 1170))
        assertEquals(SwipeDirection.LEFT, ScrollWatch.direction(-220, 2, 540, 1170))
        assertEquals(SwipeDirection.RIGHT, ScrollWatch.direction(220, 2, 540, 1170))
        assertEquals(SwipeDirection.DOWN, ScrollWatch.direction(2, 450, 540, 1170))
    }

    @Test fun noHintWithStaleFramesOrDuringAnotherGesture() {
        watch.sample(0, still)
        scroll(800)
        watch.sample(1200, still)
        scroll(1300)
        assertNull(watch.sample(2000, still))
        scroll(2050)
        watch.start(270, 970, 2300)
        assertNull(watch.sample(2700, still))
        watch.reset()
        assertNull(watch.sample(3000, still))
    }

    @Test fun twoRecordedDragTimingsWithStationaryContent() {
        // Relative to the first down, in 540x1170 capture coordinates.
        watch.sample(0, still)
        watch.start(270, 970, 0)
        watch.finish(270, 500, 540, 1170, 79)
        for (at in 180L..900L step 180) assertNull(watch.sample(at, still))
        watch.start(270, 970, 991)
        watch.finish(270, 500, 540, 1170, 1067)
        assertNull(watch.sample(1260, still))
        assertEquals(SwipeDirection.UP, watch.sample(1440, still))
    }
}
