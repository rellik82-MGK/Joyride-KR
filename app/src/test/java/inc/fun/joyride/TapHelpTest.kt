package inc.`fun`.joyride.skydive

import org.junit.Assert.*
import org.junit.Test

class TapHelpTest {
    private val help = TapHelp()
    private fun tap() = help.start(310f,1122f,396,3)

    @Test fun missingFeedbackShowsOnceAndClears() {
        val a = tap()
        assertTrue(help.show(a,396,3))
        assertFalse(help.show(a,396,3))
        assertTrue(help.showing)
        assertTrue(help.clear())
        assertFalse(help.showing)
    }
    @Test fun feedbackCancelsPendingHint() {
        val a = tap()
        assertFalse(help.feedback(395))
        if (help.feedback(396)) help.clear()
        assertFalse(help.show(a,396,3))
    }
    @Test fun neverPromptForAnotherWindowOrGeneration() {
        val a = tap()
        assertFalse(help.show(a,397,3))
        assertFalse(help.show(a,null,3))
        assertFalse(help.show(a,396,4))
    }
    @Test fun previousTimeoutCannotDismissNewHint() {
        val a = tap()
        val b = tap()
        assertFalse(help.show(a,396,3))
        assertTrue(help.show(b,396,3))
        assertFalse(help.clear(a))
        assertTrue(help.showing)
        assertTrue(help.clear(b))
    }

    @Test fun pageRefreshDoesNotDismissBlockedNavigation() {
        val a = help.start(843f, 2277f, 396, 3, navigation = true)
        assertFalse(help.feedback(396))
        assertTrue(help.show(a, 396, 3))
        assertFalse(help.feedback(396))
        assertTrue(help.showing)
        assertTrue(help.clear())
        assertFalse(help.show(a, 396, 3))
    }

    @Test fun staleNavigationCannotShowAfterKeyboardChanges() {
        val a = help.start(843f, 2277f, 396, 3, navigation = true)
        assertFalse(help.show(a, 396, 4))
        assertFalse(help.show(a, null, 3))
    }
}
