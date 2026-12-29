package com.fytcan.zalobt

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.fytcan.zalobt.core.BridgeAction
import com.fytcan.zalobt.core.BridgePlanner
import com.fytcan.zalobt.core.CallState
import com.fytcan.zalobt.core.link.LinkMessage
import com.fytcan.zalobt.core.NotifInfo

/** Một thông báo cuộc gọi Zalo đang có, kèm các nút bấm được. */
data class ZaloCall(
    val info: NotifInfo,
    val state: CallState,
    val answer: PendingIntent?,
    val decline: PendingIntent?,
    val hangup: PendingIntent?,
)

/**
 * Trung tâm: nhận trạng thái Zalo từ ZaloListener, tạo/kết thúc "cuộc gọi tự quản lý"
 * để Android báo sang xe qua Bluetooth (HFP) và mở kênh thoại, giống cách Messenger làm.
 * Mọi hàm chạy trên luồng chính.
 */
object CallBridge {
    const val EXTRA_NAME = "com.fytcan.zalobt.NAME"
    private const val TEST_NAME = "Thử Zalo qua xe"

    private lateinit var ctx: Context
    private lateinit var prefs: Prefs
    lateinit var handle: PhoneAccountHandle
        private set
    val main = Handler(Looper.getMainLooper())

    private val calls = LinkedHashMap<String, ZaloCall>()
    var zaloState = CallState.NONE
        private set
    var bridged = CallState.NONE
        private set
    private var pending = CallState.NONE
    private var conn: BridgeConnection? = null
    /** Sau khi người dùng gác máy trên xe: không tạo lại cuộc gọi cho tới khi Zalo hết gọi. */
    private var suppressUntilIdle = false
    private var testing = false
    private var testToken = 0
    private var setCommDevice = false

    /** Báo cho màn hình chính vẽ lại. */
    var onChange: (() -> Unit)? = null

    fun init(c: Context) {
        ctx = c.applicationContext
        prefs = Prefs(ctx)
        handle = PhoneAccountHandle(ComponentName(ctx, BridgeConnectionService::class.java), "zalo")
        registerAccount()
        VoiceLink.init(ctx)
    }

    private fun telecom() = ctx.getSystemService(TelecomManager::class.java)
    private fun audio() = ctx.getSystemService(AudioManager::class.java)

    fun registerAccount() {
        try {
            val extras = Bundle().apply {
                // Quan trọng: cho các InCallService (gồm dịch vụ Bluetooth HFP) thấy cuộc gọi tự quản lý.
                putBoolean(PhoneAccount.EXTRA_ADD_SELF_MANAGED_CALLS_TO_INCALLSERVICE, true)
                putBoolean(PhoneAccount.EXTRA_LOG_SELF_MANAGED_CALLS, false)
            }
            val acc = PhoneAccount.builder(handle, "Zalo qua xe")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL, PhoneAccount.SCHEME_SIP))
                .setExtras(extras)
                .build()
            telecom().registerPhoneAccount(acc)
            EventLog.add("Đã đăng ký tài khoản gọi tự quản lý")
        } catch (e: Exception) {
            EventLog.add("LỖI đăng ký tài khoản gọi: $e")
        }
    }

    // ---------------- Từ ZaloListener ----------------

    fun updateCall(key: String, call: ZaloCall?) {
        if (call == null || call.state == CallState.NONE) calls.remove(key) else calls[key] = call
        recompute()
    }

    fun clearCalls() {
        calls.clear()
        recompute()
    }

    private fun best(): ZaloCall? = calls.values.maxByOrNull {
        when (it.state) {
            CallState.ACTIVE -> 3; CallState.DIALING -> 2; CallState.RINGING -> 1; CallState.NONE -> 0
        }
    }

    private fun recompute() {
        val b = best()
        val newState = b?.state ?: CallState.NONE
        if (newState != zaloState) EventLog.add("Zalo: $zaloState -> $newState")
        zaloState = newState
        if (newState == CallState.NONE) suppressUntilIdle = false
        if (testing) { notifyUi(); return }
        if (prefs.scoOnly && prefs.enabled) {
            reportToCar(newState, b?.let { com.fytcan.zalobt.core.CallClassifier.callerName(it.info) } ?: "Zalo")
            if (bridged != CallState.NONE) apply(listOf(BridgeAction.End))
            scoOnlyUpdate(newState)
            notifyUi(); return
        }
        if (newState != CallState.NONE) main.removeCallbacks(delayedEnd)
        if (newState == CallState.NONE && bridged != CallState.NONE) {
            // Zalo hay gỡ thông báo cũ rồi đăng thông báo mới (lúc nghe máy): chờ 2 giây rồi mới kết thúc.
            main.removeCallbacks(delayedEnd)
            main.postDelayed(delayedEnd, 2000)
            notifyUi(); return
        }
        if (!prefs.enabled || suppressUntilIdle) {
            if (bridged != CallState.NONE && newState == CallState.NONE) apply(listOf(BridgeAction.End))
            notifyUi(); return
        }
        val name = b?.let { com.fytcan.zalobt.core.CallClassifier.callerName(it.info) } ?: "Zalo"
        reportToCar(newState, name)
        apply(BridgePlanner.plan(bridged, newState, name, prefs.bridgeRinging))
        notifyUi()
    }

    private val delayedEnd = Runnable {
        if (zaloState == CallState.NONE && bridged != CallState.NONE) {
            EventLog.add("Zalo hết gọi 2 giây: kết thúc trên xe")
            apply(listOf(BridgeAction.End))
            notifyUi()
        }
    }

    private var lastName = "Zalo"

    private fun apply(actions: List<BridgeAction>) {
        if (actions.isEmpty()) return
        val before = bridged
        val hold = prefs.holdDialing
        EventLog.add("Việc cần làm: $actions (đang báo xe: $bridged, giữ gọi đi: $hold)")
        // Đặt trạng thái trước: nếu tạo cuộc gọi lỗi, failed() sẽ trả về NONE.
        bridged = BridgePlanner.after(bridged, actions)
        for (a in actions) when (a) {
            is BridgeAction.StartIncoming -> { lastName = a.name; startIncoming(a.name, CallState.RINGING) }
            is BridgeAction.StartActive -> {
                lastName = a.name
                if (hold) startOutgoing(a.name) else startIncoming(a.name, CallState.ACTIVE)
            }
            is BridgeAction.StartOutgoing -> { lastName = a.name; startOutgoing(a.name) }
            BridgeAction.SetActive -> when {
                !hold -> {
                    pending = CallState.ACTIVE
                    conn?.let { it.setActive(); onActive(it) }
                }
                before == CallState.RINGING -> ringingToDialing("Zalo đã nghe máy")
                else -> pending = CallState.DIALING // đã là gọi đi: giữ nguyên
            }
            BridgeAction.End -> endBridge()
        }
    }

    /** Đổi cuộc gọi đến (đang đổ chuông) trên xe thành cuộc gọi đi, để không bao giờ ở "đang nói". */
    private fun ringingToDialing(why: String) {
        EventLog.add("Đổi cuộc gọi trên xe thành gọi đi ($why)")
        conn?.endFromZalo()
        conn = null
        startOutgoing(lastName)
    }

    /**
     * Số gửi sang xe. Màn xe đọc số qua Bluetooth (AT+CLCC) và có thể bỏ qua cuộc gọi có "số" là chữ,
     * nên chỉ gửi chữ số. Lưu số này vào danh bạ tên "Zalo" để xe hiện chữ Zalo.
     */
    private fun address(@Suppress("UNUSED_PARAMETER") name: String): Uri =
        Uri.fromParts(PhoneAccount.SCHEME_TEL, prefs.carNumber, null)

    private fun startIncoming(name: String, target: CallState) {
        pending = target
        try {
            val t = telecom()
            if (!t.isIncomingCallPermitted(handle)) EventLog.add("Cảnh báo: hệ thống báo đang có cuộc gọi khác")
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, address(name))
                putString(EXTRA_NAME, name)
            }
            t.addNewIncomingCall(handle, extras)
            EventLog.add("Tạo cuộc gọi đến cho xe: $name (đích $target)")
        } catch (e: Exception) {
            EventLog.add("LỖI tạo cuộc gọi đến: $e")
            failed()
        }
    }

    private fun startOutgoing(name: String) {
        pending = CallState.DIALING
        try {
            val t = telecom()
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, Bundle().apply { putString(EXTRA_NAME, name) })
            }
            t.placeCall(address(name), extras)
            EventLog.add("Tạo cuộc gọi đi cho xe: $name")
        } catch (e: Exception) {
            EventLog.add("LỖI tạo cuộc gọi đi: $e")
            failed()
        }
    }

    private fun endBridge() {
        pending = CallState.NONE
        conn?.endFromZalo()
        conn = null
        restoreAudio()
    }

    // ---------------- Từ BridgeConnectionService ----------------

    fun attach(c: BridgeConnection) {
        conn?.endFromZalo()
        conn = c
        EventLog.add("Cuộc gọi Bluetooth đã tạo, áp trạng thái $pending")
        when (pending) {
            CallState.RINGING -> c.setRinging()
            CallState.DIALING -> { c.setDialing(); main.postDelayed({ if (conn === c) c.routeToBluetooth("gọi đi"); forceCommDevice("gọi đi") }, 500) }
            CallState.ACTIVE -> {
                // Telecom luôn đưa cuộc gọi đến mới tạo vào "đổ chuông". Nếu setActive ngay trong lúc tạo,
                // Telecom không nhận (bản 0.1.0 bị kẹt ở đổ chuông). Nên chờ một chút rồi mới chuyển.
                main.postDelayed({
                    if (conn === c && pending == CallState.ACTIVE) {
                        EventLog.add("Chuyển cuộc gọi Bluetooth sang đang nói")
                        c.setActive(); onActive(c)
                    }
                }, 500)
            }
            CallState.NONE -> { c.endFromZalo(); conn = null }
        }
        notifyUi()
    }

    fun failed() {
        EventLog.add("Hệ thống không cho tạo cuộc gọi")
        conn = null
        bridged = CallState.NONE
        pending = CallState.NONE
        testing = false
        notifyUi()
    }

    private var carReported: Pair<CallState, String>? = null

    /** Báo cho DoorAlert trên màn xe (qua CarLink) mỗi khi trạng thái / tên người gọi đổi. */
    private val reportNone = Runnable { sendToCar(CallState.NONE, "") }

    /**
     * Zalo gỡ thông báo đổ chuông rồi đăng thông báo mới lúc nghe máy (RINGING → NONE → RINGING → ACTIVE trong ~0,3 s):
     * "hết gọi" chỉ báo cho xe sau 1,5 s nếu không có cuộc gọi lại, để thẻ trên màn không nháy tắt/bật.
     */
    private fun reportToCar(state: CallState, name: String) {
        if (testing) return
        main.removeCallbacks(reportNone)
        if (state == CallState.NONE) { if (carReported?.first != CallState.NONE) main.postDelayed(reportNone, 1500); return }
        sendToCar(state, name)
    }

    private fun sendToCar(state: CallState, name: String) {
        val key = state to name
        if (key == carReported) return
        carReported = key
        val s = when (state) {
            CallState.RINGING -> LinkMessage.CALL_RINGING
            CallState.DIALING -> LinkMessage.CALL_DIALING
            CallState.ACTIVE -> LinkMessage.CALL_ACTIVE
            CallState.NONE -> LinkMessage.CALL_NONE
        }
        CarLink.sendCall(LinkMessage.Call(s, if (state == CallState.NONE) "" else name, System.currentTimeMillis()))
    }

    /** Màn xe (DoorAlert) bấm nút: bấm hộ nút tương ứng trên thông báo Zalo. Cuộc gọi giả (nếu có) tự theo Zalo. */
    fun carAction(action: String) {
        EventLog.add("Màn xe bấm: $action")
        val call = best() ?: run { EventLog.add("Không còn cuộc gọi Zalo"); return }
        when (action) {
            LinkMessage.ACT_ANSWER -> OverlayKick.run(ctx) { send(call.answer, "nghe") }
            LinkMessage.ACT_REJECT -> send(call.decline ?: call.hangup, "từ chối")
            LinkMessage.ACT_HANGUP -> send(call.hangup ?: call.decline, "gác máy")
        }
    }

    /** Người dùng bấm nghe trên xe. */
    fun userAnswer(c: BridgeConnection) {
        EventLog.add("Xe: bấm NGHE")
        if (!testing) send(best()?.answer, "nghe")
        bridged = CallState.ACTIVE
        if (prefs.holdDialing && !testing) {
            if (conn === c) ringingToDialing("bấm nghe trên xe")
        } else {
            pending = CallState.ACTIVE
            c.setActive()
            onActive(c)
        }
        notifyUi()
    }

    /** Người dùng từ chối hoặc gác máy trên xe. */
    fun userEnd(c: BridgeConnection, wasRinging: Boolean) {
        EventLog.add("Xe: bấm ${if (wasRinging) "TỪ CHỐI" else "GÁC MÁY"}")
        val call = best()
        val pi = if (wasRinging) call?.decline ?: call?.hangup else call?.hangup ?: call?.decline
        if (!testing) {
            send(pi, if (wasRinging) "từ chối" else "gác máy")
            if (zaloState != CallState.NONE) suppressUntilIdle = true
        }
        testing = false
        if (conn === c) conn = null
        bridged = CallState.NONE
        pending = CallState.NONE
        restoreAudio()
        notifyUi()
    }

    private fun send(pi: PendingIntent?, what: String) {
        if (pi == null) { EventLog.add("Không có nút '$what' trên thông báo Zalo"); return }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val opts = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(ctx, 0, null, null, null, null, opts.toBundle())
            } else {
                pi.send()
            }
            EventLog.add("Đã bấm hộ nút '$what' của Zalo")
        } catch (e: Exception) {
            EventLog.add("LỖI bấm nút '$what': $e")
        }
    }

    // ---------------- Đường tiếng ----------------

    private fun onActive(c: BridgeConnection) {
        c.routeToBluetooth("vừa nối máy")
        // Zalo có thể tự đặt lại đường tiếng sau khi nối máy: ép lại vài lần.
        for (d in listOf(300L, 1500L, 4000L)) main.postDelayed({ forceCommDevice("sau ${d}ms") }, d)
    }

    // ---------------- Cách 2: chỉ mở kênh thoại ----------------

    private var scoActive = false

    private fun scoOnlyUpdate(state: CallState) {
        if (state == CallState.ACTIVE && !scoActive) {
            scoActive = true
            EventLog.add("Chỉ mở kênh thoại: Zalo đang gọi, chuyển tiếng sang Bluetooth")
            if (prefs.voiceRecognition) VoiceLink.start("Zalo đang gọi")
            for (d in listOf(0L, 300L, 1500L, 4000L)) main.postDelayed({
                forceCommDevice("kênh thoại sau ${d}ms")
                if (prefs.voiceRecognition) EventLog.add("Kênh thoại SCO đang mở: ${VoiceLink.audioConnected()}")
            }, d)
        } else if (state != CallState.ACTIVE && scoActive) {
            scoActive = false
            EventLog.add("Chỉ mở kênh thoại: Zalo hết gọi, trả đường tiếng")
            VoiceLink.stop("Zalo hết gọi")
            restoreAudio()
        }
    }

    fun onAudioModeChanged(mode: Int) {
        EventLog.add("Chế độ âm thanh: ${modeName(mode)}")
        if (mode == AudioManager.MODE_IN_COMMUNICATION && scoActive) {
            main.postDelayed({ forceCommDevice("đổi chế độ") }, 300)
        }
        if (mode == AudioManager.MODE_IN_COMMUNICATION && (bridged == CallState.ACTIVE || bridged == CallState.DIALING)) {
            main.postDelayed({ forceCommDevice("đổi chế độ") }, 300)
        }
    }

    private fun forceCommDevice(why: String) {
        val allowed = scoActive || (prefs.forceBluetooth && (bridged == CallState.ACTIVE || bridged == CallState.DIALING))
        if (!allowed) return
        try {
            val am = audio()
            val cur = am.communicationDevice
            if (cur?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
                EventLog.add("Đường tiếng đã là Bluetooth ($why)")
                return
            }
            val bt = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            if (bt == null) {
                EventLog.add("Chưa thấy thiết bị Bluetooth thoại ($why); hiện tại: ${cur?.type}")
                return
            }
            val ok = am.setCommunicationDevice(bt)
            setCommDevice = setCommDevice || ok
            EventLog.add("Ép đường tiếng sang Bluetooth ($why): ${if (ok) "được" else "bị từ chối"}")
        } catch (e: Exception) {
            EventLog.add("LỖI ép đường tiếng: $e")
        }
    }

    private fun restoreAudio() {
        if (!setCommDevice) return
        setCommDevice = false
        try { audio().clearCommunicationDevice() } catch (_: Exception) {}
    }

    fun forceBluetoothEnabled() = prefs.forceBluetooth

    // ---------------- Thử ----------------

    /**
     * Cuộc gọi giả để xem xe có hiện cuộc gọi không.
     * ringing = true: giả cuộc gọi đến (xe đổ chuông, bấm nghe trên xe được), tự kết thúc sau 40 giây.
     * ringing = false: giả cuộc gọi đang nói, tự kết thúc sau 20 giây.
     */
    fun startTest(ringing: Boolean) {
        if (bridged != CallState.NONE || zaloState != CallState.NONE || testing) {
            EventLog.add("Đang có cuộc gọi, không thử được"); return
        }
        testing = true
        val token = ++testToken
        val target = if (ringing) CallState.RINGING else CallState.ACTIVE
        EventLog.add("THỬ: cuộc gọi giả ${if (ringing) "đổ chuông" else "đang nói"}, số ${prefs.carNumber}")
        bridged = target
        startIncoming(TEST_NAME, target)
        main.postDelayed({
            // Chỉ kết thúc đúng lần thử này (bản 0.1.1: hẹn giờ của lần thử trước cắt nhầm lần thử sau).
            if (testing && token == testToken) {
                testing = false
                endBridge()
                bridged = CallState.NONE
                EventLog.add("THỬ: kết thúc")
                notifyUi()
            }
        }, if (ringing) 40_000L else 20_000L)
        notifyUi()
    }

    /** Thử 3: bật nhận giọng nói Bluetooth 15 giây và phát tiếng bíp vào kênh thoại. */
    fun startVoiceTest() {
        if (testing || zaloState != CallState.NONE) { EventLog.add("Đang có cuộc gọi, không thử được"); return }
        testing = true
        val token = ++testToken
        EventLog.add("THỬ 3: nhận giọng nói Bluetooth 15 giây, có tiếng bíp")
        VoiceLink.start("thử")
        val tone = try { android.media.ToneGenerator(AudioManager.STREAM_VOICE_CALL, 90) } catch (_: Exception) { null }
        for (i in 1..6) main.postDelayed({
            if (testing && token == testToken) {
                tone?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 400)
                EventLog.add("THỬ 3: bíp $i, kênh thoại SCO đang mở: ${VoiceLink.audioConnected()}")
            }
        }, i * 2000L)
        main.postDelayed({
            if (testing && token == testToken) {
                testing = false
                VoiceLink.stop("hết thử")
                tone?.release()
                EventLog.add("THỬ 3: kết thúc")
                notifyUi()
            }
        }, 15_000)
        notifyUi()
    }

    fun isTesting() = testing
    fun currentCalls(): List<ZaloCall> = calls.values.toList()

    private fun notifyUi() { onChange?.invoke() }

    fun modeName(m: Int) = when (m) {
        AudioManager.MODE_NORMAL -> "bình thường"
        AudioManager.MODE_RINGTONE -> "đổ chuông"
        AudioManager.MODE_IN_CALL -> "gọi điện thường"
        AudioManager.MODE_IN_COMMUNICATION -> "gọi qua mạng"
        AudioManager.MODE_CALL_SCREENING -> "sàng lọc"
        else -> "khác($m)"
    }
}
