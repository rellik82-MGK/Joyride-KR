package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService.*
import org.junit.Assert.*
import org.junit.Test

class SystemNavigationTest {
    @Test fun usesControlIdentityInsteadOfPosition() {
        assertEquals(GLOBAL_ACTION_RECENTS, navigationAction("com.android.systemui:id/recent_apps", null))
        assertEquals(GLOBAL_ACTION_BACK, navigationAction("com.android.systemui:id/back", null))
        assertEquals(GLOBAL_ACTION_HOME, navigationAction("com.android.systemui:id/home", null))
    }
    @Test fun localizedControls() {
        assertEquals(GLOBAL_ACTION_RECENTS, navigationAction(null, "최근 앱"))
        assertEquals(GLOBAL_ACTION_BACK, navigationAction(null, "뒤로 가기"))
        assertEquals(GLOBAL_ACTION_HOME, navigationAction(null, "Home"))
    }
    @Test fun neverGuessUnknownControls() {
        assertNull(navigationAction(null, null))
        assertNull(navigationAction("example:id/home", "홈 화면 설정"))
        assertNull(navigationAction(null, "허용"))
        assertNull(navigationAction(null, "모두 닫기"))
    }
}
