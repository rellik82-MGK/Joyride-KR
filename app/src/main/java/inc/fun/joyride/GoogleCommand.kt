package inc.`fun`.joyride

import android.content.*
import android.os.*
import android.speech.*

internal fun dictationIntent(context: Context) =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, context.getString(R.string.dictation_locale))
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        // Google's segmented mode expects an Int and the name of that extra.
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 300_000)
        .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,
            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)

internal class GoogleCommand(
    private val context: Context,
    compact: Boolean,
    private val progress: (Int) -> Unit,
    private val result: (String?, Int) -> Unit
) : RecognitionListener {
    private val handler = Handler(Looper.getMainLooper())
    private val timer = SpeechTimer(compact)
    private var engine: SpeechRecognizer? = null
    private var closed = false
    private var stopping = false
    private var last = -1
    private fun now() = SystemClock.elapsedRealtime()

    fun start() {
        try {
            val service = ComponentName("com.google.android.tts",
                "com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService")
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context, service)
            engine = recognizer
            recognizer.setRecognitionListener(this)
            recognizer.startListening(dictationIntent(context))
            handler.postDelayed({ fail(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }, 60000)
            handler.postDelayed({ if (last < 0) fail(SpeechRecognizer.ERROR_CLIENT) }, 8000)
            handler.post(tick)
        } catch (_: RuntimeException) { fail(SpeechRecognizer.ERROR_CLIENT) }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (closed || stopping) return
            val remaining = timer.ticks(now())
            if (remaining == 0) {
                if (!timer.pending && !timer.tentative) return complete()
                // The last word can still be in flight. Wait for a final callback.
                android.util.Log.d("JoyrideSpeech", "Finalizing pending=${timer.pending} tentative=${timer.tentative}")
                stopping = true
                handler.postDelayed({ fail(SpeechRecognizer.ERROR_NO_MATCH) }, 2500)
                try { engine?.stopListening() }
                catch (_: RuntimeException) { fail(SpeechRecognizer.ERROR_CLIENT) }
                return
            }
            if (remaining != null && remaining != last) {
                last = remaining
                progress(remaining)
            }
            handler.postDelayed(this, 50)
        }
    }

    fun cancel() {
        if (closed) return
        closed = true
        handler.removeCallbacksAndMessages(null)
        engine?.cancel()
        engine?.destroy()
        engine = null
    }

    private fun fail(code: Int) {
        if (closed) return
        android.util.Log.w("JoyrideSpeech", "recognition failed code=$code stopping=$stopping")
        cancel()
        result(null, code)
    }

    private fun complete() {
        if (closed) return
        val text = timer.command(now()) ?: return fail(SpeechRecognizer.ERROR_NO_MATCH)
        android.util.Log.d("JoyrideSpeech", "Final command ready")
        cancel()
        result(text, 0)
    }

    private fun top(data: Bundle?) =
        dictatedCommand(data?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))

    override fun onReadyForSpeech(params: Bundle?) = timer.ready(now())
    override fun onBeginningOfSpeech() {
        if (!closed && !stopping) timer.sound()
    }
    override fun onEndOfSpeech() = timer.end(now())
    override fun onPartialResults(partialResults: Bundle?) {
        if (!closed && !stopping) top(partialResults)?.let { timer.partial(it, now()) }
    }
    override fun onSegmentResults(segmentResults: Bundle) {
        if (closed) return
        val text = top(segmentResults)
        if (stopping) {
            timer.flush(text)
            complete()
        } else if (text != null) {
            timer.segment(text, now())
        } else if (!timer.emptySegment(now())) {
            fail(SpeechRecognizer.ERROR_NO_MATCH)
        } else {
            android.util.Log.d("JoyrideSpeech", "Ignored empty segment; retaining original deadline")
        }
    }
    override fun onResults(results: Bundle) {
        if (closed) return
        if (stopping) timer.flush(top(results))
        else if (timer.pending || timer.tentative) top(results)?.let { timer.segment(it, now()) }
        complete()
    }
    override fun onEndOfSegmentedSession() {
        if (stopping) timer.flush(null)
        complete()
    }
    override fun onError(error: Int) = fail(error)
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
