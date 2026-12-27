package inc.`fun`.joyride.skydive

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionHintTest {
    @Test fun upwardRequests() {
        for (text in listOf("쓸어올려주세요", "화면 아래에서 위로 쓸어 올려 주세요.", "위로 한 번 스와이프해 주세요", "직접 밀어 올려 주세요", "Please swipe up")) {
            assertEquals(text, ActionHint.SWIPE_UP, actionHint(text))
        }
    }
    @Test fun failureAndManualHelp() {
        for (text in listOf("조작 실패", "여기서는 누를 수 없습니다", "안 눌려요", "주황색 원을 직접 눌러 주세요.", "접근이 차단되었습니다", "화면을 제어하지 못했어요")) {
            assertEquals(text, ActionHint.ATTENTION, actionHint(text))
        }
    }
    @Test fun ordinaryMessagesAndOtherDirections() {
        for (text in listOf("작업 중입니다", "아래로 쓸어 주세요", "위로 쓸어 올렸습니다", "쓸어 올리지 마세요", "설치 완료")) {
            assertEquals(text, ActionHint.NORMAL, actionHint(text))
        }
    }
}
