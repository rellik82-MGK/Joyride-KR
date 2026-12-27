package inc.`fun`.joyride.skydive

import kotlin.math.abs

/** Main-thread handoff: wait for a changed, settled page, then a fresh frame without the cue. */
internal class ManualScroll {
    private var origin: ByteArray? = null
    private var previous: ByteArray? = null
    private var stableSince = 0L
    private var changedSince: Long? = null
    private var motionAt: Long? = null
    private var awaiting: Long? = null
    val showing get() = origin != null
    val blocked get() = showing || awaiting != null

    fun begin(pixels: ByteArray) {
        clear()
        origin = pixels
    }

    fun motion(at: Long) {
        if (showing) motionAt = at
    }

    // Do not mistake the new banner, animated guide or moving pointer for page content.
    private fun differs(a: ByteArray, b: ByteArray, threshold: Int): Boolean {
        val width = ScrollWatch.WIDTH
        var count = 0
        for (row in 26 until ScrollWatch.HEIGHT - 11) {
            for (col in 3 until width - 3) {
                if (row in 60..92 && col in 20..76 || col in 41..55 && row >= 55) continue
                val i = row * width + col
                if (abs((a[i].toInt() and 255) - (b[i].toInt() and 255)) > 20 && ++count >= threshold)
                    return true
            }
        }
        return false
    }

    fun settled(at: Long, pixels: ByteArray): Boolean {
        val base = origin ?: return false
        val event = motionAt
        if (!differs(base, pixels, if (event == null) 150 else 45)) {
            previous = null
            changedSince = null
            return false
        }
        val last = previous
        previous = pixels
        if (last == null || differs(last, pixels, 90)) stableSince = at
        val first = changedSince ?: at.also { changedSince = it }
        // A persistent small animation should not stall a completed scroll.
        return at - (event ?: first) >= 350L &&
            (at - stableSince >= 350L || at - first >= 1800L)
    }

    fun awaitFrame(epoch: Long) {
        clear()
        awaiting = epoch
    }

    fun consume(epoch: Long): Boolean {
        if (awaiting != epoch) return false
        awaiting = null
        return true
    }

    fun clear() {
        origin = null
        previous = null
        changedSince = null
        motionAt = null
        awaiting = null
    }
}
