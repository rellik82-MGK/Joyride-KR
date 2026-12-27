package inc.`fun`.joyride

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.widget.*
import kotlinx.coroutines.*

internal fun Context.accountDialog(
    login: ChatLogin, add: () -> Unit, changed: (Boolean) -> Unit, available: () -> Boolean
): AlertDialog {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val density = resources.displayMetrics.density
    fun dp(i: Int) = (density * i).toInt()
    val panel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(6), dp(22), dp(6))
    }
    val modal = AlertDialog.Builder(this).setTitle("계정 관리")
        .setView(ScrollView(this).apply { addView(panel) })
        .setNegativeButton("닫기", null)
        .setPositiveButton("계정 추가") { _, _ -> if (available()) add() }
        .create()
    modal.setOnDismissListener { scope.cancel() }
    fun line(value: String, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = if (bold) 16f else 14f
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (bold) Color.WHITE else 0xffc9cbd1.toInt())
        setPadding(0, dp(4), 0, dp(4))
        panel.addView(this)
    }
    fun action(parent: LinearLayout, label: String, run: () -> Unit) {
        parent.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            setTextColor(0xff87c3ff.toInt())
            setOnClickListener { if (available()) run() else modal.dismiss() }
        })
    }
    fun change(switched: Boolean, operation: () -> Unit) {
        if (!available()) return
        runCatching { operation() }.onSuccess {
            modal.dismiss()
            changed(switched)
        }.onFailure { Toast.makeText(this, "계정을 변경하지 못했습니다. 다시 로그인해 주세요.", Toast.LENGTH_LONG).show() }
    }
    fun plan(value: String?) = "구독 등급  " + (value?.replace('_',' ')?.replaceFirstChar { it.uppercase() } ?: "확인 불가")
    fun load() {
        panel.removeAllViews()
        val entries = login.accounts()
        for ((index, entry) in entries.withIndex()) {
            val active = entry.slot == "session"
            val info = entry.info
            val name = info?.email ?: "계정 ${index + 1} · 이메일 확인 불가"
            if (active) line("●  사용 중").setTextColor(0xff87c3ff.toInt())
            line(name, true)
            if (entries.count { it.info?.email == info?.email } > 1)
                info?.workspace?.let { line("워크스페이스  …" + it.takeLast(8)) }
            val tier = line(plan(info?.plan))
            if (active) {
                val usage = line("사용량 확인 중…")
                val bars = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                panel.addView(bars)
                scope.launch {
                    val result = runCatching { withContext(Dispatchers.IO) { login.usage() } }
                    ensureActive()
                    val data = result.getOrNull()
                    if (data?.plan != null) tier.text = plan(data.plan)
                    val status = (result.exceptionOrNull() as? ChatLogin.ExchangeFailed)?.status
                    usage.text = when {
                        status == 401 -> "인증 만료 · 계정 추가에서 다시 로그인해 주세요."
                        data == null -> "사용량을 불러오지 못했습니다." + (status?.let { " (HTTP $it)" } ?: "")
                        data.windows.isEmpty() -> "제공된 사용 한도가 없습니다."
                        else -> "Codex 사용량 · Joyride 외 사용 포함"
                    }
                    data?.windows?.forEach { window ->
                        bars.addView(TextView(this@accountDialog).apply {
                            val percent = window.percent.toString().removeSuffix(".0")
                            text = "${window.label()}  $percent% 사용"
                            setTextColor(Color.WHITE)
                            setPadding(0, dp(10), 0, dp(3))
                        })
                        bars.addView(ProgressBar(this@accountDialog, null, android.R.attr.progressBarStyleHorizontal).apply {
                            progress = window.percent.toInt().coerceIn(0,100)
                        })
                        window.resetLabel()?.let { time ->
                            bars.addView(TextView(this@accountDialog).apply { text = "$time 초기화" })
                        }
                    }
                }
            }
            val row = LinearLayout(this)
            panel.addView(row)
            if (active) action(row, "새로고침") {
                scope.coroutineContext.cancelChildren()
                load()
            } else action(row, "전환") { change(true) { login.activate(entry.slot) } }
            action(row, "로그아웃") {
                AlertDialog.Builder(this).setTitle("로그아웃")
                    .setMessage("$name\n이 기기의 Joyride에서 이 계정을 삭제할까요?" +
                        if (active && entries.size > 1) "\n다음 저장 계정으로 전환됩니다." else "")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("로그아웃") { _, _ -> change(active) { login.remove(entry.slot) } }.show()
            }
            if (index < entries.lastIndex) panel.addView(View(this).apply { setBackgroundColor(0xff424249.toInt()) }, -1, dp(1))
        }
    }
    load()
    return modal
}
