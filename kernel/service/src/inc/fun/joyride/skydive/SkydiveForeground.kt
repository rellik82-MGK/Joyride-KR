package inc.`fun`.joyride.skydive

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.*
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import inc.`fun`.joyride.MainActivity
import inc.`fun`.joyride.R
import inc.`fun`.joyride.StartWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class SkydiveForeground : android.app.Service() {
    companion object {
        private val current = MutableStateFlow<SkydiveForeground?>(null)
        val session = current.asStateFlow()
        val active get() = current.value
    }
    private val main = Handler(Looper.getMainLooper())
    private val timing by lazy { JSONObject(assets.open("skydive/timing.json").bufferedReader()
        .use { it.readText() }) }
    private val transport get() = timing.getJSONObject("transport")
    val handshake get() = transport.getInt("skydiveHandshakeMs")
    private val idle = SessionIdle(
        { task, delay -> main.postDelayed(task, delay) },
        { task -> main.removeCallbacks(task) }
    ) { end("8초 동안 추가 명령이나 조작이 없어 Joyride를 종료했습니다.") }
    private val deadline = Runnable { end("연결 시간이 초과되었습니다") }
    private val start = SystemClock.elapsedRealtime()
    private lateinit var ax: SkydiveWindows
    private lateinit var screen: Rect
    private var controls: SkydiveOverlays? = null
    private var gesture: SkydiveGesture? = null
    private var peer: SkydivePeer? = null
    private var target: SkydiveWindows.Target? = null
    private var serial = 0L
    private var w = 0
    private var h = 0
    private var count = 0
    // Use the encoder clock. Main-thread delivery can batch several callbacks.
    private var secondStart = 0L
    private var inSecond = 0
    private var peak = 0
    @Volatile var generation = -1L
        private set
    private val locked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end("화면이 잠겨 공유를 종료했습니다")
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { end(); stopSelf(); return START_NOT_STICKY }
        if (active != null) return START_NOT_STICKY
        val projection = intent?.getParcelableExtra("projection", Intent::class.java)
        val task = intent?.getStringExtra("task")
        val access = SkydiveWindows.instance
        if (access == null || task.isNullOrBlank() || task.length > 8192 || projection == null) { stopSelf(); return START_NOT_STICKY }
        ax = access
        ax.dismissEndAlert()
        val manager = getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("session", getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "session").setSmallIcon(R.drawable.notification_cursor)
            .setContentTitle(getString(R.string.session_active)).setContentText("누르면 화면 공유와 제어가 중지됩니다")
            .setContentIntent(stop).setOngoing(true).build()
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        current.value = this
        registerReceiver(locked, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
        try {
            screen = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
            controls = SkydiveOverlays(ax, timing.getJSONObject("overlay").getLong("announcementMs"))
            gesture = SkydiveGesture(ax, screen, controls!!, timing.getJSONObject("input").getLong("skydiveHoldMs"))
            MainActivity.update(getString(R.string.connecting))
            StartWidget.refresh(this)
            check(ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME))
            peer = SkydivePeer(this, task, projection, captureSize()).also { it.start() }
            main.postDelayed(deadline, handshake.toLong())
            main.postDelayed({ end(getString(R.string.pill_timeout), timedOut = true) },
                transport.getLong("skydiveCallMs"))
        } catch (_: Exception) { end("화면 공유를 시작하지 못했습니다. Joyride 제어 권한을 확인하세요.") }
        return START_NOT_STICKY
    }

    private var dictating = false
    private var ready = false
    private val waiting = ArrayDeque<String>()

    // Do not send recognizer frames or let the remote peer act on the dictation UI.
    fun pauseForDictation(value: Boolean) {
        if (active !== this || dictating == value) return
        dictating = value
        idle.composing(value)
        observe()
    }

    fun followUp(text: String) {
        if (active !== this || text.isBlank() || text.length > 8192) return
        idle.activity()
        if (ready) {
            interruptInput()
            peer?.followUp(text)
        } else waiting.addLast(text)
    }

    fun connected() {
        if (active !== this) return
        main.removeCallbacks(deadline)
        ready = true
        idle.connected()
        while (waiting.isNotEmpty()) peer?.followUp(waiting.removeFirst())
        controls?.connected(false)
        MainActivity.update(getString(R.string.working))
        observe()
        Log.i("Joyride", "Connected in ${SystemClock.elapsedRealtime()-start} ms")
    }

    private fun captureSize() = SkydiveVideo.captureSize(screen.width(), screen.height())

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::screen.isInitialized) observe()
    }

    fun observe() {
        if (active !== this) return
        val bounds = ax.getSystemService(WindowManager::class.java)!!.maximumWindowMetrics.bounds
        val resized = bounds != screen
        val next = if (dictating) null else runCatching { ax.target() }.getOrNull()
        if (!resized && target == next) return
        if (resized) {
            // The gesture mapper shares this Rect. Invalidate old coordinates even
            // when the same app and focused view survive rotation.
            screen.set(bounds)
            w = 0
            h = 0
            peer?.resize(captureSize())
        }
        controls?.targetChanged(next != null)
        target = next
        interruptInput()
    }

    private val help = TapHelp()
    private val scroll = ScrollWatch()
    private val manual = ManualScroll()

    fun scrollSample(epoch: Long, at: Long, pixels: ByteArray) {
        if (active !== this || epoch < 0 || epoch != generation || help.showing) return
        if (manual.blocked) {
            if (manual.settled(at, pixels)) {
                observe()
                if (epoch != generation || !manual.showing || target == null || dictating) return
                // Discard queued pre-scroll commands and wait for fresh frame metadata.
                interruptInput()
                manual.awaitFrame(generation)
                idle.activity()
                Log.i("JoyrideInput", "manual_scroll settled; waiting for fresh frame")
            }
            return
        }
        val direction = scroll.sample(at, pixels) ?: return
        observe()
        val current = target ?: return
        if (generation != epoch || current.keyboard != null || dictating) return
        manual.begin(pixels)
        idle.activity()
        controls?.manualScroll(direction)
        Log.i("JoyrideInput", "manual_scroll direction=$direction unchanged=true")
    }

    fun scrolled(window: Int) {
        if (manual.showing && target?.id == window) manual.motion(SystemClock.uptimeMillis())
    }

    fun framePosted(epoch: Long) {
        if (active !== this || generation != epoch || !manual.consume(epoch)) return
        if (target == null || dictating || !ready) return
        idle.activity()
        peer?.followUp("화면이 이동했습니다. 새 화면을 확인하고 원래 요청의 남은 단계만 이어서 진행하세요. 이미 완료한 작업은 반복하지 마세요.")
        Log.i("JoyrideInput", "manual_scroll resumed on fresh frame")
    }

    private fun clearHelp(attempt: TapHelp.Attempt? = null) {
        if (help.clear(attempt)) controls?.clearManualTap()
    }

    fun userTouch() {
        if (manual.showing) {
            manual.motion(SystemClock.uptimeMillis())
            idle.activity()
            return
        }
        if (help.showing) idle.activity()
        interruptInput()
    }

    fun tapFeedback(window: Int) {
        if (help.feedback(window)) clearHelp()
    }

    private fun checkTap(attempt: TapHelp.Attempt, delivered: Boolean) {
        // Allow time for a click event, navigation or content change. Do not
        // prompt about an old target, keyboard keys, or a protected window.
        main.postDelayed({
            if (active !== this) return@postDelayed
            observe()
            if (attempt.navigation) {
                val current = target ?: return@postDelayed
                if (!runCatching { ax.keyboardNavigationAt(current, attempt.x.toInt(), attempt.y.toInt()) }
                        .getOrDefault(false)) return@postDelayed
            }
            if (!help.show(attempt, target?.id, generation)) return@postDelayed
            Log.i("JoyrideInput", "manual_hint shown navigation=${attempt.navigation}")
            idle.activity()
            controls?.manualTap(attempt.x, attempt.y)
            main.postDelayed({ clearHelp(attempt) }, 8000L)
        }, if (delivered) 1200L else 0L)
    }

    fun interruptInput() {
        scroll.reset()
        if (manual.showing) controls?.clearManualScroll()
        manual.clear()
        controls?.clearSwipe()
        clearHelp()
        generation = if (target == null) -1L else ++serial
        gesture?.cancel()
        peer?.interrupt()
    }

    fun frame(epoch: Long, stamp: Long, width: Int, height: Int): Boolean {
        if (active !== this || epoch != generation || epoch < 0) return false
        // The encoder can still have a picture from the previous orientation queued.
        if ((width > height) != (screen.width() > screen.height())) return false
        if (w != 0 && (w != width || h != height)) {
            end("화면 해상도가 변경되었습니다")
            return false
        }
        w = width
        h = height
        if (stamp - secondStart >= 1000) {
            secondStart = stamp
            inSecond = 0
        }
        peak = maxOf(peak, ++inSecond)
        if (++count == 1) Log.i("Joyride", "First picture ${w}x$h in ${SystemClock.elapsedRealtime()-start} ms")
        return true
    }

    private var inputSequence = 0L

    fun dispatch(method: String, p: JSONObject, done: (Boolean) -> Unit) {
        if (active !== this) return done(false)
        if (method == "drag" && p.optString("phase") == "cancel") {
            scroll.reset()
            gesture?.cancel(p.optLong("gesture_id", -1))
            return done(true)
        }
        observe()
        // Limit diagnostics to Play Store gestures. Never log text, node labels or raw RPCs.
        val diagnostic = target?.app == "com.android.vending" &&
            (method == "click" || method == "drag" || method == "skydive_cursor")
        val request = if (diagnostic) ++inputSequence else 0L
        val trace: (String) -> Unit = { line ->
            if (diagnostic) Log.i("JoyrideInput", "#$request $line")
        }
        if (target == null && method == "click") Log.i("JoyrideInput", "click rejected=no_target")
        val window = target ?: return done(false)
        val epoch = p.optLong("input_window", -1)
        if (diagnostic) trace("request=$method window=${window.id} epoch=$epoch/$generation frame=${w}x$h")
        if (epoch != generation || w == 0) {
            trace("reject=stale_frame")
            return done(false)
        }
        if (manual.blocked) return done(false)
        if (help.showing) {
            if (method != "skydive_label" || actionHint(p.optString("text")) != ActionHint.SWIPE_UP)
                return done(false)
            clearHelp()
        }
        // Only actual work counts. A stationary cursor and background updates
        // must not keep the session alive indefinitely.
        if (method == "click" || method == "drag" || method == "press_key" ||
            method == "type_text" || method == "skydive_ink" || method == "skydive_label") idle.activity()
        if (method == "click" || method == "drag" || method == "press_key" || method == "type_text") clearHelp()
        if (method == "click" || method == "press_key" || method == "type_text") scroll.reset()
        val track = method == "drag" && window.keyboard == null && h > 0
        val phase = if (track) p.optString("phase") else ""
        if (track && (phase.isEmpty() || phase == "down")) {
            scroll.start(p.optInt("from_x", p.optInt("x", -1)), p.optInt("from_y", p.optInt("y", -1)),
                SystemClock.uptimeMillis())
        }
        val attempt = if (method == "click" && p.optString("mouse_button") != "right" &&
            !dictating && h > 0) {
            val x = p.optInt("x", -1) * screen.width().toFloat() / w
            val y = p.optInt("y", -1) * screen.height().toFloat() / h
            if (window.keyboard == null) help.start(x, y, window.id, generation)
            else {
                val nav = runCatching { ax.keyboardNavigationAt(window, x.toInt(), y.toInt()) }.getOrDefault(false)
                if (nav) {
                    val blocked = help.start(x, y, window.id, generation, navigation = true)
                    checkTap(blocked, false)
                    return done(false)
                }
                null
            }
        } else null
        // Shortcuts and typing can start an action without moving the pointer.
        if (method == "press_key" || method == "type_text") controls?.dismissGreeting()
        try {
            when (method) {
                "skydive_label" -> done(controls?.announce(p.getString("text")) == true)
                "skydive_ink" -> done(controls?.draw(p, w, h) == true)
                "type_text" -> done(SkydiveEditor.apply(ax, window, p, p.getString("text")))
                "press_key" -> done(when (p.getString("key").lowercase()) {
                    "back","esc","escape","browser_back","browserback","alt+left" ->
                        ax.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    "spotlight" -> {
                        val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                        val pkg = home?.activityInfo?.packageName ?: return done(false)
                        ax.startActivity(Intent(Intent.ACTION_ALL_APPS).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }
                    else -> SkydiveEditor.apply(ax, window, p, null)
                })
                else -> gesture!!.apply(window, method, p, w, h, trace, { delivered ->
                    if (attempt != null) checkTap(attempt, delivered)
                }) { ok ->
                    if (track && epoch == generation && active === this) {
                        if (!ok) scroll.reset()
                        else if (phase == "up" || phase.isEmpty()) {
                            scroll.finish(p.optInt("to_x", p.optInt("x", -1)), p.optInt("to_y", p.optInt("y", -1)),
                                w, h, SystemClock.uptimeMillis())
                        }
                    }
                    if (!ok && method == "click") Log.i("JoyrideInput", "click rejected keyboard=${window.keyboard != null}")
                    trace("completed=$ok")
                    done(ok)
                }
            }
        } catch (e: Exception) {
            if (track) scroll.reset()
            trace("exception=${e.javaClass.simpleName}")
            done(false)
        }
    }

    fun end(reason: String? = null, timedOut: Boolean = false, accessDenied: Boolean = false) {
        if (active !== this) return
        idle.close()
        current.value = null
        ax.clearBinding()
        generation = -1
        main.removeCallbacksAndMessages(null)
        gesture?.cancel()
        unregisterReceiver(locked)
        peer?.close()
        val pillShown = try {
            reason != null && (timedOut || actionHint(reason) != ActionHint.NORMAL) && controls?.showEndPill(reason) == true
        } catch (e: RuntimeException) {
            Log.w("Joyride", "Could not show timeout message", e)
            false
        }
        if (!pillShown) controls?.close()
        StartWidget.refresh(this)
        if (accessDenied) MainActivity.skydiveDenied() else MainActivity.update(reason.orEmpty())
        if (help.showing && reason == null) {
            Toast.makeText(this, "직접 눌러야 하는 단계에서 연결이 끝났습니다. 작업 결과를 확인해 주세요.", Toast.LENGTH_LONG).show()
        }
        val message = reason ?: "작업이 종료되었습니다"
        if (reason != null && !pillShown) Toast.makeText(this, reason, Toast.LENGTH_SHORT).show()
        Log.i("Joyride", "$message · $count usable frames · peak $peak in one second")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        // Also close the background task when Stop came from the tile or notification.
        // Keep the OS-managed accessibility binding for the next assistant invocation.
        runCatching {
            getSystemService(ActivityManager::class.java)?.appTasks?.forEach { task ->
                if (task.taskInfo?.baseIntent?.component?.packageName == packageName) {
                    task.finishAndRemoveTask()
                }
            }
        }.onFailure { Log.w("Joyride", "Could not close task", it) }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (rootIntent?.component?.packageName == packageName) end()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() { end(); super.onDestroy() }
}
