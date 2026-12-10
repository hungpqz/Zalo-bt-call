package com.fytcan.zalobt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context

/**
 * Mở kênh thoại Bluetooth (SCO) bằng "nhận giọng nói" của HFP (AT+BVRA), không tạo cuộc gọi.
 * Xe thường phát tiếng SCO khi đang nhận giọng nói (như Google Assistant qua xe),
 * và Zalo không thấy cuộc gọi nào nên không tự cúp.
 */
@SuppressLint("MissingPermission")
object VoiceLink {
    private var headset: BluetoothHeadset? = null
    private var device: BluetoothDevice? = null
    private var wantOn = false

    fun init(ctx: Context) {
        val adapter: BluetoothAdapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        try {
            adapter.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    headset = proxy as BluetoothHeadset
                    EventLog.add("Đã nối dịch vụ Bluetooth HFP")
                    if (wantOn) start("nối lại")
                }
                override fun onServiceDisconnected(profile: Int) { headset = null }
            }, BluetoothProfile.HEADSET)
        } catch (e: Exception) {
            EventLog.add("LỖI nối dịch vụ HFP: $e")
        }
    }

    fun start(why: String): Boolean {
        wantOn = true
        val h = headset ?: run { EventLog.add("Chưa có dịch vụ HFP ($why)"); return false }
        return try {
            val d = h.connectedDevices.firstOrNull()
            if (d == null) { EventLog.add("Không có thiết bị Bluetooth rảnh tay đang nối ($why)"); return false }
            device = d
            val ok = h.startVoiceRecognition(d)
            EventLog.add("Bật nhận giọng nói Bluetooth với ${d.name} ($why): ${if (ok) "được" else "bị từ chối"}")
            ok
        } catch (e: Exception) {
            EventLog.add("LỖI bật nhận giọng nói: $e")
            false
        }
    }

    fun stop(why: String) {
        if (!wantOn) return
        wantOn = false
        val h = headset ?: return
        val d = device ?: return
        try {
            val ok = h.stopVoiceRecognition(d)
            EventLog.add("Tắt nhận giọng nói Bluetooth ($why): ${if (ok) "được" else "bị từ chối"}")
        } catch (e: Exception) {
            EventLog.add("LỖI tắt nhận giọng nói: $e")
        }
    }

    fun audioConnected(): Boolean = try {
        val d = device; val h = headset
        d != null && h != null && h.isAudioConnected(d)
    } catch (_: Exception) { false }
}
