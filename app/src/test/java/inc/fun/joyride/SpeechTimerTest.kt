package inc.`fun`.joyride

import org.junit.Assert.*
import org.junit.Test

class SpeechTimerTest {
    @Test fun initialSilenceNeverSubmits() {
        val t = SpeechTimer(true)
        t.ready(0)
        assertEquals(80, t.ticks(0))
        t.ready(7000)
        assertEquals(0, t.ticks(8000))
        assertNull(t.command(8000))
    }

    @Test fun shortAndLongSpeechUseSameEndRelativeDeadline() {
        for (compact in listOf(true, false)) for (end in listOf(600L, 30000L)) {
            val t = SpeechTimer(compact)
            val wait = if (compact) 2000L else 5000L
            t.ready(0)
            t.sound()
            assertEquals((wait / 100).toInt(), t.ticks(end))
            t.end(end)
            t.segment("지도", end + 400)
            assertNull(t.command(end + wait - 1))
            assertEquals("지도", t.command(end + wait))
        }
    }

    @Test fun newSpeechResetsCountdownAndJoinsFinalSegments() {
        val t = SpeechTimer(true)
        t.segment("서울", 1000)
        assertEquals(1, t.ticks(2999))
        t.sound()
        t.partial("날", 3000)
        assertEquals(20, t.ticks(3000))
        assertNull(t.command(8000))
        t.segment("날씨 알려줘", 8500)
        t.end(8700)
        assertNull(t.command(10499))
        assertEquals("서울 날씨 알려줘", t.command(10500))
    }

    @Test fun incompleteLastSegmentBlocksSubmissionUntilFinal() {
        val t = SpeechTimer(false)
        t.segment("지도", 100)
        t.partial("열", 550)
        t.end(600)
        assertNull(t.command(5600))
        t.segment("열어", 5700)
        assertEquals("지도 열어", t.command(5700))
    }

    @Test fun repeatedStartsWithoutWordsDoNotHoldOpenTheMicrophone() {
        for (compact in listOf(true, false)) {
            val t = SpeechTimer(compact)
            t.sound()
            t.end(0)
            t.segment("지도 열어", 39)
            t.sound()
            t.end(1470)
            t.sound()
            val deadline = if (compact) 2000L else 5000L
            assertEquals(0, t.ticks(deadline))
            assertNull(t.command(deadline))
            t.flush(null)
            assertEquals("지도 열어", t.command(deadline))
        }
    }

    @Test fun lateFinalWordIsIncludedExactlyOnce() {
        val t = SpeechTimer(true)
        t.segment("지도", 0)
        t.sound()
        t.flush("열어")
        t.flush("열어")
        assertEquals("지도 열어", t.command(2000))
    }

    @Test fun partialSpeechCannotBeExecutedWithoutItsFinalResult() {
        val t = SpeechTimer(true)
        t.segment("지도", 0)
        t.sound()
        t.partial("열", 2800)
        t.end(3000)
        t.flush(null)
        assertNull(t.command(5000))
    }

    @Test fun backgroundSoundDoesNotEndListeningOrExtendInitialWindow() {
        val t = SpeechTimer(true)
        t.ready(0)
        for (end in listOf(1545L, 3400L, 7900L)) {
            t.sound()
            t.end(end)
            assertTrue(t.emptySegment(end))
            assertNull(t.command(end))
            t.ready(end)
        }
        assertEquals(1, t.ticks(7900))
        assertEquals(0, t.ticks(8000))
        assertFalse(t.emptySegment(8000))
        assertNull(t.command(8000))
    }

    @Test fun realCommandAfterEmptySegmentUsesNormalDelay() {
        for (compact in listOf(true, false)) {
            val t = SpeechTimer(compact)
            t.ready(0)
            t.sound()
            t.end(1544)
            assertTrue(t.emptySegment(1545))
            assertEquals(65, t.ticks(1545))
            t.sound()
            t.partial("음악", 8050)
            t.end(8100)
            t.segment("음악 꺼", 8140)
            val deadline = 8050L + if (compact) 2000 else 5000
            assertNull(t.command(deadline - 1))
            assertEquals("음악 꺼", t.command(deadline))
        }
    }

    @Test fun emptySegmentCannotDiscardUnfinishedContinuation() {
        val t = SpeechTimer(true)
        t.ready(0)
        t.segment("음악", 500)
        t.sound()
        t.partial("꺼", 1100)
        t.end(1200)
        assertFalse(t.emptySegment(1250))
        assertNull(t.command(4000))
    }

    @Test fun stuckSpeechWithRepeatedPartialRequestsFinalWithoutSubmittingPartial() {
        for (compact in listOf(true, false)) {
            val t = SpeechTimer(compact)
            val pause = if (compact) 2000L else 5000L
            t.ready(0)
            t.sound()
            t.partial("음악", 1000)
            t.partial("음악 중지", 1800)
            val deadline = 1800 + pause
            t.partial("음악 중지", deadline - 50)
            assertEquals(1, t.ticks(deadline - 1))
            assertEquals(0, t.ticks(deadline))
            assertTrue(t.pending)
            assertNull(t.command(deadline))
            t.flush("음악 중지해")
            assertEquals("음악 중지해", t.command(deadline))
        }
    }

    @Test fun matchingFinalDoesNotStartTheSamePauseTwice() {
        val t = SpeechTimer(true)
        t.partial("지도", 900)
        t.end(2100)
        t.segment("지도", 2200)
        assertEquals("지도", t.command(2900))
    }
}
