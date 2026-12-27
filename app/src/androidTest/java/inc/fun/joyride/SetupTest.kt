package inc.`fun`.joyride

import android.speech.RecognizerIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.CharacterStyle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.VideoView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import inc.`fun`.joyride.art.HomeView
import inc.`fun`.joyride.art.GalaxyGuideView
import inc.`fun`.joyride.art.SetupView
import inc.`fun`.joyride.art.WelcomeView
import inc.`fun`.joyride.art.dp
import inc.`fun`.joyride.skydive.SkydiveWindows
import java.util.Locale
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test

class SetupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val setup = context.getSharedPreferences("setup", Context.MODE_PRIVATE)
    private val account = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    // Simulate only the presence of an account. No browser, network, access grant or projection.
    private fun withSetup(welcomed: Boolean, signedIn: Boolean, finished: Boolean = false, body: () -> Unit) {
        assumeFalse(account.contains("session"))
        val saved = setup.all
        try {
            setup.edit().putBoolean("welcomed", welcomed).putBoolean("finished", finished).commit()
            if (signedIn) account.edit().putString("session", "test-only").commit()
            body()
        } finally {
            if (account.getString("session", null) == "test-only") account.edit().remove("session").commit()
            val editor = setup.edit()
            for (key in listOf("welcomed", "finished")) {
                editor.remove(key)
                (saved[key] as? Boolean)?.let { editor.putBoolean(key, it) }
            }
            editor.commit()
        }
    }

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).descendants())
        }
    }

    private fun MainActivity.controls() = window.decorView.descendants().filter { it.isShown }
    private fun MainActivity.button(name: String) = controls().filterIsInstance<Button>().single { it.text == name }
    private fun ActivityScenario<MainActivity>.awaitText(text: String) {
        val deadline = SystemClock.uptimeMillis() + 4000
        while (SystemClock.uptimeMillis() < deadline) {
            var found = false
            onActivity { a -> found = a.controls().filterIsInstance<TextView>().any { it.text.toString() == text } }
            if (found) return
            SystemClock.sleep(40)
        }
        fail("Never saw $text")
    }

    @Test fun bottomButtonsAndCaptionBaselinesMatchAcrossPages() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val width = context.dp(412)
            val height = context.dp(860)
            fun ViewGroup.footer(label: String): Rect {
                measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                layout(0, 0, width, height)
                val view = descendants().filterIsInstance<TextView>().single { it.text.toString() == label }
                val lastBaseline = view.baseline + view.layout.getLineBaseline(view.lineCount - 1) -
                    view.layout.getLineBaseline(0)
                return Rect(0, lastBaseline, view.width, view.height).also { offsetDescendantRectToMyCoords(view, it) }
            }
            val welcome = WelcomeView(context, false) {}
            val signIn = SetupView(context, false, {}, {}, {}).apply { show("ChatGPT", "", "ChatGPT로 로그인") }
            val access = SetupView(context, true, {}, {}, {}).apply { show("Apps", "", "앱 접근 허용", true) }
            val home = HomeView(context, {}, {}, {})
            val next = welcome.footer("다음")
            assertEquals(height - context.dp(24), next.bottom)
            assertEquals(next, signIn.footer("ChatGPT로 로그인"))
            assertEquals(next, access.footer("나중에 하기"))
            assertEquals(welcome.footer("파란 점을 끌어 포장을 열어 보세요").top,
                home.footer(context.getString(R.string.home_credit)).top)
        }
    }

    @Test fun galaxyGuideKeepsSettingsAndRetryActionsDistinct() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (profile in AccessGuide.entries.filter { it != AccessGuide.ANDROID }) {
                val config = Configuration(context.resources.configuration).apply { setLocale(Locale.KOREA) }
                val korean = context.createConfigurationContext(config)
                val taps = mutableListOf<String>()
                val view = SetupView(korean, true, {}, { taps.add("access") }, { taps.add("skip") })
                fun press(label: String) {
                    val button = view.descendants().filterIsInstance<Button>().single { it.text == label }
                    assertEquals(View.VISIBLE, button.visibility)
                    assertTrue(button.performClick())
                }
                fun help(retry: Boolean) = view.showAccessHelp(retry, { taps.add("info") }, { taps.add("guide") }, profile)
                view.show("앱을 대신 조작할 수 있어요", "", "앱 접근 허용", canSkip = true)
                assertTrue(view.descendants().none { it is GalaxyGuideView || it is VideoView })
                press("나중에 하기")
                press("앱 접근 허용")
                help(false)
                val animation = view.descendants().filterIsInstance<GalaxyGuideView>().single()
                help(false)
                assertSame(animation, view.descendants().filterIsInstance<GalaxyGuideView>().single())
                assertTrue(view.descendants().none { it is VideoView })
                press("접근성 설정 열기")
                press("앱 정보 열기")
                help(true)
                assertTrue(view.descendants().none { it is GalaxyGuideView || it is VideoView })
                assertTrue(view.descendants().filterIsInstance<TextView>().any { "설치된 앱에서" in it.text })
                press("접근성 설정 열기")
                press("아직도 차단되나요?")
                help(false)
                press("앱 정보 열기")
                assertEquals(1, view.descendants().count { it is GalaxyGuideView })
                assertEquals(listOf("skip", "access", "access", "info", "access", "guide", "info"), taps)
            }
        }
    }

    @Test fun stockGuideStillUsesVideoOnlyForRestrictedSettings() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = SetupView(context, true, {}, {}, {})
            assertTrue(view.descendants().none { it is GalaxyGuideView || it is VideoView })
            view.showAccessHelp(false, {}, {})
            assertEquals(1, view.descendants().count { it is VideoView })
            view.showAccessHelp(true, {}, {})
            assertTrue(view.descendants().none { it is VideoView })
        }
    }

    @Test fun homeCreditLinksOnlyFunIncToItsProfile() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            var opened: Intent? = null
            val host = object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) { opened = intent }
            }
            val credit = HomeView(host, {}, {}, {}).descendants().filterIsInstance<TextView>()
                .single { it.text.toString() == "fun.inc의 실험 프로젝트\nOpenAI와 제휴 관계가 없습니다" }
            val text = credit.text as Spanned
            val link = credit.urls.single()
            assertEquals("fun.inc", text.toString().substring(text.getSpanStart(link), text.getSpanEnd(link)))
            assertTrue(credit.movementMethod is LinkMovementMethod)
            link.onClick(credit)
            assertEquals(Intent.ACTION_VIEW, opened?.action)
            assertEquals("https://x.com/fundotinc", opened?.dataString)
        }
    }

    @Test fun openingThePackageSurvivesRecreationAndRequiresSignIn() = withSetup(false, false) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val pouch = a.controls().single { it.contentDescription == "포장을 열어 조이를 만나 보세요" }
                assertTrue(pouch.performClick())
            }
            scenario.recreate()
            scenario.awaitText("안녕하세요, 조이예요.")
            val sentence = "휴대폰으로 할 일을 말씀해 주세요. 제가 빠르게 처리할게요."
            scenario.awaitText(sentence)
            scenario.onActivity { a ->
                val text = a.controls().filterIsInstance<TextView>().single { it.text.toString() == sentence }.text as Spanned
                val glow = text.getSpans(0, text.length, CharacterStyle::class.java).single()
                assertEquals(sentence.indexOf("제가 빠르게"), text.getSpanStart(glow))
                assertEquals(sentence.length, text.getSpanEnd(glow))
                a.button("다음").performClick()
                // The sign-in page enters immediately instead of waiting for another GL animation.
                assertTrue(a.button("ChatGPT로 로그인").isShown)
            }
            scenario.awaitText("ChatGPT와 함께해요")
            scenario.awaitText("받아쓰기 중에만 마이크를 사용하며 Google이 음성을 문자로 변환합니다. Joyride는 변환된 명령과 화면을 ChatGPT에 전송합니다.")
            scenario.awaitText("ChatGPT로 로그인")
            scenario.onActivity { a ->
                val signIn = a.controls().filterIsInstance<SetupView>().single()
                assertEquals(1, signIn.descendants().filterIsInstance<Button>().count { it.isShown })
                a.controls().single { it.contentDescription == "뒤로" }.performClick()
                assertTrue(a.button("다음").isShown)
            }
        }
    }

    @Test fun deniedSessionReplacesStartOnHomeAcrossRotation() = withSetup(true, true, true) {
        // Session startup has already sent the activity to the background.
        InstrumentationRegistry.getInstrumentation().runOnMainSync { MainActivity.skydiveDenied() }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun checkHome() = scenario.onActivity { activity ->
                val home = activity.window.decorView.descendants().filterIsInstance<HomeView>().single()
                val texts = home.descendants().filterIsInstance<TextView>().map { it.text.toString() }.toList()
                assertTrue(context.getString(R.string.skydive_access_title) in texts)
                val eligibility = home.descendants().filterIsInstance<TextView>().single {
                    it.text.toString() == context.getString(R.string.skydive_access_detail)
                }
                assertTrue(eligibility.isShown)
                assertTrue(eligibility.movementMethod is LinkMovementMethod)
                assertEquals("https://openai.com/index/meet-skydive/", eligibility.urls.single().url)
                assertTrue(context.getString(R.string.switch_account) in texts)
                assertTrue("디스코드 참여하기" in texts)
                assertFalse("Back to home" in texts)
                assertTrue(home.descendants().none { it is Button && it.text == "시작" && it.parent is View &&
                    (it.parent as View).visibility == View.VISIBLE })
            }
            checkHome()
            scenario.recreate()
            checkHome()
            assertEquals("test-only", account.getString("session", null))
        }
    }

    @Test fun skipPersistsAndStartOffersDictation() = withSetup(true, true) {
        assumeFalse(SkydiveWindows.instance != null)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.awaitText("앱을 대신 조작할 수 있어요")
            scenario.awaitText(context.getString(R.string.enable_controls, context.getString(R.string.controls_name)))
            scenario.onActivity { a ->
                assertTrue(a.controls().none { it is GalaxyGuideView || it is VideoView })
                assertTrue(a.button("앱 접근 허용").isEnabled)
                a.button("나중에 하기").performClick()
            }
            scenario.awaitText("시작")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                assertTrue(setup.getBoolean("finished", false))
                assertEquals(1, a.controls().filterIsInstance<Button>().count())
                assertTrue(a.controls().none { it is EditText })
                val start = a.button("시작")
                assertEquals("명령 한 번 받아쓰기", start.contentDescription)
                assertTrue(start.isLongClickable)
                assertTrue(start.isEnabled)
                assertTrue(start.hasOnClickListeners())
            }
        }
    }

    @Test fun bothShortcutsOpenTheSameMenuBelowMoreOptions() = withSetup(true, true, true) {
        for (longPress in listOf(false, true)) {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { a ->
                    val anchor = a.controls().single { it.contentDescription == "더보기" }
                    if (longPress) assertTrue(a.button("시작").performLongClick())
                    else assertTrue(anchor.performClick())
                }
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                scenario.onActivity { a ->
                    val list = WindowInspector.getGlobalWindowViews().asSequence()
                        .flatMap { it.descendants() }.filterIsInstance<ListView>().single { it.isShown }
                    val labels = (0 until list.count).map { (list.getItemAtPosition(it) as MenuItem).title }
                    assertEquals(listOf("명령 직접 입력", "기본 어시스턴트", "홈 화면에 위젯 추가", "빠른 설정에 추가", "초기 설정 다시 보기",
                        "계정 또는 워크스페이스 전환", "로그아웃"), labels)
                    val anchor = a.controls().single { it.contentDescription == "더보기" }
                    val buttonPosition = IntArray(2).also(anchor::getLocationOnScreen)
                    val menuPosition = IntArray(2).also(list::getLocationOnScreen)
                    val gap = menuPosition[1] - buttonPosition[1] - anchor.height
                    assertTrue("Gap below the options button was $gap px", gap in 0..a.dp(16))
                    val replay = labels.indexOf("초기 설정 다시 보기")
                    assertTrue(list.performItemClick(list.getChildAt(replay), replay, list.getItemIdAtPosition(replay)))
                    assertFalse("The popup should close immediately", list.isAttachedToWindow)
                }
                scenario.onActivity { a -> assertTrue(a.controls().any { it is WelcomeView }) }
            }
        }
    }


    @Test fun googleOwnsMicrophoneAndUsesIntBoundedSegments() {
        val request = dictationIntent()
        val minimum = RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS
        assertEquals(minimum, request.getStringExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION))
        assertEquals(300000, request.getIntExtra(minimum, -1))
        assertFalse(request.hasExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE))
    }

    @Test fun assistantOpensJoyrideWithDictationPermissionDeclared() {
        val query = Intent(Intent.ACTION_ASSIST).setPackage(context.packageName)
        val activity = context.packageManager.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY)
            .single().activityInfo
        assertEquals(MainActivity::class.java.name, activity.name)
        assertTrue(activity.exported)
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains(android.Manifest.permission.RECORD_AUDIO))
    }

    @Test fun quickSettingsTileIsDiscoverableAndSystemProtected() {
        val query = Intent(TileService.ACTION_QS_TILE).setPackage(context.packageName)
        val service = context.packageManager.queryIntentServices(query, PackageManager.GET_META_DATA).single().serviceInfo
        assertTrue(service.metaData.getBoolean(TileService.META_DATA_TOGGLEABLE_TILE))
        assertEquals(StartTile::class.java.name, service.name)
        assertTrue(service.exported)
        assertEquals(android.Manifest.permission.BIND_QUICK_SETTINGS_TILE, service.permission)
        val start = StartWidget.startIntent(context)
        assertTrue(start.isActivity)
        assertTrue(start.isImmutable)
    }

    @Test fun liveWidgetIsInvisibleAndInertUntilJoyReturns() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val idle = StartWidget.views(context, live = false)
            val live = StartWidget.views(context, live = true)
            val widget = idle.apply(context, FrameLayout(context))
            fun checkIdle() {
                assertEquals(View.VISIBLE, widget.visibility)
                assertEquals("Joyride 시작", widget.contentDescription)
                assertTrue(widget.hasOnClickListeners())
            }
            checkIdle()
            live.reapply(context, widget)
            assertEquals(View.INVISIBLE, widget.visibility)
            assertNull(widget.contentDescription)
            assertFalse(widget.hasOnClickListeners())
            assertFalse(widget.performClick())
            idle.reapply(context, widget)
            checkIdle()
        }
    }

    @Test fun widgetRequestsOneCellAndUsesTheSameAccessGate() = withSetup(true, true, true) {
        assumeFalse(SkydiveWindows.instance != null)
        val provider = AppWidgetManager.getInstance(context).installedProviders
            .single { it.provider.packageName == context.packageName }
        assertEquals(context.getString(R.string.app_name), context.applicationInfo.loadLabel(context.packageManager).toString())
        assertEquals("Joyride 시작", provider.loadLabel(context.packageManager))
        assertEquals("명령 한 번 받아쓰기", provider.loadDescription(context).toString())
        assertEquals(1, provider.targetCellWidth)
        assertEquals(1, provider.targetCellHeight)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                val widget = StartWidget.views(a, live = true).apply(a, FrameLayout(a))
                assertFalse(widget.performClick())
                StartWidget.views(a).reapply(a, widget)
                assertTrue(widget.performClick())
            }
            scenario.awaitText("앱 접근 허용")
            scenario.onActivity { it.button("나중에 하기").performClick() }
            scenario.recreate()
            scenario.onActivity { assertTrue(it.button("시작").isEnabled) }
        }
    }
}
