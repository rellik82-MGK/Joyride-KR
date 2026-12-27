package inc.`fun`.joyride

import org.junit.Assert.*
import org.junit.Test

class DictationTest {
    @Test fun usesOnlyTheTopResult() {
        assertEquals("지도 열어", dictatedCommand(listOf(" 지도 열어 ", "다른 명령")))
    }

    @Test fun rejectsMissingOrBlankResults() {
        assertNull(dictatedCommand(null))
        assertNull(dictatedCommand(emptyList()))
        assertNull(dictatedCommand(listOf("   ", "다른 명령")))
    }

    @Test fun neverTruncatesLongCommands() {
        assertNull(dictatedCommand(listOf("가".repeat(8193))))
        assertEquals(8192, dictatedCommand(listOf("가".repeat(8192)))?.length)
    }
}
