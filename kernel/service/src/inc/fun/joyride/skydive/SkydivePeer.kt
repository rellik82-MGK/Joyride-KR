package inc.`fun`.joyride.skydive

import android.content.*
import android.media.projection.MediaProjection
import android.os.*
import android.util.Log
import inc.`fun`.joyride.ChatLogin
import inc.`fun`.joyride.R
import kotlinx.coroutines.*
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.PeerConnection.*
import org.webrtc.RtpTransceiver.RtpTransceiverDirection.*
import java.nio.ByteBuffer
import java.util.concurrent.Executors

internal open class PeerEvents : Observer {
    val gathered = CompletableDeferred<Unit>()
    override fun onIceGatheringChange(state: IceGatheringState) {
        if (state == IceGatheringState.COMPLETE) gathered.complete(Unit)
    }
    override fun onIceConnectionChange(state: IceConnectionState) {}
    override fun onIceConnectionReceivingChange(value: Boolean) {}
    override fun onIceCandidate(candidate: IceCandidate) {}
    override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
    override fun onSignalingChange(state: SignalingState) {}
    override fun onAddStream(stream: MediaStream) {}
    override fun onRemoveStream(stream: MediaStream) {}
    override fun onDataChannel(channel: DataChannel) {}
    override fun onRenegotiationNeeded() {}
}

internal class Description : SdpObserver {
    private val result = CompletableDeferred<SessionDescription?>()
    override fun onCreateSuccess(value: SessionDescription) { result.complete(value) }
    override fun onSetSuccess() { result.complete(null) }
    override fun onCreateFailure(message: String) { result.completeExceptionally(IllegalStateException()) }
    override fun onSetFailure(message: String) = onCreateFailure(message)
    suspend fun await() = withTimeout(10_000) { result.await() }
}

internal class SkydivePeer(private val owner: SkydiveForeground, private val task: String,
    private val permission: Intent, private var size: Pair<Int, Int>) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Skydive-WebRTC") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(worker + SupervisorJob())
    private val login = ChatLogin(owner)
    init { require(task.isNotBlank()) }
    private val ink = true
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var video: VideoSource? = null
    private var track: VideoTrack? = null
    private var texture: SurfaceTextureHelper? = null
    private var capture: ScreenCapturerAndroid? = null
    @Volatile private var channel: DataChannel? = null
    @Volatile private var exchange: SkydiveSignaling? = null
    @Volatile private var closed = false
    @Volatile private var live = false
    private val calls = SkydiveCalls(owner, ::send, ::activate, { outcome ->
        when (outcome) {
            SkydiveCalls.Outcome.FINISHED -> finish(null)
            SkydiveCalls.Outcome.FAILED -> finish(owner.getString(R.string.declined))
            SkydiveCalls.Outcome.ACCESS_DENIED -> finish(owner.getString(R.string.denied), denied = true)
            SkydiveCalls.Outcome.LIMITED -> finish(owner.getString(R.string.usage_limit))
        }
    }, owner::dispatch)
    private fun finish(reason: String?, denied: Boolean = false) {
        main.post { if (!closed) owner.end(reason, accessDenied = denied) }
    }
    private fun send(text: String) {
        if (closed) return
        scope.launch {
            if (!closed && channel?.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray()), false)) != true)
                finish(owner.getString(R.string.lost))
        }
    }

    fun interrupt() = calls.post("interrupt")
    fun followUp(text: String) = calls.post("followUp", text)

    private val events = object : PeerEvents() {
        override fun onConnectionChange(state: PeerConnectionState) {
            if (state == PeerConnectionState.FAILED || state == PeerConnectionState.DISCONNECTED ||
                state == PeerConnectionState.CLOSED) finish(owner.getString(R.string.lost))
        }
    }
    private val listener = object : DataChannel.Observer {
        override fun onBufferedAmountChange(previous: Long) {}
        override fun onStateChange() {
            scope.launch { if (!closed && channel?.state() == DataChannel.State.CLOSED) finish(owner.getString(R.string.channel_closed)) }
        }
        override fun onMessage(buffer: DataChannel.Buffer) {
            if (buffer.binary || buffer.data.remaining() > 65536) return finish(owner.getString(R.string.bad_message))
            val data = Charsets.UTF_8.decode(buffer.data).toString()
            calls.post("event", data)
        }
    }

    fun start() {
        scope.launch {
            var stage = "WebRTC"
            try {
                initialize(owner)
                val context = EglBase.create().also { egl = it }.eglBaseContext
                val encoder = SkydiveVideo(context, { owner.generation }, { epoch, stamp, w, h ->
                    if (live && !closed) main.post {
                        if (!closed && owner.frame(epoch, stamp, w, h)) {
                            calls.post("frame", JSONObject()
                                .put("input_window", epoch).put("frame_id", stamp).put("input_video_capture_ntp_ms", stamp)
                                .put("width", w).put("height", h))
                            owner.framePosted(epoch)
                        }
                    }
                }, { finish(owner.getString(R.string.encode_failed)) })
                stage = "H.264"
                check(encoder.supportedCodecs.isNotEmpty())
                val builder = PeerConnectionFactory.builder().setVideoEncoderFactory(encoder)
                    .setVideoDecoderFactory(HardwareVideoDecoderFactory(context))
                val f = builder.createPeerConnectionFactory()
                factory = f
                val peer = checkNotNull(f.createPeerConnection(RTCConfiguration(emptyList()).apply {
                    sdpSemantics = SdpSemantics.UNIFIED_PLAN
                    bundlePolicy = BundlePolicy.MAXBUNDLE
                    tcpCandidatePolicy = TcpCandidatePolicy.DISABLED
                }, events))
                pc = peer
                peer.setAudioPlayout(false)
                peer.setAudioRecording(false)
                // Preserve the typed WebRTC offer without attaching a microphone track.
                peer.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                    RtpTransceiver.RtpTransceiverInit(SEND_ONLY))
                val source = f.createVideoSource(true).also { video = it }
                source.adaptOutputFormat(size.first, size.second, SkydiveVideo.MAX_FPS)
                track = f.createVideoTrack("screen", source)
                val sender = peer.addTransceiver(track, RtpTransceiver.RtpTransceiverInit(SEND_ONLY)).sender
                SkydiveVideo.configure(sender)
                channel = peer.createDataChannel("", DataChannel.Init().apply { negotiated = true; id = 0 })
                channel!!.registerObserver(listener)
                stage = owner.getString(R.string.offer_stage)
                val offer = Description().also { peer.createOffer(it, MediaConstraints()) }.await()!!
                Description().also { peer.setLocalDescription(it, offer) }.await()
                withTimeout(5000) { events.gathered.await() }
                val sdp = peer.localDescription.description
                check(sdp.contains("H264/"))
                if (closed) return@launch
                stage = owner.getString(R.string.signal_stage)
                val answer = withContext(Dispatchers.IO) {
                    var refresh = false
                    val signal = SkydiveSignaling({ login.access(refresh) }, SystemClock::elapsedRealtime,
                        owner.handshake, Dispatchers.IO.asExecutor()).also { exchange = it }
                    if (closed) error("Stopped")
                    try { signal.answer(sdp, ink) }
                    catch (e: SkydiveSignaling.Status) {
                        if (e.code != 401 || closed) throw e
                        refresh = true
                        signal.answer(sdp, ink)
                    }
                }
                if (closed) return@launch
                stage = owner.getString(R.string.answer_stage)
                calls.post("start", JSONObject().put("id", answer.id()).put("task", task).put("ink", ink))
                Description().also { peer.setRemoteDescription(it,
                    SessionDescription(SessionDescription.Type.ANSWER, answer.sdp())) }.await()
            } catch (e: SkydiveSignaling.Status) {
                if (e.usageLimited()) finish(owner.getString(R.string.usage_limit))
                else finish(owner.getString(R.string.http_error, e.code).trimEnd(), e.accessDenied())
            } catch (e: Exception) {
                Log.w("Joyride", "$stage failed: " + e.javaClass.simpleName)
                finish(owner.getString(R.string.stage_failed, stage))
            }
        }
    }

    // Serialize with activation and shutdown. Resize the existing projection
    // rather than consuming the single-use screen sharing grant again.
    fun resize(next: Pair<Int, Int>) {
        scope.launch {
            if (closed || next == size) return@launch
            size = next
            try {
                video?.adaptOutputFormat(next.first, next.second, SkydiveVideo.MAX_FPS)
                capture?.changeCaptureFormat(next.first, next.second, SkydiveVideo.MAX_FPS)
            } catch (_: Exception) { finish(owner.getString(R.string.resize_failed)) }
        }
    }

    // Called on the capture thread while the WebRTC frame is still valid.
    // Keep only a small luma grid; never retain the texture or write it to disk.
    private var nextSample = 0L
    private fun sampleScreen(frame: VideoFrame, epoch: Long) {
        val at = SystemClock.uptimeMillis()
        if (at < nextSample) return
        nextSample = at + 180
        try {
            val buffer = frame.buffer
            val width = ScrollWatch.WIDTH
            val height = ScrollWatch.HEIGHT
            val small = buffer.cropAndScale(0, 0, buffer.width, buffer.height, width, height)
            val yuv = try { small.toI420() } finally { small.release() } ?: return
            val samples = ByteArray(width * height)
            try {
                val y = yuv.dataY.duplicate()
                for (row in 0 until height) {
                    y.position(row * yuv.strideY)
                    y.get(samples, row * width, width)
                }
            } finally { yuv.release() }
            main.post { if (!closed) owner.scrollSample(epoch, at, samples) }
        } catch (_: RuntimeException) {
            nextSample = at + 2000
            Log.w("JoyrideInput", "Scroll comparison unavailable")
        }
    }

    private fun activate() {
        if (closed) return
        scope.launch {
            try {
                if (closed) return@launch
                val capturer = ScreenCapturerAndroid(permission, object : MediaProjection.Callback() {
                    override fun onStop() = finish(null)
                    override fun onCapturedContentResize(width: Int, height: Int) {
                        main.post { if (!closed) owner.observe() }
                    }
                })
                val helper = SurfaceTextureHelper.create("Skydive-screen", egl!!.eglBaseContext)
                texture = helper
                val sink = video!!.capturerObserver
                capturer.initialize(helper, owner, object : CapturerObserver by sink {
                    override fun onFrameCaptured(frame: VideoFrame) {
                        val epoch = owner.generation
                        if (live && !closed && epoch >= 0) {
                            sink.onFrameCaptured(frame)
                            sampleScreen(frame, epoch)
                        }
                    }
                })
                capture = capturer
                live = true
                capturer.startCapture(size.first, size.second, SkydiveVideo.MAX_FPS)
                main.post { if (!closed) owner.connected() }
            } catch (_: Exception) { finish(owner.getString(R.string.capture_failed)) }
        }
    }

    override fun close() {
        closed = true
        live = false
        exchange?.close()
        calls.close()
        scope.launch {
            pc?.setAudioRecording(false)
            runCatching { capture?.stopCapture() }
            capture?.dispose()
            channel?.unregisterObserver()
            channel?.dispose()
            channel = null
            pc?.dispose()
            track?.dispose()
            video?.dispose()
            texture?.dispose()
            factory?.dispose()
            egl?.release()
            worker.close()
        }
    }

    companion object {
        private var initialized = false
        @Synchronized private fun initialize(context: Context) {
            if (initialized) return
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false).createInitializationOptions())
            initialized = true
        }
    }
}
