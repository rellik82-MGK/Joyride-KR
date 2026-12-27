package inc.`fun`.joyride.skydive

import org.junit.Assert.*
import org.junit.Test

class SessionIdleTest {
    private val tasks = mutableListOf<Runnable>()
    private var ended = 0
    private val idle = SessionIdle({ task, ms ->
        assertEquals(8000L, ms)
        tasks.add(task)
    }, { tasks.remove(it) }) { ended++ }

    @Test fun countdownStartsWhenConnected() {
        idle.activity()
        assertTrue(tasks.isEmpty())
        idle.connected()
        tasks.single().run()
        tasks.single().run()
        assertEquals(1, ended)
    }
    @Test fun workAndFollowUpsReplaceDeadline() {
        idle.connected()
        val first = tasks.single()
        idle.activity()
        first.run()
        assertEquals(0, ended)
        tasks.single().run()
        assertEquals(1, ended)
    }
    @Test fun composingPausesUntilInputEnds() {
        idle.connected()
        idle.composing(true)
        idle.activity()
        assertTrue(tasks.isEmpty())
        idle.composing(false)
        tasks.single().run()
        assertEquals(1, ended)
    }
    @Test fun stopCancelsPendingExpiry() {
        idle.connected()
        val first = tasks.single()
        idle.close()
        first.run()
        idle.activity()
        assertTrue(tasks.isEmpty())
        assertEquals(0, ended)
    }
}
