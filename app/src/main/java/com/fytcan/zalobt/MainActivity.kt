package com.fytcan.zalobt

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import com.fytcan.zalobt.core.CallState
import com.fytcan.zalobt.core.link.LinkMessage
import java.util.UUID

/**
 * Màn hình chính gọn: trạng thái nối với xe, hai công tắc tính năng, vài nút hay dùng.
 * Lần đầu (chưa thiết lập) mở trình thiết lập từng bước. Tùy chọn chi tiết, cuộc gọi thử và nhật ký ở AdvancedActivity.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var col: LinearLayout
    private val tick = Handler(Looper.getMainLooper())
    private val loop = object : Runnable { override fun run() { render(); tick.postDelayed(this, 2000) } }
    private var lastKey: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        // Máy đã dùng bản cũ (đã bật đọc tin và có quyền) thì không bắt chạy lại trình thiết lập.
        if (!prefs.setupDone && prefs.msgEnabled && Ui.notifOk(this)) prefs.setupDone = true
        if (!prefs.setupDone) { startActivity(Intent(this, SetupActivity::class.java)); finish(); return }
        col = Ui.page(this)
    }

    override fun onResume() {
        super.onResume()
        if (!prefs.setupDone) return
        CallBridge.onChange = { runOnUiThread { render() } }
        CarLink.onChange = { runOnUiThread { render() } }
        CarLink.apply()
        lastKey = null
        tick.post(loop)
    }

    override fun onPause() {
        super.onPause()
        CallBridge.onChange = null
        CarLink.onChange = null
        tick.removeCallbacks(loop)
    }

    private fun permsOk() = Ui.notifOk(this) && Ui.btOk(this) && Ui.batteryOk(this) && Ui.overlayOk(this)

    private fun render() {
        val key = listOf(CarLink.statusText(), CallBridge.zaloState, permsOk(), prefs.enabled, prefs.msgEnabled)
        if (key == lastKey) return
        lastKey = key
        col.removeAllViews()
        col.addView(Ui.title(this, "Zalo qua xe"))
        col.addView(Ui.text(this, "Phiên bản ${BuildConfig.VERSION_NAME}", 13f, Ui.LO))

        col.addView(Ui.label(this, "Kết nối"))
        val connected = CarLink.connected
        col.addView(Ui.card(this,
            Ui.text(this, if (connected) "Đã nối với màn xe" else "Chưa nối với màn xe", 20f, if (connected) Ui.OK else Ui.HI, bold = true),
            Ui.text(this, CarLink.statusText(), 14f, Ui.LO),
            Ui.text(this, "Zalo: " + when (CallBridge.zaloState) {
                CallState.NONE -> "không có cuộc gọi"; CallState.RINGING -> "đang đổ chuông"
                CallState.DIALING -> "đang gọi đi"; CallState.ACTIVE -> "đang nói chuyện"
            }, 14f, Ui.LO),
        ))
        if (!permsOk()) {
            col.addView(Ui.card(this,
                Ui.statusRow(this, false, "Còn quyền chưa cấp: app có thể không chạy khi khóa máy"),
                Ui.button(this, "Cấp lại quyền (trình thiết lập)", primary = true) { openSetup() },
            ))
        }

        col.addView(Ui.label(this, "Tính năng"))
        col.addView(Ui.card(this,
            Ui.switchRow(this, "Cuộc gọi Zalo trên xe", "Hiện người gọi, Nghe / Gác máy trên màn, tiếng ra loa xe", prefs.enabled) {
                prefs.enabled = it; CarLink.apply(); lastKey = null
            },
            Ui.switchRow(this, "Đọc tin nhắn trên xe", "Màn xe đọc tin mới thành tiếng", prefs.msgEnabled) {
                prefs.msgEnabled = it; CarLink.apply(); lastKey = null
            },
        ))
        col.addView(Ui.button(this, "Chọn app được đọc tin") { Ui.pickApps(this, prefs) })
        col.addView(Ui.button(this, "Gửi tin thử sang xe") {
            CarLink.send(LinkMessage.Note(UUID.randomUUID().toString(), "Tin thử", packageName, "Điện thoại", "",
                "Kết nối tốt, xe đã đọc được tin nhắn", System.currentTimeMillis()))
            android.widget.Toast.makeText(this, if (CarLink.connected) "Đã gửi" else "Xe chưa nối: tin sẽ gửi khi xe nối trong 2 phút",
                android.widget.Toast.LENGTH_LONG).show()
        })

        col.addView(Ui.label(this, "Khác"))
        col.addView(Ui.button(this, "Ghép nối lại với xe / thiết lập") { openSetup() })
        col.addView(Ui.button(this, "Nâng cao và nhật ký") { startActivity(Intent(this, AdvancedActivity::class.java)) })
    }

    private fun openSetup() = startActivity(Intent(this, SetupActivity::class.java))
}
