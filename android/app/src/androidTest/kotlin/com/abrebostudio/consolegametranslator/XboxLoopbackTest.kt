package com.abrebostudio.consolegametranslator

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.abrebostudio.consolegametranslator.xbox.*
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.FlutterException
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.StandardMethodCodec
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.nio.ByteBuffer
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The whole Xbox path without an Xbox: a fake Xbox service and, in the same process, a real WebRTC "console" that
 * answers the offer and sends video. What the user's phone does is the app's own code, from the token to the picture the
 * OCR reads. It cannot show how a real Xbox or Microsoft behaves.
 */
@RunWith(AndroidJUnit4::class)
class XboxLoopbackTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val console = FakeXbox()
    private val states = CopyOnWriteArrayList<XboxSessionState>()
    private var openSession: String? = null
    private var session: XboxStreamSession? = null

    @After
    fun close() {
        session?.dispose()
        console.close()
    }

    private fun start(output: BackgroundVideoFrameReader): XboxStreamSession {
        val token = XboxUserToken(JSONObject().put("access_token", "a").put("refresh_token", "r")
            .put("expires_on", Instant.ofEpochMilli(System.currentTimeMillis() + 3_600_000).toString()))
        return XboxStreamSession(context, XboxAuth(console, userToken = token),
            XboxOpenSession(load = { openSession }, save = { openSession = it }),
            XboxConsole("FAKE", "Xbox", "XboxSeriesX", true), output.surface,
            onState = { states += it; Log.i("XboxLoopback", "durum $it") }, playAudio = false, http = console)
            .also { session = it; it.start() }
    }

    @Test
    fun thePictureReachesTheOcrAndTheSessionIsClosed() {
        BackgroundVideoFrameReader().use { output ->
            val running = start(output)
            waitUntil(30_000, "görüntü") { XboxSessionState.Streaming in states }
            assertPicture(output)
            assertTrue("kodek ${console.codec}", console.codec.orEmpty().contains("H264", ignoreCase = true))
            // Without these the Xbox closes the stream after ~40 seconds.
            waitUntil(5_000, "kare onayı") { console.frameAcks.get() > 5 }
            assertTrue("el sıkışma: ${console.messages}", console.messages.any { "Handshake" in it })
            assertEquals("fake1", openSession)
            running.dispose()
            waitUntil(10_000, "kapatma") { "DELETE fake1" in console.calls && openSession == null }
            assertTrue(states.none { it is XboxSessionState.Problem })
        }
    }

    @Test
    fun aDroppedStreamComesBackByItself() {
        BackgroundVideoFrameReader().use { output ->
            start(output)
            waitUntil(30_000, "görüntü") { XboxSessionState.Streaming in states }
            states.clear()
            console.dropStream()
            waitUntil(40_000, "yeniden görüntü") { XboxSessionState.Streaming in states }
            val problem = states.first { it is XboxSessionState.Problem } as XboxSessionState.Problem
            assertNull("kendisi yeniden denemeli: $problem", problem.stop)
            assertPicture(output)
        }
    }

    /** The phone itself goes offline and comes back; nobody is asked anything and the Xbox is not blamed. */
    @Test
    fun thePhonesOwnWifiGoesAwayAndComesBack() {
        val plays = { console.calls.count { it.startsWith("POST play") } }
        BackgroundVideoFrameReader().use { output ->
            start(output)
            waitUntil(30_000, "görüntü") { XboxSessionState.Streaming in states }
            try {
                airplaneMode(true)
                waitUntil(20_000, "ağ yok") { DeviceNetwork.homeAddresses().isEmpty() }
                console.dropStream()
                waitUntil(30_000, "telefonun ağı") { states.any { it is XboxSessionState.Problem && it.kind == XboxError.DEVICE_NETWORK } }
                // Longer than both of the Xbox's own retries (5 and 15 seconds): nothing is tried without a network.
                SystemClock.sleep(25_000)
                assertEquals(1, plays())
                assertTrue("$states", states.none { it is XboxSessionState.Problem && it.stop != null })
                states.clear()
            } finally {
                airplaneMode(false)
            }
            waitUntil(60_000, "yeniden görüntü") { XboxSessionState.Streaming in states }
            assertEquals(2, plays())
            assertPicture(output)
        }
    }

    private fun airplaneMode(on: Boolean) = InstrumentationRegistry.getInstrumentation().uiAutomation
        .executeShellCommand("cmd connectivity airplane-mode ${if (on) "enable" else "disable"}").close()

    @Test
    fun aBusyXboxIsToldOnceAndTheSessionEnds() {
        console.refuse = 409 to """{"code":"ConsoleInUse","message":"InUse"}"""
        BackgroundVideoFrameReader().use { output ->
            start(output)
            waitUntil(40_000, "son durum") { states.any { it is XboxSessionState.Problem && it.stop != null } }
            assertEquals(XboxSessionMachine.StopKind.BUSY, (states.last() as XboxSessionState.Problem).stop)
        }
    }

    @Test
    fun aConsoleWithoutPictureStopsWithAdvice() {
        console.sendPicture = false
        BackgroundVideoFrameReader().use { output ->
            start(output)
            waitUntil(100_000, "son durum") { states.any { it is XboxSessionState.Problem && it.stop != null } }
            assertEquals(XboxSessionMachine.StopKind.NO_PICTURE, (states.last() as XboxSessionState.Problem).stop)
        }
    }

    @Test
    fun stoppingWhileConnectingLetsTheSurfaceGoAtOnce() {
        console.stayProvisioning = true
        BackgroundVideoFrameReader().use { output ->
            val running = start(output)
            waitUntil(10_000, "play") { console.calls.any { it.startsWith("GET state") } }
            val before = SystemClock.elapsedRealtime()
            running.dispose()
            assertTrue(SystemClock.elapsedRealtime() - before < 2_500)
        }
        waitUntil(10_000, "kapatma") { "DELETE fake1" in console.calls }
        assertFalse(XboxSessionState.Streaming in states)
    }

    /**
     * The whole way of the user, through the channel the app's screens use: code, console, translation, stop, sign-out;
     * with the real encrypted store and the free trial's claims. "state" is not asked: it reads the live remote switch.
     */
    @Test
    fun fromTheSignInToTheSignOut() {
        val store = XboxStore(context)
        fun forget() {
            store.saveUserToken(null)
            context.getSharedPreferences("xbox_remote_play", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        }
        forget()
        try {
            val app = Channel()
            val xbox = onMain { XboxRemotePlay(context, console).also { it.configure(app) } }
            assertFalse("PS5 is the default", xbox.selected)
            val ps5 = TrialClaims.collect(context)
            assertNull(ps5.psn)
            assertEquals(XboxError.SIGN_IN_REQUIRED, onMain { xbox.missing() })
            assertEquals(null, app.call("select", mapOf("xbox" to true)))
            assertEquals("ABCD1234", (app.call("signIn") as Map<*, *>)["code"])
            waitUntil(15_000, "giriş") { app.sent.any { it.method == "signInFinished" } }
            assertNull(app.sent.last { it.method == "signInFinished" }.argument<String>("error"))
            assertEquals(XboxError.CONSOLE_UNAVAILABLE, onMain { xbox.missing() })
            assertFalse("no trial without the Xbox account", TrialClaims.collect(context).canStart)

            val listed = (app.call("consoles") as List<*>).map { it as Map<*, *> }
            assertEquals(listOf("FAKE"), listed.map { it["id"] })
            app.call("chooseConsole", listed.single().mapKeys { it.key.toString() })
            assertNull(onMain { xbox.missing() })

            val claims = TrialClaims.collect(context)
            assertTrue(claims.canStart)
            assertEquals("the same phone on both consoles", ps5.device, claims.device)
            assertEquals(TrialClaims.forXbox("1", "FAKE", ps5.device), claims)

            // The app is closed and opened again: nothing has to be done twice.
            assertNull(onMain { XboxRemotePlay(context, console).missing() })
            assertFalse("not readable in the file", String(java.io.File(context.noBackupFilesDir, "xbox_sign_in").readBytes()).contains("refresh"))

            val heard = CopyOnWriteArrayList<String>()
            BackgroundVideoFrameReader().use { output ->
                onMain {
                    xbox.start(output.surface, object : XboxRemotePlay.Listener {
                        override fun onConnecting() { heard += "connecting" }
                        override fun onStreaming() { heard += "streaming" }
                        override fun onProblem(problem: String, code: String?, reconnecting: Boolean) { heard += problem }
                    })
                }
                waitUntil(30_000, "görüntü") { "streaming" in heard }
                assertPicture(output)
                for (method in listOf("select", "signOut")) assertEquals("SESSION_BUSY", app.call(method, mapOf("xbox" to false)))
                assertTrue(xbox.selected)
                app.call("setPlayAudio", mapOf("on" to false))
                assertFalse(store.playAudio)
                xbox.stop()
                assertFalse(xbox.running)
            }
            waitUntil(10_000, "kapatma") { "DELETE fake1" in console.calls && store.openSession == null }
            assertEquals(listOf("connecting", "streaming"), heard.distinct())

            // Back to the PS5: its claims again, and the Xbox stays set up.
            app.call("select", mapOf("xbox" to false))
            assertEquals(ps5, TrialClaims.collect(context))
            assertNull(onMain { xbox.missing() })
            app.call("signOut")
            assertEquals(XboxError.SIGN_IN_REQUIRED, onMain { xbox.missing() })
            assertNull(store.userToken())
            assertNull(store.console)
            assertNull(store.xuid)
        } finally {
            forget()
        }
    }

    private fun <T> onMain(work: () -> T): T {
        val result = AtomicReference<Result<T>>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result.set(runCatching(work)) }
        return result.get().getOrThrow()
    }

    /** The Flutter side of the "xbox" channel. */
    private inner class Channel : BinaryMessenger {
        private var handler: BinaryMessenger.BinaryMessageHandler? = null
        val sent = CopyOnWriteArrayList<MethodCall>()

        override fun setMessageHandler(channel: String, handler: BinaryMessenger.BinaryMessageHandler?) { this.handler = handler }
        override fun send(channel: String, message: ByteBuffer?) = send(channel, message, null)
        override fun send(channel: String, message: ByteBuffer?, callback: BinaryMessenger.BinaryReply?) {
            message?.let { it.rewind(); sent += StandardMethodCodec.INSTANCE.decodeMethodCall(it) }
            callback?.reply(null)
        }

        /** The answer, or the error's code. */
        fun call(method: String, arguments: Any? = null): Any? {
            val answer = AtomicReference<Any?>()
            val done = CountDownLatch(1)
            onMain {
                val message = StandardMethodCodec.INSTANCE.encodeMethodCall(MethodCall(method, arguments)).apply { rewind() }
                handler!!.onMessage(message) { reply ->
                    reply!!.rewind()
                    answer.set(runCatching { StandardMethodCodec.INSTANCE.decodeEnvelope(reply) }
                        .getOrElse { (it as FlutterException).code })
                    done.countDown()
                }
            }
            assertTrue("$method yanıtsız", done.await(15, TimeUnit.SECONDS))
            return answer.get()
        }
    }

    private fun waitUntil(timeoutMs: Long, what: String, done: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (!done()) {
            if (SystemClock.elapsedRealtime() > end) fail("$what gelmedi; durumlar $states; istekler ${console.calls.distinct()}\n${SessionLog.text(4000)}")
            SystemClock.sleep(50)
        }
    }

    /** Red above, blue below, upright and full size, as the OCR gets it. */
    private fun assertPicture(output: BackgroundVideoFrameReader) {
        var last = ""
        repeat(60) {
            val frame: Bitmap? = output.captureLatestBitmap()
            if (frame != null) {
                val top = frame.getPixel(frame.width / 2, frame.height / 5)
                val bottom = frame.getPixel(frame.width / 2, frame.height * 4 / 5)
                last = "${frame.width}x${frame.height} üst ${Integer.toHexString(top)} alt ${Integer.toHexString(bottom)}"
                val ok = frame.width == 1280 && frame.height == 720 && Color.red(top) > 170 && Color.blue(top) < 90 &&
                    Color.blue(bottom) > 170 && Color.red(bottom) < 90
                frame.recycle()
                if (ok) return
            }
            SystemClock.sleep(100)
        }
        fail("OCR görüntüsü yanlış: $last")
    }

    /** Microsoft, the Xbox service and the console, as far as the app talks to them. */
    private inner class FakeXbox : XboxHttp {
        val calls = CopyOnWriteArrayList<String>()
        val messages = CopyOnWriteArrayList<String>()
        val frameAcks = AtomicInteger()
        @Volatile var refuse: Pair<Int, String>? = null
        @Volatile var sendPicture = true
        @Volatile var stayProvisioning = false
        @Volatile var codec: String? = null
        private val sessions = AtomicInteger()
        private val signInAsked = AtomicInteger()
        @Volatile private var connected = false
        private val answer = AtomicReference<String?>()
        private val candidates = CopyOnWriteArrayList<IceCandidate>()
        private var factory: PeerConnectionFactory? = null
        private var peer: PeerConnection? = null
        private val frames = Executors.newSingleThreadScheduledExecutor()

        override fun request(method: String, url: String, headers: Map<String, String>, body: String?): XboxHttpResponse {
            val ok = { json: JSONObject -> XboxHttpResponse(200, json.toString()) }
            val later = Instant.ofEpochMilli(System.currentTimeMillis() + 3_600_000).toString()
            return when {
                url.endsWith("/devicecode") -> ok(JSONObject().put("user_code", "ABCD1234").put("device_code", "d")
                    .put("verification_uri", "https://www.microsoft.com/link").put("expires_in", 900).put("interval", 1))
                url.endsWith("/v2.0/token") -> if (signInAsked.incrementAndGet() == 1) XboxHttpResponse(400, """{"error":"authorization_pending"}""")
                    else ok(JSONObject().put("access_token", "a").put("refresh_token", "refresh").put("expires_in", 3600))
                "/lists/devices" in url -> ok(JSONObject().put("result", JSONArray().put(JSONObject().put("id", "FAKE").put("name", "Salon")
                    .put("consoleType", "XboxSeriesX").put("consoleStreamingEnabled", true).put("remoteManagementEnabled", true))))
                "user.auth.xboxlive.com" in url || "xsts.auth.xboxlive.com" in url -> ok(JSONObject().put("Token", "t").put("NotAfter", later)
                    .put("DisplayClaims", JSONObject().put("xui", JSONArray().put(JSONObject().put("uhs", "u").put("xid", "1")))))
                "/v2/login/user" in url -> ok(JSONObject().put("gsToken", "g").put("durationInSeconds", 3600).put("offeringSettings",
                    JSONObject().put("regions", JSONArray().put(JSONObject().put("isDefault", true).put("baseUri", "https://fake.invalid")))))
                "login.live.com" in url -> ok(JSONObject().put("access_token", "transfer"))
                url.endsWith("/play") -> {
                    refuse?.let { calls += "POST play"; return XboxHttpResponse(it.first, it.second) }
                    connected = false
                    answer.set(null)
                    candidates.clear()
                    val id = "fake${sessions.incrementAndGet()}"
                    calls += "POST play $id"
                    ok(JSONObject().put("sessionPath", "v5/sessions/home/$id"))
                }
                url.endsWith("/state") -> {
                    calls += "GET state"
                    ok(JSONObject().put("state", if (stayProvisioning) "Provisioning" else if (connected) "Provisioned" else "ReadyToConnect"))
                }
                url.endsWith("/connect") -> { connected = true; ok(JSONObject()) }
                url.endsWith("/sdp") && method == "POST" -> { accept(JSONObject(body!!).getString("sdp")); ok(JSONObject()) }
                url.endsWith("/sdp") -> answer.get()?.let {
                    ok(JSONObject().put("exchangeResponse", JSONObject().put("messageType", "answer").put("sdp", it).toString()))
                } ?: XboxHttpResponse(204, "")
                url.endsWith("/ice") && method == "POST" -> {
                    val remote = JSONObject(body!!).getJSONArray("candidate")
                    for (i in 0 until remote.length()) remote.getJSONObject(i).let { candidate ->
                        peer?.addIceCandidate(IceCandidate(candidate.optString("sdpMid"), candidate.optInt("sdpMLineIndex"),
                            candidate.getString("candidate").removePrefix("a=")))
                    }
                    ok(JSONObject())
                }
                url.endsWith("/ice") -> if (candidates.isEmpty()) XboxHttpResponse(204, "") else ok(JSONObject().put("exchangeResponse",
                    JSONArray().apply { candidates.forEach { put(JSONObject().put("candidate", "a=${it.sdp}").put("sdpMid", it.sdpMid)
                        .put("sdpMLineIndex", it.sdpMLineIndex)) } }.toString()))
                url.endsWith("/keepalive") -> { calls += "keepalive"; ok(JSONObject()) }
                method == "DELETE" -> { calls += "DELETE ${url.substringAfterLast('/')}"; XboxHttpResponse(202, "") }
                else -> { calls += "? $method $url"; XboxHttpResponse(404, "") }
            }
        }

        private fun accept(offer: String) {
            closePeer()
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions())
            val made = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(AvcEncoderFactory)
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(null)).createPeerConnectionFactory().also { factory = it }
            val config = PeerConnection.RTCConfiguration(emptyList()).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
            val connection = made.createPeerConnection(config, object : PeerConnection.Observer {
                override fun onIceCandidate(candidate: IceCandidate) { candidates += candidate }
                override fun onDataChannel(channel: DataChannel) {
                    val name = channel.label()
                    channel.registerObserver(object : DataChannel.Observer {
                        override fun onBufferedAmountChange(previous: Long) {}
                        override fun onStateChange() {}
                        override fun onMessage(buffer: DataChannel.Buffer) {
                            val bytes = ByteArray(buffer.data.remaining()).also(buffer.data::get)
                            if (buffer.binary && name == "input") {
                                if (bytes.isNotEmpty() && bytes[0].toInt() == 1) frameAcks.incrementAndGet()
                                return
                            }
                            val text = String(bytes)
                            messages += "$name: $text"
                            if ("\"Handshake\"" in text) channel.send(DataChannel.Buffer(java.nio.ByteBuffer.wrap(
                                """{"type":"HandshakeAck","version":"messageV1","id":"x","cv":""}""".toByteArray()), false))
                        }
                    })
                }
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidatesRemoved(removed: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onRenegotiationNeeded() {}
            })!!.also { peer = it }
            sdp { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
            val source = made.createVideoSource(false)
            connection.addTrack(made.createVideoTrack("oyun", source))
            val created = AtomicReference<SessionDescription>()
            sdp(created) { connection.createAnswer(it, MediaConstraints()) }
            sdp { connection.setLocalDescription(it, created.get()) }
            codec = XboxSdp.negotiated(created.get().description)
            Log.i("XboxLoopback", "konsol yanıtı $codec")
            answer.set(created.get().description)
            if (sendPicture) {
                source.capturerObserver.onCapturerStarted(true)
                frames.scheduleWithFixedDelay({
                    if (peer === connection) runCatching {
                        val frame = VideoFrame(picture(), 0, System.nanoTime())
                        source.capturerObserver.onFrameCaptured(frame)
                        frame.release()
                    }
                }, 0, 33, TimeUnit.MILLISECONDS)
            }
        }

        private fun picture(): JavaI420Buffer {
            val buffer = JavaI420Buffer.allocate(1920, 1080)
            fun fill(plane: java.nio.ByteBuffer, stride: Int, rows: Int, above: Int, below: Int) {
                val row = ByteArray(stride)
                for (y in 0 until rows) {
                    row.fill((if (y < rows / 2) above else below).toByte())
                    plane.position(y * stride)
                    plane.put(row, 0, minOf(stride, plane.remaining()))
                }
            }
            fill(buffer.dataY, buffer.strideY, 1080, 81, 41)
            fill(buffer.dataU, buffer.strideU, 540, 90, 240)
            fill(buffer.dataV, buffer.strideV, 540, 240, 110)
            return buffer
        }

        private fun sdp(created: AtomicReference<SessionDescription>? = null, run: (SdpObserver) -> Unit) {
            val done = CountDownLatch(1)
            val error = AtomicReference<String?>()
            run(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) { created?.set(description); done.countDown() }
                override fun onSetSuccess() = done.countDown()
                override fun onCreateFailure(message: String?) { error.set(message); done.countDown() }
                override fun onSetFailure(message: String?) { error.set(message); done.countDown() }
            })
            check(done.await(10, TimeUnit.SECONDS) && error.get() == null) { "sahte konsol SDP: ${error.get()}" }
        }

        fun dropStream() = closePeer()

        private fun closePeer() {
            val old = peer
            peer = null
            old?.close()
        }

        fun close() {
            closePeer()
            frames.shutdownNow()
        }
    }
}

/** H.264 as the Xbox sends it. libwebrtc encodes it only with a hardware encoder, which an emulator does not have. */
private object AvcEncoderFactory : VideoEncoderFactory {
    override fun createEncoder(info: VideoCodecInfo): VideoEncoder? = if (info.name == "H264") AvcEncoder() else null
    override fun getSupportedCodecs() = listOf("640c1f", "42e01f").map { profile ->
        VideoCodecInfo("H264", mapOf("level-asymmetry-allowed" to "1", "packetization-mode" to "1", "profile-level-id" to profile), emptyList())
    }.toTypedArray()
}

private class AvcEncoder : VideoEncoder {
    private var codec: MediaCodec? = null
    private lateinit var callback: VideoEncoder.Callback
    private var header = ByteArray(0)
    private val times = HashMap<Long, Long>()
    private var width = 0
    private var height = 0

    override fun initEncode(settings: VideoEncoder.Settings, encodeCallback: VideoEncoder.Callback): VideoCodecStatus {
        callback = encodeCallback
        width = settings.width
        height = settings.height
        codec = MediaCodec.createEncoderByType("video/avc").apply {
            configure(MediaFormat.createVideoFormat("video/avc", width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            start()
        }
        return VideoCodecStatus.OK
    }

    override fun encode(frame: VideoFrame, info: VideoEncoder.EncodeInfo): VideoCodecStatus {
        val running = codec ?: return VideoCodecStatus.UNINITIALIZED
        if (info.frameTypes.any { it == EncodedImage.FrameType.VideoFrameKey }) {
            running.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
        val index = running.dequeueInputBuffer(20_000)
        if (index < 0) { drain(running); return VideoCodecStatus.NO_OUTPUT }
        val picture = frame.buffer.toI420()!!
        val image = running.getInputImage(index)!!
        listOf(picture.dataY to picture.strideY, picture.dataU to picture.strideU, picture.dataV to picture.strideV)
            .forEachIndexed { plane, (data, stride) ->
                val out = image.planes[plane]
                val columns = if (plane == 0) width else width / 2
                val row = ByteArray(columns)
                for (y in 0 until (if (plane == 0) height else height / 2)) {
                    data.position(y * stride)
                    data.get(row)
                    if (out.pixelStride == 1) {
                        out.buffer.position(y * out.rowStride)
                        out.buffer.put(row)
                    } else for (x in 0 until columns) out.buffer.put(y * out.rowStride + x * out.pixelStride, row[x])
                }
            }
        picture.release()
        val time = frame.timestampNs / 1000
        times[time] = frame.timestampNs
        running.queueInputBuffer(index, 0, width * height * 3 / 2, time, 0)
        drain(running)
        return VideoCodecStatus.OK
    }

    private fun drain(running: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val index = running.dequeueOutputBuffer(info, 5_000)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (index < 0) continue
            val bytes = ByteArray(info.size)
            running.getOutputBuffer(index)!!.apply { position(info.offset); get(bytes) }
            running.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) { header = bytes; continue }
            val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
            val whole = if (key) header + bytes else bytes
            val buffer = java.nio.ByteBuffer.allocateDirect(whole.size).apply { put(whole); flip() }
            callback.onEncodedFrame(EncodedImage.builder().setBuffer(buffer, null).setEncodedWidth(width).setEncodedHeight(height)
                .setCaptureTimeNs(times.remove(info.presentationTimeUs) ?: continue)
                .setFrameType(if (key) EncodedImage.FrameType.VideoFrameKey else EncodedImage.FrameType.VideoFrameDelta)
                .createEncodedImage(), VideoEncoder.CodecSpecificInfo())
        }
    }

    override fun release(): VideoCodecStatus {
        codec?.run { runCatching { stop() }; release() }
        codec = null
        return VideoCodecStatus.OK
    }

    override fun setRateAllocation(allocation: VideoEncoder.BitrateAllocation, framerate: Int) = VideoCodecStatus.OK
    override fun getScalingSettings(): VideoEncoder.ScalingSettings = VideoEncoder.ScalingSettings.OFF
    override fun getImplementationName() = "test-avc"
}
