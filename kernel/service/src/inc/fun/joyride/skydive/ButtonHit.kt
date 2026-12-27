package inc.`fun`.joyride.skydive

import android.graphics.Rect
import android.graphics.Region
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Only Missing permits a physical tap. A rejected semantic click must not be replayed. */
internal enum class ButtonHit { Clicked, Missing, Rejected }

internal interface HitNode {
    val order: Int
    val blocked: Boolean
    val clickable: Boolean
    val childCount: Int
    fun childAtPoint(index: Int): HitNode?
    fun click(): Boolean
}

// Descend only through the frontmost branch at the point. Text inside a menu
// row often has no click action, so remember the nearest actionable ancestor.
internal fun clickAtPoint(root: HitNode, trace: (String) -> Unit = {}): ButtonHit {
    var node = root
    var candidate: HitNode? = null
    var remaining = 384
    repeat(48) { depth ->
        if (node.blocked) return ButtonHit.Rejected.also { trace("blocked_node depth=$depth") }
        if (node.clickable) {
            candidate = node
            trace("candidate depth=$depth")
        }
        val count = node.childCount
        if (count > remaining) return ButtonHit.Rejected.also { trace("node_limit") }
        remaining -= count
        var front: HitNode? = null
        for (i in 0 until count) {
            val child = node.childAtPoint(i) ?: continue
            if (front == null || child.order >= front.order) front = child
        }
        if (front == null) {
            val button = candidate ?: return ButtonHit.Missing.also { trace("no_actionable_node depth=$depth") }
            return if (button.click()) ButtonHit.Clicked else ButtonHit.Rejected
        }
        node = front
    }
    return ButtonHit.Rejected.also { trace("depth_limit") }
}

internal fun SkydiveWindows.clickButton(target: SkydiveWindows.Target, x: Int, y: Int, trace: (String) -> Unit, actionRejected: () -> Unit): ButtonHit {
    fun reject(reason: String) = ButtonHit.Rejected.also { trace("reject=$reason") }
    fun missing(reason: String) = ButtonHit.Missing.also { trace("missing=$reason") }
    val all = windows
    val focused = all.firstOrNull { it.isFocused } ?: return reject("no_focus")
    if (focused.id != target.id || focused.displayId != 0) return reject("focus_changed")
    val region = Region()
    for (other in all) {
        if (other.displayId != 0 || other.layer <= focused.layer ||
            other.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
        other.getRegionInScreen(region)
        if (region.contains(x, y)) {
            navigationHit(other, target, x, y, trace, actionRejected)?.let { return it }
            // Never click a button underneath a keyboard or another window.
            return if (other.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) missing("keyboard")
                else reject("covered_by_window_type_${other.type}")
        }
    }
    val root = focused.root ?: return if (target.input != null) missing("editor_only") else reject("no_root")
    // A new popup can publish its root before its children. Refresh once, on
    // the same window, without falling through to the activity underneath it.
    if (root.childCount == 0 && !root.isClickable) {
        if (!root.refresh() || root.windowId != target.id || root.packageName?.toString() != target.app)
            return reject("popup_changed")
        trace("refreshed_root children=${root.childCount}")
    }
    if (!navigationAllowed(focused.type, target.app, root)) return reject("window_policy")
    val bounds = Rect()
    fun contains(n: AccessibilityNodeInfo): Boolean {
        n.getBoundsInScreen(bounds)
        return n.isVisibleToUser && bounds.contains(x, y)
    }
    if (!contains(root)) return missing("outside_visible_root")
    class Node(val info: AccessibilityNodeInfo) : HitNode {
        override val order get() = info.drawingOrder
        override val blocked get() = info.windowId != target.id || info.isPassword ||
            SkydiveEditor.sensitive(info.inputType) || !info.isEnabled
        override val clickable get() = info.isClickable &&
            info.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
        override val childCount get() = info.childCount
        override fun childAtPoint(index: Int) = info.getChild(index)?.takeIf(::contains)?.let { Node(it) }
        override fun click(): Boolean {
            fun failed(reason: String) = false.also { trace("recheck_failed=$reason") }
            if (!info.refresh()) return failed("refresh")
            if (!contains(info)) return failed("bounds_or_visibility")
            if (blocked) return failed("disabled_or_protected")
            if (!clickable) return failed("no_action")
            if (info.packageName?.toString() != target.app) return failed("package_changed")
            if (target != this@clickButton.target()) return failed("target_changed")
            trace("ACTION_CLICK bounds=${bounds.toShortString()}")
            return info.performAction(AccessibilityNodeInfo.ACTION_CLICK).also {
                trace("ACTION_CLICK accepted=$it")
                if (!it) actionRejected()
            }
        }
    }
    return clickAtPoint(Node(root), trace)
}
