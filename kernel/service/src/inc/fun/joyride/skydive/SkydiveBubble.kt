package inc.`fun`.joyride.skydive

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.RectShape
import android.graphics.drawable.shapes.Shape
import kotlin.math.roundToInt

/** Shared by the live messages and the captions painted onto the annotation layer. */
internal class SkydiveBubble(density: Float, text: Paint) : ShapeDrawable(RectShape()) {
    companion object {
        val ORANGE = 0xffff8b28.toInt()
        const val TEXT_SIZE = 17f
        val typeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    // Keep the 12 x 8 dp inset as a minimum and scale it with larger rendered type.
    private val unit = maxOf(density, text.textSize / TEXT_SIZE)
    val side = (12 * unit).roundToInt()
    // Android adds line spacing only between baselines. Split the remaining leading
    // between the top and bottom to keep the same 19:17 line height for one line too.
    val lineGap = (text.textSize * 19 / TEXT_SIZE).roundToInt() - text.getFontMetricsInt(null)
    private val vertical = (8 * unit).roundToInt()
    val top = vertical + Math.floorDiv(lineGap, 2)
    val bottom = 2 * vertical + lineGap - top
    var cornerRadius = 0f
        private set
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = 0x26ffffff
    }

    init {
        paint.color = 0xf5111111.toInt()
        paint.setShadowLayer(8 * density, 0f, 4 * density, 0x40000000)
        setPadding(side, top, side, bottom)
    }

    var attention = false
        set(value) {
            field = value
            paint.color = if (value) 0xff080808.toInt() else 0xf5111111.toInt()
            outline.color = if (value) ORANGE else 0x26ffffff
            outline.strokeWidth = if (value) 2 * unit else 1f
            invalidateSelf()
        }

    fun fit(lines: Int, height: Int) {
        cornerRadius = if (lines == 1) height / 2f else minOf(24 * unit, height / 3f)
    }

    override fun onDraw(shape: Shape, canvas: Canvas, paint: Paint) {
        canvas.drawRoundRect(0f, 0f, shape.width, shape.height, cornerRadius, cornerRadius, paint)
        if (attention) {
            val inset = outline.strokeWidth / 2f
            val r = (cornerRadius - inset).coerceAtLeast(0f)
            canvas.drawRoundRect(inset, inset, shape.width - inset, shape.height - inset, r, r, outline)
            return
        }
        val r = cornerRadius + .5f
        canvas.drawRoundRect(-.5f, -.5f, shape.width + .5f, shape.height + .5f, r, r, outline)
    }
}
