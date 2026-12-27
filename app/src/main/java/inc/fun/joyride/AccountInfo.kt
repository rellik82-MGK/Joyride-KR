package inc.`fun`.joyride

import java.util.Base64
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal data class AccountInfo(val email: String?, val plan: String?, val workspace: String?, val user: String?) {
    fun sameAccount(other: AccountInfo): Boolean {
        if (workspace != other.workspace) return false
        if (user != null && other.user != null) return user == other.user
        return email != null && email.equals(other.email, true)
    }

    companion object {
        fun from(session: JSONObject): AccountInfo {
            val claims = listOf("access_token", "id_token").mapNotNull { field ->
                runCatching {
                    JSONObject(Base64.getUrlDecoder().decode(session.getString(field).split('.')[1]).decodeToString())
                }.getOrNull()
            }
            val auth = claims.mapNotNull { it.optJSONObject("https://api.openai.com/auth") }
            fun JSONObject.value(name: String) = (opt(name) as? String)?.takeIf { it.isNotBlank() }
            return AccountInfo(
                claims.firstNotNullOfOrNull { it.optJSONObject("https://api.openai.com/profile")?.value("email") ?: it.value("email") }
                    ?: session.value("email"),
                auth.firstNotNullOfOrNull { it.value("chatgpt_plan_type") } ?: session.value("plan"),
                ChatCredentials.stored(session).accountId,
                auth.firstNotNullOfOrNull { it.value("chatgpt_user_id") ?: it.value("user_id") }
                    ?: session.value("user"))
        }
    }
}

internal data class UsageWindow(val seconds: Long, val percent: Double, val reset: Long) {
    fun label(context: android.content.Context): String = when {
        seconds <= 0 -> context.getString(R.string.current_limit)
        seconds == 604800L -> context.getString(R.string.weekly_limit)
        seconds % 86400 == 0L -> context.getString(R.string.days_limit, seconds / 86400)
        seconds % 3600 == 0L -> context.getString(R.string.hours_limit, seconds / 3600)
        else -> context.getString(R.string.minutes_limit, seconds / 60)
    }
    fun resetLabel(): String? = if (reset <= 0) null else
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(reset * 1000))
}

internal data class AccountUsage(val plan: String?, val windows: List<UsageWindow>) {
    companion object {
        fun parse(body: JSONObject): AccountUsage {
            val limits = body.optJSONObject("rate_limit")
            val windows = listOf("primary_window", "secondary_window").mapNotNull { key ->
                val item = limits?.optJSONObject(key) ?: return@mapNotNull null
                val used = item.optDouble("used_percent")
                if (!used.isFinite() || used < 0) return@mapNotNull null
                val delay = item.optLong("reset_after_seconds", -1)
                UsageWindow(item.optLong("limit_window_seconds"), used,
                    item.optLong("reset_at", if (delay >= 0) System.currentTimeMillis()/1000 + delay else 0))
            }
            return AccountUsage((body.opt("plan_type") as? String)?.takeIf { it.isNotBlank() }, windows)
        }
    }
}
