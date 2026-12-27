package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService.*
import android.graphics.Rect
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** Only explicit navigation controls. Never infer a button from left/right order. */
internal fun navigationAction(id: String?, description: String?): Int? = when (id) {
    "com.android.systemui:id/recent_apps", "com.android.systemui:id/recents" -> GLOBAL_ACTION_RECENTS
    "com.android.systemui:id/home" -> GLOBAL_ACTION_HOME
    "com.android.systemui:id/back" -> GLOBAL_ACTION_BACK
    else -> when (description?.trim()?.lowercase()) {
        "최근 앱", "최근 앱 버튼", "recent apps", "recents", "overview" -> GLOBAL_ACTION_RECENTS
        "홈", "홈 버튼", "home" -> GLOBAL_ACTION_HOME
        "뒤로", "뒤로가기", "뒤로 가기", "뒤로 가기 버튼", "back" -> GLOBAL_ACTION_BACK
        else -> null
    }
}

internal fun SkydiveWindows.navigationHit(
    panel: AccessibilityWindowInfo, target: SkydiveWindows.Target, x: Int, y: Int,
    trace: (String) -> Unit, help: () -> Unit
): ButtonHit? {
    if (panel.type != AccessibilityWindowInfo.TYPE_SYSTEM || target.keyboard != null) return null
    val metrics = getSystemService(WindowManager::class.java)!!.maximumWindowMetrics
    val insets = metrics.windowInsets.getInsets(WindowInsets.Type.navigationBars())
    val content = Rect(metrics.bounds).apply { inset(insets.left, insets.top, insets.right, insets.bottom) }
    val rect = Rect()
    panel.getBoundsInScreen(rect)
    if (rect.isEmpty || Rect.intersects(rect, content) || !rect.contains(x, y)) return null
    val root = panel.root
    if (root != null && root.packageName?.toString() != "com.android.systemui") return null
    if (root == null && panel.title?.toString() !in setOf("내비게이션 바", "Navigation bar")) return null

    fun manual(reason: String): ButtonHit {
        trace("nav_manual=$reason")
        help()
        return ButtonHit.Rejected
    }
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    if (root != null) queue.add(root)
    var budget = 96
    val actions = mutableSetOf<Int>()
    while (queue.isNotEmpty() && budget-- > 0) {
        val node = queue.removeFirst()
        if (node.windowId != panel.id || node.packageName?.toString() != "com.android.systemui") continue
        node.getBoundsInScreen(rect)
        if (node.isVisibleToUser && rect.contains(x,y)) {
            val action = navigationAction(node.viewIdResourceName, node.contentDescription?.toString())
            if (action != null) {
                if (!node.isEnabled) return manual("disabled")
                actions.add(action)
            }
        }
        if (node.childCount > budget - queue.size) return manual("limit")
        for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
    }
    val action = actions.singleOrNull() ?: return manual("not_identified")
    if (this.target() != target) return ButtonHit.Rejected
    if (systemActions.none { it.id == action }) return manual("unavailable")
    val accepted = performGlobalAction(action)
    trace("navigation action=$action accepted=$accepted")
    return if (accepted) ButtonHit.Clicked else manual("rejected")
}

// The IME and the system navigation strip can overlap. Only offer a visual
// hint on the actual foreground navigation strip, never on keyboard keys.
internal fun SkydiveWindows.keyboardNavigationAt(target: SkydiveWindows.Target, x: Int, y: Int): Boolean {
    val keyboard = target.keyboard ?: return false
    val all = windows
    val focused = all.firstOrNull { it.isFocused && it.displayId == 0 } ?: return false
    if (focused.id != target.id) return false
    val ime = all.firstOrNull { it.id == keyboard && it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        ?: return false
    val region = android.graphics.Region()
    val panel = all.filter {
        it.displayId == 0 && it.layer > focused.layer &&
            it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
    }.filter {
        it.getRegionInScreen(region)
        region.contains(x, y)
    }.maxByOrNull { it.layer } ?: return false
    if (panel.type != AccessibilityWindowInfo.TYPE_SYSTEM || panel.layer <= ime.layer) return false
    val metrics = getSystemService(WindowManager::class.java)!!.maximumWindowMetrics
    val bounds = Rect()
    panel.getBoundsInScreen(bounds)
    if (!bounds.contains(x, y) || bounds.bottom != metrics.bounds.bottom) return false
    val title = panel.title?.toString()
    if (title in setOf("내비게이션 바", "Navigation bar", "NavigationBar0")) return true
    val bottom = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
    return bottom > 0 && bounds.height() <= bottom &&
        panel.root?.packageName?.toString() == "com.android.systemui"
}
