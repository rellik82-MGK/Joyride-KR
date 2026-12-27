package inc.`fun`.joyride

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountInfoTest {
    @Test fun existingSession() {
        val claims = """{"https://api.openai.com/auth":{"chatgpt_account_id":"workspace","chatgpt_plan_type":"pro","chatgpt_user_id":"u1"},"https://api.openai.com/profile":{"email":"test@example.org"}}"""
        val token = "header." + Base64.getUrlEncoder().encodeToString(claims.toByteArray()) + ".signature"
        val info = AccountInfo.from(JSONObject().put("access_token", token))
        assertEquals(AccountInfo("test@example.org","pro","workspace","u1"), info)
        assertTrue(info.sameAccount(info.copy(plan = "plus")))
        assertFalse(info.sameAccount(info.copy(workspace = "other")))
        assertFalse(info.sameAccount(info.copy(user = "u2")))
    }
    @Test fun missingIdentityIsNotDuplicate() {
        val info = AccountInfo.from(JSONObject().put("access_token", "opaque"))
        assertFalse(info.sameAccount(info))
    }
    @Test fun quotas() {
        val usage = AccountUsage.parse(JSONObject("""{"plan_type":"pro","rate_limit":{
          "primary_window":{"limit_window_seconds":18000,"used_percent":0,"reset_at":1700000000},
          "secondary_window":{"limit_window_seconds":604800,"used_percent":98.5}}}"""))
        assertEquals("pro", usage.plan)
        assertEquals(listOf(18000L,604800L), usage.windows.map { it.seconds })
        assertEquals(listOf(0.0,98.5), usage.windows.map { it.percent })
        assertNotNull(usage.windows.first().resetLabel())
        assertNull(usage.windows.last().resetLabel())
    }
    @Test fun missingLimitsAreNotZero() {
        assertTrue(AccountUsage.parse(JSONObject("""{"rate_limit":{"primary_window":{}}}""")).windows.isEmpty())
    }
}
