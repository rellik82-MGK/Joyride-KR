package inc.`fun`.joyride.skydive

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.view.WindowManager.LayoutParams.*
import android.widget.*
import inc.`fun`.joyride.R
import org.json.JSONObject
import kotlin.math.roundToInt

/** The cursor, ink and messages never intercept user touches. */
internal class SkydiveOverlays(private val ax: SkydiveWindows, private val announcementMs: Long) : AutoCloseable {
    private val wm = ax.getSystemService(WindowManager::class.java)!!
    private fun dp(v: Int) = (v * ax.resources.displayMetrics.density).roundToInt()
    private fun layout(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(w, h, TYPE_ACCESSIBILITY_OVERLAY,
        FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN or flags, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START
        setFitInsetsTypes(0)
        layoutInDisplayCutoutMode = LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }
    private val topInset = wm.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
        WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
    private val banner = SkydiveAnnouncement(ax, announcementMs)
    private val ink = SkydiveInk(ax)
    private val pointer = SkydivePointer(ax)
    private val swipe = SwipeCue(ax)
    private val layer = FrameLayout(ax).apply {
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(ink, MATCH_PARENT, MATCH_PARENT)
        addView(pointer, MATCH_PARENT, MATCH_PARENT)
        addView(swipe, MATCH_PARENT, MATCH_PARENT)
        addView(banner, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { setMargins(dp(16), topInset + dp(8), dp(16), dp(48)) })
    }
    init {
        pointer.connecting()
        wm.addView(layer, layout(MATCH_PARENT, MATCH_PARENT, FLAG_NOT_TOUCHABLE or FLAG_KEEP_SCREEN_ON))
    }

    fun connected(voice: Boolean) {
        if (voice) pointer.greet() else pointer.finishConnecting()
    }

    fun dismissGreeting() = pointer.dismissGreeting()

    fun announce(value: String, forceAttention: Boolean = false): Boolean {
        val hint = actionHint(value)
        val shown = banner.show(value, attention = forceAttention || hint != ActionHint.NORMAL)
        if (shown) {
            pointer.dismissGreeting()
            if (hint == ActionHint.SWIPE_UP) swipe.show(announcementMs) else swipe.dismiss()
        }
        return shown
    }

    fun clearSwipe() = swipe.dismiss()

    fun manualScroll(direction: SwipeDirection) {
        pointer.dismissGreeting()
        banner.show(ax.getString(R.string.manual_scroll, ax.getString(direction.instruction)),
            persistent = true, attention = true)
        swipe.show(8000L, direction)
    }

    fun clearManualScroll() {
        swipe.dismiss()
        banner.dismiss()
    }

    fun draw(params: JSONObject, width: Int, height: Int): Boolean {
        if (!layer.isAttachedToWindow) return false
        if (params.optBoolean("clear")) {
            ink.clear()
            swipe.dismiss()
            banner.dismiss()
            return true
        }
        val shown = ink.add(params, width, height)
        if (shown) {
            pointer.dismissGreeting()
            if (actionHint(params.optString("text")) == ActionHint.SWIPE_UP) swipe.show(announcementMs)
        }
        return shown
    }

    fun point(x: Float, y: Float, press: Boolean, travelMs: Long = 100) {
        pointer.point(x, y, press, travelMs)
    }

    fun manualTap(x: Float, y: Float) {
        swipe.dismiss()
        pointer.manualTap(x, y)
        val params = banner.layoutParams as FrameLayout.LayoutParams
        val edge = if (y < topInset + dp(120)) Gravity.BOTTOM else Gravity.TOP
        params.gravity = edge or Gravity.CENTER_HORIZONTAL
        banner.layoutParams = params
        banner.show(ax.getString(R.string.manual_tap), persistent = true, attention = true)
    }

    fun clearManualTap() {
        pointer.clearManualTap()
        banner.dismiss()
        val params = banner.layoutParams as FrameLayout.LayoutParams
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        banner.layoutParams = params
    }

    fun targetChanged(available: Boolean) {
        ink.clear()
        swipe.dismiss()
        pointer.targetChanged(available)
        banner.dismiss()
    }

    fun showEndPill(message: String): Boolean {
        if (SkydiveWindows.instance !== ax || layer.parent == null ||
            ax.getSystemService(android.app.KeyguardManager::class.java)!!.isKeyguardLocked ||
            !ax.getSystemService(android.os.PowerManager::class.java)!!.isInteractive) return false
        close()
        val icon = ax.getDrawable(R.drawable.cursor)!!.apply { setBounds(0, 0, dp(18), dp(18)) }
        val attention = actionHint(message) != ActionHint.NORMAL
        if (attention) icon.setTint(SkydiveBubble.ORANGE)
        val notice = TextView(ax).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            background = GradientDrawable().apply {
                setColor(0xff101014.toInt())
                cornerRadius = dp(32).toFloat()
                if (attention) setStroke(dp(2), SkydiveBubble.ORANGE)
                else setStroke(maxOf(1, dp(1) - 1), 0x55ffffff)
            }
            text = message
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            includeFontPadding = false
            gravity = Gravity.CENTER
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = dp(7)
            setPadding(dp(17), dp(8), dp(17), dp(8))
            minimumHeight = dp(36)
        }
        wm.addView(notice, layout(WRAP_CONTENT, WRAP_CONTENT, FLAG_NOT_TOUCHABLE).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = topInset + dp(6)
            title = ax.getString(R.string.end_pill)
        })
        ax.keepEndPill(notice, 5_000L)
        return true
    }

    override fun close() {
        targetChanged(false)
        if (layer.parent != null) wm.removeViewImmediate(layer)
    }
}
