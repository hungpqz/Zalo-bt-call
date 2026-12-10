package com.fytcan.zalobt

import android.net.Uri
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/** Dịch vụ Telecom gọi tới khi app tạo cuộc gọi tự quản lý. */
class BridgeConnectionService : ConnectionService() {

    private fun make(request: ConnectionRequest, incoming: Boolean): BridgeConnection {
        val extras = request.extras
        val name = extras?.getString(CallBridge.EXTRA_NAME)
            ?: extras?.getBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS)?.getString(CallBridge.EXTRA_NAME)
            ?: request.address?.schemeSpecificPart
            ?: "Zalo"
        val c = BridgeConnection()
        c.connectionProperties = Connection.PROPERTY_SELF_MANAGED
        c.connectionCapabilities = Connection.CAPABILITY_MUTE or Connection.CAPABILITY_SUPPORT_HOLD
        c.audioModeIsVoip = true
        c.setAddress(request.address ?: Uri.fromParts("tel", name, null), TelecomManager.PRESENTATION_ALLOWED)
        c.setCallerDisplayName(name, TelecomManager.PRESENTATION_ALLOWED)
        EventLog.add("Telecom tạo cuộc gọi ${if (incoming) "đến" else "đi"}: $name")
        CallBridge.attach(c)
        return c
    }

    override fun onCreateIncomingConnection(acc: PhoneAccountHandle?, request: ConnectionRequest): Connection =
        make(request, true)

    override fun onCreateOutgoingConnection(acc: PhoneAccountHandle?, request: ConnectionRequest): Connection =
        make(request, false)

    override fun onCreateIncomingConnectionFailed(acc: PhoneAccountHandle?, request: ConnectionRequest?) {
        EventLog.add("Telecom từ chối cuộc gọi đến")
        CallBridge.failed()
    }

    override fun onCreateOutgoingConnectionFailed(acc: PhoneAccountHandle?, request: ConnectionRequest?) {
        EventLog.add("Telecom từ chối cuộc gọi đi")
        CallBridge.failed()
    }
}

/** Cuộc gọi "giả" đại diện cho cuộc gọi Zalo, để xe thấy và mở kênh thoại. */
class BridgeConnection : Connection() {
    private var ended = false
    private var forcedRoutes = 0

    override fun onShowIncomingCallUi() {
        // Zalo đã tự hiện màn hình cuộc gọi đến trên điện thoại.
        EventLog.add("Telecom: hiện giao diện cuộc gọi đến (để Zalo lo)")
    }

    override fun onAnswer() = CallBridge.userAnswer(this)
    override fun onAnswer(videoState: Int) = CallBridge.userAnswer(this)

    override fun onReject() = endByUser(true)
    override fun onDisconnect() = endByUser(state == STATE_RINGING)
    override fun onAbort() = endByUser(false)

    override fun onHold() { EventLog.add("Xe/hệ thống: giữ máy (bỏ qua)") }
    override fun onUnhold() { EventLog.add("Xe/hệ thống: bỏ giữ máy") }

    override fun onStateChanged(state: Int) {
        EventLog.add("Cuộc gọi Bluetooth: trạng thái ${Connection.stateToString(state)}")
    }

    @Deprecated("Deprecated in Java")
    override fun onCallAudioStateChanged(s: CallAudioState) {
        EventLog.add("Đường tiếng cuộc gọi: ${CallAudioState.audioRouteToString(s.route)}, hỗ trợ ${s.supportedRouteMask}, BT ${s.supportedBluetoothDevices.size}")
        if ((state == STATE_ACTIVE || state == STATE_DIALING) && s.route != CallAudioState.ROUTE_BLUETOOTH) routeToBluetooth("đường tiếng đổi")
    }

    @Suppress("DEPRECATION")
    fun routeToBluetooth(why: String) {
        if (!CallBridge.forceBluetoothEnabled() || ended) return
        val s = callAudioState ?: return
        if (s.route == CallAudioState.ROUTE_BLUETOOTH) return
        if (s.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH == 0) {
            EventLog.add("Không có đường Bluetooth ($why)"); return
        }
        if (forcedRoutes >= 4) return
        forcedRoutes++
        val dev = s.supportedBluetoothDevices.firstOrNull()
        try {
            if (dev != null) requestBluetoothAudio(dev) else setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
            EventLog.add("Chuyển tiếng cuộc gọi sang Bluetooth ($why)")
        } catch (e: SecurityException) {
            setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
            EventLog.add("Chuyển tiếng sang Bluetooth, không có quyền BT ($why)")
        }
    }

    private fun endByUser(wasRinging: Boolean) {
        if (ended) return
        ended = true
        setDisconnected(DisconnectCause(if (wasRinging) DisconnectCause.REJECTED else DisconnectCause.LOCAL))
        destroy()
        CallBridge.userEnd(this, wasRinging)
    }

    /** Zalo đã hết cuộc gọi: kết thúc cuộc gọi Bluetooth. */
    fun endFromZalo() {
        if (ended) return
        ended = true
        setDisconnected(DisconnectCause(DisconnectCause.REMOTE))
        destroy()
        EventLog.add("Kết thúc cuộc gọi Bluetooth")
    }
}
