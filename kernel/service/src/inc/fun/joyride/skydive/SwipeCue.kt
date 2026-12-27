package inc.`fun`.joyride.skydive

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator

/** A noninteractive guide in the same overlay as the cursor. */
internal class SwipeCue(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrow = Path()
    private var progress = 0f
    private val motion = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1450
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            val t = ((it.animatedFraction - .12f) / .68f).coerceIn(0f, 1f)
            progress = t * t * (3f - 2f * t)
            invalidate()
        }
    }
    private val hide = Runnable { dismiss() }

    init {
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private var direction = SwipeDirection.UP
    fun show(durationMs: Long, direction: SwipeDirection = SwipeDirection.UP) {
        this.direction = direction
        invalidate()
        visibility = VISIBLE
        removeCallbacks(hide)
        progress = 0f
        if (ValueAnimator.areAnimatorsEnabled() && !motion.isStarted) motion.start()
        postDelayed(hide, durationMs)
    }

    fun dismiss() {
        removeCallbacks(hide)
        motion.cancel()
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        dismiss()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val x = width * .5f
        val vertical = direction == SwipeDirection.UP || direction == SwipeDirection.DOWN
        val length = if (vertical) minOf(height * .28f, 175*d) else minOf(width * .45f, 175*d)
        val base = if (vertical) minOf(height * .86f, height - 68*d) else height * .58f + length / 2
        val tip = base - length
        if (tip < 24*d) return
        canvas.save()
        canvas.rotate(when (direction) {
            SwipeDirection.UP -> 0f
            SwipeDirection.DOWN -> 180f
            SwipeDirection.LEFT -> -90f
            SwipeDirection.RIGHT -> 90f
        }, x, (base + tip) / 2)
        arrow.rewind()
        arrow.moveTo(x, base)
        arrow.lineTo(x, tip)
        arrow.moveTo(x - 14*d, tip + 14*d)
        arrow.lineTo(x, tip)
        arrow.lineTo(x + 14*d, tip + 14*d)
        paint.style = Paint.Style.STROKE
        paint.color = Color.BLACK
        paint.strokeWidth = 9*d
        canvas.drawPath(arrow, paint)
        paint.color = SkydiveBubble.ORANGE
        paint.strokeWidth = 4.5f*d
        canvas.drawPath(arrow, paint)
        val y = base + (tip + 23*d - base) * progress
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        canvas.drawCircle(x, y, 14*d, paint)
        paint.color = SkydiveBubble.ORANGE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3*d
        canvas.drawCircle(x, y, 11*d, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(x, y, 4*d, paint)
        canvas.restore()
    }
}
