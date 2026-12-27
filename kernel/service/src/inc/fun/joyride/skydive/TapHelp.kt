package inc.`fun`.joyride.skydive

/** Main thread only. Never retry a tap. A completion callback reports delivery,
 * not whether the application handled it. */
internal class TapHelp {
    class Attempt(val x: Float, val y: Float, val window: Int, val generation: Long, val navigation: Boolean)
    private var current: Attempt? = null
    var showing = false
        private set

    fun start(x: Float, y: Float, window: Int, generation: Long, navigation: Boolean = false): Attempt {
        clear()
        return Attempt(x, y, window, generation, navigation).also { current = it }
    }

    fun show(attempt: Attempt, window: Int?, generation: Long): Boolean {
        if (attempt !== current || showing || attempt.window != window || attempt.generation != generation) return false
        showing = true
        return true
    }

    // Page refreshes behind a blocked system control do not confirm a tap.
    fun feedback(window: Int): Boolean = current?.let { !it.navigation && it.window == window } == true

    fun clear(attempt: Attempt? = null): Boolean {
        if (attempt != null && attempt !== current) return false
        val visible = showing
        showing = false
        current = null
        return visible
    }
}
