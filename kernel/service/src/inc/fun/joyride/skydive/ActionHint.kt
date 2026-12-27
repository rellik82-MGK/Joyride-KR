package inc.`fun`.joyride.skydive

/** Presentation only. A message must never generate a touch. */
internal enum class ActionHint { NORMAL, ATTENTION, SWIPE_UP }

private val whitespace = Regex("\\s+")
private val upRequest = Regex(
    "(?:쓸어올|밀어올|끌어올|위(?:쪽)?로(?:한번|살짝|직접|화면을|손가락으로){0,3}(?:스와이프|스윕|밀|쓸|드래그|올려)|swipeup|slideup)"
)
private val request = Regex("주세요|주셔|주실|줄래|주십시오|세요|부탁|해야|필요|직접|바랍니다|해줘|swipeup|slideup")
private val blocked = Regex(
    "실패|불가능|불가|오류|할수없|할수가없|할수없는|할수없어|하지못|되지않|되지못|안돼|안됩|안되|안눌|안열|안먹|안보|수없|지못했|막혔|막혀|차단|제한되어|권한이필요|응답이없|반응이없|직접.{0,20}(?:눌|터치|해주|해야|선택|조작|탭|열어|입력|클릭)|failed|unableto|cannot|can't|manually"
)
internal fun actionHint(text: String): ActionHint {
    val s = text.lowercase().replace(whitespace, "")
    if (upRequest.containsMatchIn(s) && request.containsMatchIn(s) &&
        !s.contains("지마세요") && !s.contains("지말고") && !s.contains("donotswipe")) return ActionHint.SWIPE_UP
    return if (blocked.containsMatchIn(s)) ActionHint.ATTENTION else ActionHint.NORMAL
}
