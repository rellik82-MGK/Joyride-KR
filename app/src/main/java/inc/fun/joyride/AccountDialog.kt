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
    val modal = AlertDialog.Builder(this).setTitle(getString(R.string.accounts))
        .setView(ScrollView(this).apply { addView(panel) })
        .setNegativeButton(getString(R.string.close), null)
        .setPositiveButton(getString(R.string.add_account)) { _, _ -> if (available()) add() }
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
        }.onFailure { Toast.makeText(this, getString(R.string.account_failed), Toast.LENGTH_LONG).show() }
    }
    fun plan(value: String?) = getString(R.string.plan_label) + (value?.replace('_',' ')?.replaceFirstChar { it.uppercase() } ?: getString(R.string.unknown_value))
    fun load() {
        panel.removeAllViews()
        val entries = login.accounts()
        for ((index, entry) in entries.withIndex()) {
            val active = entry.slot == "session"
            val info = entry.info
            val name = info?.email ?: getString(R.string.no_email, index + 1)
            if (active) line(getString(R.string.active_account)).setTextColor(0xff87c3ff.toInt())
            line(name, true)
            if (entries.count { it.info?.email == info?.email } > 1)
                info?.workspace?.let { line(getString(R.string.workspace_id) + it.takeLast(8)) }
            val tier = line(plan(info?.plan))
            if (active) {
                val usage = line(getString(R.string.loading_usage))
                val bars = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                panel.addView(bars)
                scope.launch {
                    val result = runCatching { withContext(Dispatchers.IO) { login.usage() } }
                    ensureActive()
                    val data = result.getOrNull()
                    if (data?.plan != null) tier.text = plan(data.plan)
                    val status = (result.exceptionOrNull() as? ChatLogin.ExchangeFailed)?.status
                    usage.text = when {
                        status == 401 -> getString(R.string.expired_login)
                        data == null -> getString(R.string.no_usage) + (status?.let { " (HTTP $it)" } ?: "")
                        data.windows.isEmpty() -> getString(R.string.no_limits)
                        else -> getString(R.string.usage_scope)
                    }
                    data?.windows?.forEach { window ->
                        bars.addView(TextView(this@accountDialog).apply {
                            val percent = window.percent.toString().removeSuffix(".0")
                            text = getString(R.string.percent_used, window.label(this@accountDialog), percent)
                            setTextColor(Color.WHITE)
                            setPadding(0, dp(10), 0, dp(3))
                        })
                        bars.addView(ProgressBar(this@accountDialog, null, android.R.attr.progressBarStyleHorizontal).apply {
                            progress = window.percent.toInt().coerceIn(0,100)
                        })
                        window.resetLabel()?.let { time ->
                            bars.addView(TextView(this@accountDialog).apply { text = getString(R.string.reset_time, time) })
                        }
                    }
                }
            }
            val row = LinearLayout(this)
            panel.addView(row)
            if (active) action(row, getString(R.string.refresh_usage)) {
                scope.coroutineContext.cancelChildren()
                load()
            } else action(row, getString(R.string.switch_saved)) { change(true) { login.activate(entry.slot) } }
            action(row, getString(R.string.sign_out)) {
                AlertDialog.Builder(this).setTitle(getString(R.string.sign_out))
                    .setMessage(getString(R.string.remove_account, name) +
                        if (active && entries.size > 1) getString(R.string.next_account) else "")
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setPositiveButton(getString(R.string.sign_out)) { _, _ -> change(active) { login.remove(entry.slot) } }.show()
            }
            if (index < entries.lastIndex) panel.addView(View(this).apply { setBackgroundColor(0xff424249.toInt()) }, -1, dp(1))
        }
    }
    load()
    return modal
}
