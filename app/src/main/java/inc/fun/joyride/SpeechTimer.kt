package inc.`fun`.joyride

/** Times Google's speech events. A pause is never measured from session start. */
internal class SpeechTimer(compact: Boolean) {
    private val pause = if (compact) 2000L else 5000L
    private var initialDeadline: Long? = null
    private var deadline: Long? = null
    private var heard = false
    private var paused = false
    private var partial = ""
    private val parts = mutableListOf<String>()
    var pending = false
        private set

    fun ready(now: Long) {
        if (initialDeadline == null) initialDeadline = now + 8000
        if (!heard && deadline == null) deadline = initialDeadline
    }

    // An empty segment is not a terminal recognizer error. Background sound
    // can produce start/end callbacks without any recognized words.
    fun emptySegment(now: Long): Boolean {
        if (parts.isNotEmpty()) {
            if (pending) return false // Never submit a command missing its last part.
            tentative = false
            return true
        }
        val until = initialDeadline ?: return false
        if (now >= until) return false
        deadline = until
        heard = false
        pending = false
        paused = false
        tentative = false
        partial = ""
        return true
    }

    // A new sound after a final segment is not necessarily another word.
    // Keep the deadline until Google returns non-empty text. At expiry
    // request a final result before committing any previously heard words.
    var tentative = false
        private set

    fun sound() {
        if (parts.isNotEmpty() && !pending) tentative = true
        else if (!pending) begin()
    }

    private fun begin() {
        tentative = false
        heard = true
        pending = true
        paused = false
        deadline = null
        partial = ""
    }

    fun partial(text: String, now: Long) {
        if (text.isBlank() || text == partial) return
        if (!heard || !pending) begin()
        partial = text
        // The recognizer can hold a segment open for many seconds in noise.
        // Only a changed hypothesis buys more time. Expiry requests a final
        // result; partial text is never submitted.
        if (!paused) deadline = now + pause
    }

    fun end(now: Long) {
        if (tentative) return
        if (!paused) {
            if (!heard) begin()
            paused = true
            deadline = minOf(deadline ?: Long.MAX_VALUE, now + pause)
        }
    }

    fun segment(text: String, now: Long) {
        if (text.isBlank()) return
        if (!pending) begin()
        if (!paused && text != partial) deadline = now + pause
        parts.add(text)
        end(now)
        pending = false
        partial = ""
    }

    fun ticks(now: Long): Int? {
        val until = deadline ?: return if (heard) (pause / 100).toInt() else null
        return ((until - now).coerceAtLeast(0) + 99).div(100).toInt()
    }

    fun flush(text: String?) {
        if (!text.isNullOrBlank() && (pending || tentative)) {
            parts.add(text)
            pending = false
        }
        tentative = false
    }

    fun command(now: Long): String? =
        if (!pending && !tentative && ticks(now) == 0) dictatedCommand(listOf(parts.joinToString(" "))) else null
}
