package inc.`fun`.joyride.skydive

/** A single main-thread deadline. Media frames and cursor animation do not extend it. */
internal class SessionIdle(
    private val schedule: (Runnable, Long) -> Unit,
    private val cancel: (Runnable) -> Unit,
    private val expire: () -> Unit
) {
    private var pending: Runnable? = null
    private var ready = false
    private var composing = false

    fun connected() {
        ready = true
        activity()
    }

    fun composing(value: Boolean) {
        if (composing == value) return
        composing = value
        activity()
    }

    fun activity() {
        pending?.let(cancel)
        pending = null
        if (!ready || composing) return
        val deadline = object : Runnable {
            override fun run() {
                if (pending !== this) return
                pending = null
                ready = false
                expire()
            }
        }
        pending = deadline
        schedule(deadline, 8_000L)
    }

    fun close() {
        ready = false
        activity()
    }
}
