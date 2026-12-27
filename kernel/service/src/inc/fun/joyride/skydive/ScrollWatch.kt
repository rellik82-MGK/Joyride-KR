package inc.`fun`.joyride.skydive

import inc.`fun`.joyride.R
import kotlin.math.abs

internal enum class SwipeDirection(val instruction: Int) {
    UP(R.string.swipe_up), DOWN(R.string.swipe_down), LEFT(R.string.swipe_left), RIGHT(R.string.swipe_right)
}

// Confined to the main thread. A completed gesture is not evidence that content moved.
internal class ScrollWatch {
    companion object {
        const val WIDTH = 96
        const val HEIGHT = 144
        private const val SETTLE = 350L
        private const val MAX_AGE = 700L
        private const val REPEAT = 6500L

        fun direction(dx: Int, dy: Int, width: Int, height: Int): SwipeDirection? {
            if (width <= 0 || height <= 0) return null
            return when {
                abs(dy) >= height / 12 && abs(dy) > abs(dx) * 1.5 ->
                    if (dy < 0) SwipeDirection.UP else SwipeDirection.DOWN
                abs(dx) >= width / 8 && abs(dx) > abs(dy) * 1.5 ->
                    if (dx < 0) SwipeDirection.LEFT else SwipeDirection.RIGHT
                else -> null
            }
        }

        // Ignore system bars, the announcement area and small cursor/pulse changes.
        fun same(a: ByteArray, b: ByteArray): Boolean {
            if (a.size != WIDTH * HEIGHT || b.size != a.size) return false
            var changed = 0
            for (row in 20 until HEIGHT - 10) for (col in 3 until WIDTH - 3) {
                val i = row * WIDTH + col
                if (abs((a[i].toInt() and 255) - (b[i].toInt() and 255)) > 20 &&
                    ++changed > 190) return false
            }
            return true
        }
    }

    private class Picture(val at: Long, val pixels: ByteArray)
    private class Stroke(val x: Int, val y: Int, val before: Picture)
    private var latest: Picture? = null
    private var stroke: Stroke? = null
    private var baseline: Picture? = null
    private var direction: SwipeDirection? = null
    private var attempts = 0
    private var ended = 0L
    private var waiting = false

    fun reset() {
        latest = null
        stroke = null
        clearRun()
    }

    private fun clearRun() {
        baseline = null
        direction = null
        attempts = 0
        waiting = false
    }

    fun sample(at: Long, pixels: ByteArray): SwipeDirection? {
        latest = Picture(at, pixels)
        val initial = baseline ?: return null
        if (stroke != null || at < ended + SETTLE) return null
        if (at - ended > REPEAT || !same(initial.pixels, pixels)) {
            clearRun()
            return null
        }
        if (!waiting) return null
        waiting = false
        if (attempts < 2) return null
        return direction.also { clearRun() }
    }

    fun start(x: Int, y: Int, at: Long) {
        val picture = latest
        if (picture == null || at - picture.at !in 0L..MAX_AGE) {
            reset()
            return
        }
        val initial = baseline
        if (initial != null && (at - ended > REPEAT || !same(initial.pixels, picture.pixels))) clearRun()
        stroke = Stroke(x, y, picture)
    }

    fun finish(x: Int, y: Int, width: Int, height: Int, at: Long) {
        val start = stroke ?: return
        stroke = null
        val next = direction(x - start.x, y - start.y, width, height)
        if (next == null || next != direction) clearRun()
        if (next == null) return
        if (baseline == null) baseline = start.before
        direction = next
        attempts++
        ended = at
        waiting = true
    }
}
