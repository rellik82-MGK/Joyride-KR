package inc.`fun`.joyride

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.*
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.*
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.animation.DecelerateInterpolator
import android.widget.*
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.ComponentActivity
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsClient
import inc.`fun`.joyride.art.*
import inc.`fun`.joyride.skydive.SkydiveForeground
import inc.`fun`.joyride.skydive.SkydiveWindows
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.net.UnknownHostException

class MainActivity : ComponentActivity() {
    // Only the state-checked loopback request can authenticate the user.
    private val authTab = AuthTabIntent.registerActivityResultLauncher(this) { result ->
        if (result.resultCode == AuthTabIntent.RESULT_CANCELED) cancelCallback?.invoke()
    }
    private enum class Page { WELCOME, SIGN_IN, ACCESS, HOME }
    private val login by lazy { ChatLogin(applicationContext) }
    private val setup by lazy { getSharedPreferences("setup", MODE_PRIVATE) }
    private val live get() = SkydiveForeground.active != null
    private val connected get() = SkydiveWindows.instance != null
    private val controls by lazy { ComponentName(this, SkydiveWindows::class.java) }
    private val accessGuide = AccessGuide.current()
    // A service can still be enabled while Android is rebinding it after an update.
    private val controlsEnabled get() = connected || isServiceEnabled(contentResolver, controls)
    private val controlsWait = ControlsWait()
    private val main = Handler(Looper.getMainLooper())
    private val reconnectTimeout = Runnable { refresh() }
    private val back = OnBackInvokedCallback { goBack() }
    private lateinit var container: ScrollView
    private lateinit var pages: FrameLayout
    private val current get() = pages.getChildAt(pages.childCount - 1)
    private lateinit var page: Page
    private var unwrapped = false
    private var awaitingLogin = false
    private enum class AccessStep { INTRO, GUIDE, RETRY }
    private var accessStep = AccessStep.INTRO
    private var accessDenied = false
    private var shortcutStart = false
    private var pendingStart = false
    private var pendingTask = ""
    private var popup: PopupMenu? = null
    private var dialog: AlertDialog? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        container = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setOnApplyWindowInsetsListener { v, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                val pad = ((windowManager.currentWindowMetrics.bounds.width() - safe.left - safe.right - dp(520)) / 2).coerceAtLeast(0)
                v.setPadding(safe.left + pad, safe.top, safe.right + pad, safe.bottom)
                insets
            }
        }
        pages = FrameLayout(this)
        container.addView(pages, MATCH_PARENT, MATCH_PARENT)
        setContentView(container)
        unwrapped = state?.getBoolean("unwrapped") == true
        awaitingLogin = state?.getBoolean("awaitingLogin") ?: signing
        accessStep = state?.getString("accessStep")?.let(AccessStep::valueOf) ?: AccessStep.INTRO
        pendingStart = state?.getBoolean("pendingStart") == true
        pendingTask = state?.getString("task").orEmpty()
        controlsWait.deadline = state?.getLong("controlsDeadline") ?: 0L
        accessDenied = state?.getBoolean("accessDenied") == true
        shortcutStart = state?.getBoolean("shortcutStart") ?: isDictationShortcut(intent)
        if (state?.getBoolean("compact") == true) showBar()
        val saved = state?.getString("page")?.let(Page::valueOf)
        show(when {
            live -> Page.HOME
            saved != null -> saved
            !setup.getBoolean("welcomed", false) -> Page.WELCOME
            !login.signedIn -> Page.SIGN_IN
            !setup.getBoolean("finished", false) -> Page.ACCESS
            else -> Page.HOME
        })
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("compact", bar != null && (pendingStart || waitingPermission))
        out.putString("page", page.name)
        out.putBoolean("unwrapped", (current as? WelcomeView)?.unwrapped ?: unwrapped)
        out.putBoolean("awaitingLogin", awaitingLogin)
        out.putString("accessStep", accessStep.name)
        out.putBoolean("accessDenied", accessDenied)
        out.putBoolean("shortcutStart", shortcutStart)
        out.putBoolean("pendingStart", pendingStart)
        if (pendingStart) out.putString("task", pendingTask)
        out.putLong("controlsDeadline", controlsWait.deadline)
    }

    private fun show(next: Page, rebuild: Boolean = false) {
        if (::page.isInitialized && page == next && !rebuild) return
        if (next != Page.HOME) hideBar()
        page = next
        val intro = (current as? WelcomeView)?.takeIf {
            next == Page.SIGN_IN && it.width > 0 && ValueAnimator.areAnimatorsEnabled()
        }
        if (intro == null) pages.removeAllViews()
        val screen = when (next) {
            Page.WELCOME -> WelcomeView(this, unwrapped) {
                unwrapped = true
                setup.edit().putBoolean("welcomed", true).apply()
                show(Page.SIGN_IN)
            }
            Page.SIGN_IN -> SetupView(this, false, ::goBack, ::signIn) {}
            Page.ACCESS -> SetupView(this, true, ::goBack, ::enableAccess, ::skip)
            Page.HOME -> HomeView(this, {
                if (google != null) endDictation()
                else if (live) SkydiveForeground.active?.end() else dictate()
            }, ::options) { browse(Uri.parse("https://discord.gg/qYBbGmwBhr")) }
        }
        pages.addView(screen, MATCH_PARENT, MATCH_PARENT)
        if (intro != null) {
            // Cover the greeting in place. Joy stays at his final pose until the new page passes.
            intro.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            screen.setBackgroundColor(Color.BLACK)
            screen.translationX = intro.width.toFloat()
            screen.animate().translationX(0f).setDuration(300).setInterpolator(DecelerateInterpolator())
                .withEndAction { pages.removeView(intro) }.start()
        }
        container.scrollTo(0, 0)
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(back)
        if (next == Page.SIGN_IN || next == Page.ACCESS)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, back)
        refresh()
    }

    private fun goBack() {
        when (page) {
            Page.SIGN_IN -> { unwrapped = true; show(Page.WELCOME) }
            Page.ACCESS -> {
                if (accessStep != AccessStep.INTRO && controlsEnabled) return finishSetup()
                when (accessStep) {
                    AccessStep.RETRY -> showAccessGuide()
                    AccessStep.GUIDE -> {
                        accessStep = AccessStep.INTRO
                        show(Page.ACCESS, rebuild = true)
                    }
                    AccessStep.INTRO -> if (pendingStart) skip() else show(Page.SIGN_IN)
                }
            }
            else -> Unit
        }
    }

    private fun refresh() {
        if (page == Page.HOME && denialPending && !live) {
            denialPending = false
            accessDenied = true
            shortcutStart = false
            pendingStart = false
            controlsWait.deadline = 0L
            awaitingLogin = false
            signInError = null
        }
        if (page == Page.SIGN_IN && awaitingLogin && login.signedIn) {
            awaitingLogin = false
            return show(Page.ACCESS)
        }
        if ((page == Page.ACCESS || page == Page.HOME) && !login.signedIn && !live) {
            pendingStart = false
            controlsWait.deadline = 0L
            return show(Page.SIGN_IN)
        }
        if (page == Page.ACCESS && (accessStep != AccessStep.INTRO || pendingStart) && controlsEnabled) return finishSetup()
        when (val view = current) {
            is SetupView -> if (page == Page.SIGN_IN) {
                val title = getString(R.string.powered)
                if (finishingLogin) view.show(title, getString(R.string.sharing_notice), getString(R.string.finishing_login), busy = true)
                else if (signing) view.show(title, getString(R.string.browser_return),
                    if (browserUrl == null) getString(R.string.opening_login) else getString(R.string.resume_login), busy = browserUrl == null)
                else view.show(title,
                    signInError ?: getString(R.string.sharing_notice),
                    if (login.signedIn) getString(R.string.continue_label) else getString(R.string.login_button))
            } else {
                val title = getString(R.string.use_apps)
                val controls = getString(R.string.controls_name)
                if (controlsEnabled) view.show(title, getString(R.string.disable_controls, controls), getString(R.string.continue_label))
                else if (accessStep != AccessStep.INTRO)
                    view.showAccessHelp(accessStep == AccessStep.RETRY, ::openAppInfo, ::showAccessGuide, accessGuide)
                else view.show(title, getString(R.string.enable_controls, controls),
                    getString(R.string.enable_apps), canSkip = true)
            }
            is HomeView -> {
                if (google != null) return showListening(listening)
                if ((accessDenied || awaitingLogin) && !live) {
                    if (signing || (accessDenied && (!awaitingLogin || signInError != null))) {
                        return view.showAccount(signing, finishingLogin, browserUrl != null, signInError, ::signIn)
                    }
                    message = signInError.orEmpty()
                    awaitingLogin = false
                    accessDenied = false
                }
                if (controlsWait.deadline != 0L && visible.value === this) {
                    main.removeCallbacks(reconnectTimeout)
                    when (controlsWait.advance(SystemClock.uptimeMillis(), connected, controlsEnabled)) {
                        ControlsWait.Result.ENABLE -> return show(Page.ACCESS)
                        ControlsWait.Result.WAIT -> main.postAtTime(reconnectTimeout, controlsWait.deadline)
                        ControlsWait.Result.READY -> share()
                        ControlsWait.Result.TIMEOUT -> {
                            pendingStart = false
                            hideBar()
                            message = getString(R.string.controls_timeout)
                        }
                        ControlsWait.Result.IDLE -> Unit
                    }
                }
                val status = if (controlsWait.deadline != 0L) getString(R.string.controls_wait) else message
                view.show(live, pendingStart, status)
            }
        }
    }

    private fun browse(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.browser_required), Toast.LENGTH_LONG).show()
        }
    }

    private fun openSignIn(uri: Uri): Boolean {
        val browser = CustomTabsClient.getPackageName(this, null)
        if (browser != null && CustomTabsClient.isAuthTabSupported(this, browser)) {
            val tab = AuthTabIntent.Builder().build()
            tab.intent.setPackage(browser)
            try {
                tab.launch(authTab, uri, ChatLogin.RETURN_SCHEME)
                return true
            } catch (_: ActivityNotFoundException) {
                // The browser may have changed since the capability check.
            }
        }
        startActivity(Intent(Intent.ACTION_VIEW, uri))
        return false
    }

    private fun signIn() {
        val switching = page == Page.HOME
        if (!switching && login.signedIn) return show(Page.ACCESS)
        awaitingLogin = true
        if (signing) {
            try {
                browserUrl?.let { openSignIn(it) }
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, getString(R.string.browser_required), Toast.LENGTH_LONG).show()
            }
            return
        }
        signing = true
        signInError = null
        refresh()
        val auth = login
        val app = applicationContext
        val service = Intent(app, SignInService::class.java)
        fun finishCallback() {
            if (cancelCallback == null) return
            cancelCallback = null
            browserUrl = null
            app.stopService(service)
        }
        loginScope.launch {
            val failure = runCatching {
                auth.login(switching = switching, openBrowser = { uri, cancel ->
                    withContext(Dispatchers.Main) {
                        val activity = awaitActivity()
                        activity.startForegroundService(service)
                        cancelCallback = cancel
                        browserUrl = uri
                        activity.openSignIn(uri)
                    }
                }, awaitReturn = {
                    withContext(Dispatchers.Main) {
                        finishCallback()
                        finishingLogin = true
                        visible.value?.refresh()
                        awaitActivity()
                        Unit
                    }
                })
            }.exceptionOrNull()
            withContext(Dispatchers.Main) {
                finishCallback()
                signing = false
                finishingLogin = false
                signInError = when (failure) {
                    null -> null
                    is ActivityNotFoundException -> getString(R.string.browser_required)
                    is ChatLogin.Denied -> getString(R.string.login_failed)
                    is UnknownHostException -> getString(R.string.offline)
                    is TimeoutCancellationException, is java.net.SocketTimeoutException -> getString(R.string.login_expired)
                    is ChatLogin.ExchangeFailed -> getString(R.string.login_http, failure.status)
                    else -> getString(R.string.check_login)
                }
                if (failure != null) android.util.Log.w("Joyride", "Sign-in failed: " + failure.javaClass.simpleName)
                visible.value?.refresh()
            }
        }
    }

    private fun showAccessGuide() {
        accessStep = AccessStep.GUIDE
        refresh()
    }

    private fun openAppInfo() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            accessStep = AccessStep.RETRY
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.long_press_info), Toast.LENGTH_LONG).show()
        }
    }

    private fun enableAccess() {
        if (controlsEnabled) return finishSetup()
        try {
            // Stock Settings scrolls to and highlights this preference. Other Settings apps can ignore it.
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", controls.flattenToString()))
            accessStep = AccessStep.GUIDE
            val hint = if (accessGuide == AccessGuide.ANDROID) R.string.controls_hint else R.string.galaxy_hint
            Toast.makeText(this, getString(hint, getString(R.string.controls_name)),
                Toast.LENGTH_LONG).show()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, getString(R.string.accessibility_settings), Toast.LENGTH_LONG).show()
        }
    }

    private fun skip() {
        pendingStart = false
        finishSetup()
    }

    private fun finishSetup() {
        accessStep = AccessStep.INTRO
        setup.edit().putBoolean("finished", true).apply()
        val resumeStart = pendingStart
        pendingStart = false
        show(Page.HOME)
        if (resumeStart) startSession(pendingTask)
    }

    private fun chooseLanguage() {
        val languages = linkedMapOf("en" to "English", "ko" to "한국어")
        val selected = languages.keys.indexOf(getString(R.string.dictation_locale).substringBefore('-'))
        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.choose_language)
            .setSingleChoiceItems(languages.values.toTypedArray(), selected) { picker, index ->
                picker.dismiss()
                getSystemService(android.app.LocaleManager::class.java)!!.applicationLocales =
                    android.os.LocaleList.forLanguageTags(languages.keys.elementAt(index))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun options(anchor: View) {
        if (pendingStart || signing || popup != null) return
        val options = PopupMenu(this, anchor, Gravity.END, 0, R.style.InstantPopupMenu)
        options.menu.add(R.string.language).setOnMenuItemClickListener {
            chooseLanguage()
            true
        }
        if (live) {
            options.menu.add(R.string.next_command).setOnMenuItemClickListener {
                dictate()
                true
            }
        }
        options.menu.add(R.string.type_command).setOnMenuItemClickListener {
            editCommand()
            true
        }
        options.setOnDismissListener { popup = null }
        popup = options
        if (live) return options.show()
        options.menu.add(R.string.assistant_settings).setOnMenuItemClickListener {
            chooseAssistant()
            true
        }
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            options.menu.add(R.string.replay_setup).setOnMenuItemClickListener {
                unwrapped = false
                show(Page.WELCOME)
                true
            }
        }
        options.menu.add(getString(R.string.accounts)).setOnMenuItemClickListener {
            manageAccounts()
            true
        }
        options.show()
    }

    private fun manageAccounts() {
        dialog = accountDialog(login, ::signIn, { activeChanged ->
            if (activeChanged) {
                accessDenied = false
                awaitingLogin = false
                signInError = null
                message = ""
            }
            if (!login.signedIn) {
                setup.edit().remove("finished").apply()
                show(Page.SIGN_IN)
            } else {
                refresh()
                manageAccounts()
            }
        }, { !live && !pendingStart && !signing && google == null }).also { it.show() }
    }

    private var bar: TextView? = null
    private var countdown: TextView? = null
    private var waitingPermission = false
    private var resumeDictation = false
    private val closeBar = Runnable { if (bar != null && google == null && !pendingStart) finish() }

    private fun showBar() {
        main.removeCallbacks(closeBar)
        if (bar != null) return
        val strip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xfa151c29.toInt())
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), 0xff40516a.toInt())
            }
            setPadding(dp(16), 0, 0, 0)
        }
        strip.addView(ImageView(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(0xff80d8ff.toInt())
        }, dp(22), dp(22))
        val label = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            text = getString(R.string.preparing_dictation)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 2
            setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        bar = label
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(label, MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        countdown = TextView(this).apply {
            setTextColor(0xff97ceff.toInt())
            textSize = 14f
            typeface = android.graphics.Typeface.MONOSPACE
            gravity = Gravity.CENTER
            includeFontPadding = false
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            center.addView(this, MATCH_PARENT, dp(21))
        }
        strip.addView(center, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        strip.addView(TextView(this).apply {
            text = "×"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = getString(R.string.cancel_dictation)
            setOnClickListener {
                if (google != null) endDictation() else if (!pendingStart) finish()
            }
        }, dp(48), dp(48))
        setContentView(strip)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.attributes = window.attributes.apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            val metrics = windowManager.currentWindowMetrics
            val safe = metrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            y = safe.top + dp(8)
            width = minOf(dp(252), metrics.bounds.width() - dp(16))
            height = dp(52)
        }
    }

    private fun hideBar() {
        if (bar == null) return
        main.removeCallbacks(closeBar)
        bar = null
        countdown = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.attributes = window.attributes.apply {
            gravity = Gravity.FILL
            y = 0
            width = MATCH_PARENT
            height = MATCH_PARENT
        }
        setContentView(container)
    }

    private var google: GoogleCommand? = null
    private var listening = ""
    private fun showListening(text: String) {
        listening = text
        val title = text.substringBefore('\n')
        countdown?.apply {
            val digits = listening.substringAfter('\n', "")
            visibility = if (digits.isEmpty()) View.GONE else View.VISIBLE
            if (this.text != digits) this.text = digits
        }
        val label = bar
        if (label == null) (current as? HomeView)?.showDictation(text)
        else if (label.text != title) label.text = title
    }

    private val microphone = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { allowed ->
        waitingPermission = false
        SkydiveForeground.active?.pauseForDictation(false)
        if (allowed) {
            if (visible.value === this) dictate() else resumeDictation = true
        } else {
            hideBar()
            Toast.makeText(this, getString(R.string.mic_permission), Toast.LENGTH_LONG).show()
            editCommand()
        }
    }

    private fun dictate() {
        if (google != null || pendingStart || signing || accessDenied) return
        SkydiveForeground.active?.pauseForDictation(true)
        val permission = android.Manifest.permission.RECORD_AUDIO
        if (checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            waitingPermission = true
            microphone.launch(permission)
            return
        }
        showListening(getString(R.string.preparing_mic))
        val session = GoogleCommand(this, compact = bar != null, progress = { ticks ->
            val title = getString(R.string.dictate_auto)
            showListening(getString(R.string.listening_countdown, title, ticks / 10, ticks % 10))
        }) { text, error ->
            if (text == null) endDictation(getString(R.string.speech_error, error))
            else {
                endDictation(submit = true)
                startSession(text)
            }
        }
        google = session
        session.start()
    }

    private fun endDictation(error: String? = null, submit: Boolean = false) {
        val session = google ?: return
        google = null
        session.cancel()
        listening = ""
        countdown?.visibility = View.GONE
        SkydiveForeground.active?.pauseForDictation(false)
        if (bar != null) {
            if (submit) bar?.text = getString(R.string.sending)
            else if (error == null) finish()
            else {
                bar?.text = error
                main.postDelayed(closeBar, 3200)
            }
            return
        }
        if (error != null) message = error
        if (!submit && error == null && !live && !isChangingConfigurations) finishAndRemoveTask()
        else if (!submit) refresh()
    }

    private fun editCommand() {
        if (pendingStart || page != Page.HOME || !login.signedIn) return
        val input = EditText(this).apply {
            hint = getString(R.string.one_command)
            maxLines = 6
        }
        val editingSession = SkydiveForeground.active
        editingSession?.pauseForDictation(true)
        val review = AlertDialog.Builder(this)
            .setTitle(R.string.review_command)
            .setOnDismissListener { editingSession?.pauseForDictation(false) }
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.run_command, null)
            .show()
        dialog = review
        review.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                val task = input.text.toString().trim()
                if (task.isBlank() || task.length > 8192) {
                    input.error = getString(R.string.invalid_command)
                } else {
                    review.dismiss()
                    startSession(task)
                }
            }
        }
    }

    private fun startSession(task: String) {
        if (page != Page.HOME || accessDenied || signing || pendingStart) return
        message = ""
        if (!login.signedIn) return show(Page.SIGN_IN)
        if (task.isBlank() || task.length > 8192) return
        SkydiveForeground.active?.let { running ->
            running.followUp(task)
            if (bar != null) finish() else moveTaskToBack(true)
            return
        }
        pendingTask = task
        pendingStart = true
        controlsWait.begin(SystemClock.uptimeMillis())
        refresh()
    }

    private fun share() {
        val manager = getSystemService(MediaProjectionManager::class.java)!!
        val prompt = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        startActivityForResult(prompt, SCREEN)
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != SCREEN || !pendingStart) return
        val task = pendingTask
        pendingTask = ""
        pendingStart = false
        if (result == RESULT_OK && data != null && login.signedIn && !live) {
            if (!connected) message = getString(R.string.controls_timeout)
            else startForegroundService(Intent(this, SkydiveForeground::class.java)
                .putExtra("projection", data).putExtra("task", task))
        }
        if (bar != null) {
            if (message.isNotEmpty()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        refresh()
    }

    private fun chooseAssistant() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles?.isRoleAvailable(RoleManager.ROLE_ASSISTANT) == true &&
            !roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
            try {
                startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), ASSISTANT)
                return
            } catch (_: ActivityNotFoundException) {
                // Some devices only expose the default apps screen.
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.assistant_help, Toast.LENGTH_LONG).show()
        }
    }

    // Recents and launcher taps must never reopen the recognizer.
    private fun isDictationShortcut(source: Intent): Boolean {
        if (source.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        if (source.component?.className == "$packageName.WidgetStart") return true
        return source.action == Intent.ACTION_ASSIST &&
            getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true &&
            getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shortcutStart = isDictationShortcut(intent)
        if (!shortcutStart && !pendingStart) hideBar()
    }

    override fun onResume() {
        super.onResume()
        visible.value = this
        refresh()
        if (resumeDictation) {
            resumeDictation = false
            if (page == Page.HOME) dictate()
        } else if (shortcutStart) {
            shortcutStart = false
            if (page == Page.HOME && !pendingStart) {
                dialog?.dismiss()
                showBar()
                dictate()
            }
        }
    }

    override fun onPause() {
        endDictation()
        main.removeCallbacks(reconnectTimeout)
        popup?.dismiss()
        visible.compareAndSet(this, null)
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacks(closeBar)
        dialog?.dismiss()
        super.onDestroy()
    }

    companion object {
        internal fun isServiceEnabled(resolver: ContentResolver, service: ComponentName): Boolean {
            val enabled = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            return enabled?.split(':')?.any { ComponentName.unflattenFromString(it) == service } == true
        }

        private const val SCREEN = 2
        private const val ASSISTANT = 4
        private val visible = MutableStateFlow<MainActivity?>(null)
        private val loginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineName("ChatGPT sign-in"))
        private const val RETURN_TIMEOUT_MS = 180_000L
        private suspend fun awaitActivity() = withTimeout(RETURN_TIMEOUT_MS) { visible.filterNotNull().first() }

        private var finishingLogin = false
        private var signing = false
        private var browserUrl: Uri? = null
        private var cancelCallback: (() -> Unit)? = null
        private var signInError: String? = null
        private var message = ""
        private var denialPending = false

        internal fun skydiveDenied() {
            denialPending = true
            update("")
        }

        fun update(text: String? = null) {
            if (text != null) message = text
            visible.value?.refresh()
        }
    }
}

internal fun dictatedCommand(results: List<String>?): String? =
    results?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 8192 }
