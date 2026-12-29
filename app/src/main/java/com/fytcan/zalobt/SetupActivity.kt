package com.fytcan.zalobt

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import com.fytcan.zalobt.core.link.LinkMessage
import com.fytcan.zalobt.core.link.LinkSpec
import java.util.UUID

/**
 * Trình thiết lập từng bước: quyền → chạy nền → ghép nối với màn xe → chọn tính năng.
 * Mỗi bước tự hiện ✓ khi đã xong (kiểm lại mỗi giây và khi quay lại app).
 */
class SetupActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var col: LinearLayout
    private var step = 0
    private val tick = Handler(Looper.getMainLooper())
    private val loop = object : Runnable { override fun run() { render(); tick.postDelayed(this, 1000) } }

    private data class Step(val title: String, val body: String, val done: (() -> Boolean)?)

    private val steps by lazy {
        listOf(
            Step("Chào bạn", "App giúp cuộc gọi Zalo ra loa xe và đọc tin nhắn trên màn xe (DoorAlert). " +
                "Làm 6 bước dưới đây một lần là xong, mỗi bước chỉ vài giây.", null),
            Step("Đọc thông báo", "Để biết khi nào có cuộc gọi Zalo và tin nhắn mới. Bấm nút, tìm \"Zalo qua xe\" rồi bật.",
                { Ui.notifOk(this) }),
            Step("Bluetooth", "Để nối với màn xe qua Bluetooth và hiện thông báo trạng thái.", { Ui.btOk(this) }),
            Step("Chạy nền", "Để HyperOS không tắt app khi khóa màn hình. Cho phép \"Không tối ưu pin\", rồi bật \"Tự khởi động\".",
                { Ui.batteryOk(this) }),
            Step("Hiện trên ứng dụng khác", "Để bấm Nghe trên màn xe được cả khi điện thoại đang khóa.", { Ui.overlayOk(this) }),
            Step("Ghép nối với xe", "Trên màn xe: DoorAlert → Cài đặt → Đọc tin nhắn → Kết nối điện thoại → Thêm điện thoại (tên + mã dưới đây) → Chọn Bluetooth. Xe nhớ được nhiều máy, mỗi máy một mã.",
                { CarLink.connected }),
            Step("Xong", "Chọn tính năng muốn dùng. Đổi lại được bất cứ lúc nào ở màn hình chính.", null),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        col = Ui.page(this)
        step = savedInstanceState?.getInt("step") ?: 0
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("step", step) }

    override fun onResume() {
        super.onResume()
        CarLink.apply()
        tick.post(loop)
    }

    override fun onPause() { super.onPause(); tick.removeCallbacks(loop) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        CarLink.restart(); lastKey = null; render()
    }

    private var lastKey: Any? = null

    /** Vẽ lại khi đổi bước hoặc trạng thái bước đổi (tránh vẽ lại mỗi giây làm nháy). */
    private fun render() {
        val s = steps[step]
        val done = s.done?.invoke()
        val key = Triple(step, done, if (step == 5) CarLink.statusText() else "")
        if (key == lastKey) return
        lastKey = key
        col.removeAllViews()
        col.addView(Ui.text(this, "BƯỚC ${step + 1} / ${steps.size}", 12f, Ui.ACCENT, bold = true).apply { letterSpacing = 0.1f })
        col.addView(progress())
        col.addView(Ui.title(this, s.title))
        col.addView(Ui.text(this, s.body, 16f, Ui.LO).apply { setPadding(0, 0, 0, Ui.dp(this@SetupActivity, 12)) })
        if (done != null) col.addView(Ui.card(this, Ui.statusRow(this, done, if (done) "Đã xong" else "Chưa xong")))
        actions(done)
        nav(done)
    }

    private fun progress() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 14))
        for (i in steps.indices) addView(android.view.View(context).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (i <= step) Ui.ACCENT else Ui.EDGE); cornerRadius = Ui.dp(context, 3).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(context, 5), 1f).apply { marginEnd = Ui.dp(context, 4) }
        })
    }

    private fun actions(done: Boolean?) {
        when (step) {
            1 -> if (done != true) col.addView(Ui.button(this, "Mở trang Đọc thông báo", primary = true) { Ui.openNotif(this) })
            2 -> if (done != true) col.addView(Ui.button(this, "Cấp quyền Bluetooth", primary = true) { Ui.askBluetooth(this) })
            3 -> {
                if (done != true) col.addView(Ui.button(this, "Không tối ưu pin", primary = true) { Ui.openBattery(this) })
                col.addView(Ui.button(this, "Xiaomi: bật Tự khởi động") { Ui.openXiaomiAutostart(this) })
            }
            4 -> if (done != true) col.addView(Ui.button(this, "Cho hiện trên ứng dụng khác", primary = true) { Ui.openOverlay(this) })
            5 -> {
                val code = Ui.text(this, LinkSpec.formatCode(prefs.linkCode), 34f, Ui.HI, bold = true).apply {
                    gravity = Gravity.CENTER; setTextIsSelectable(true); letterSpacing = 0.05f
                }
                col.addView(Ui.card(this, Ui.text(this, "Mã ghép nối", 13f, Ui.LO), code))
                col.addView(Ui.card(this, Ui.statusRow(this, if (CarLink.connected) true else null, CarLink.statusText())))
                if (done != true) col.addView(Ui.button(this, "Cho xe tìm thấy điện thoại (2 phút)", primary = true) { Ui.discoverable(this) })
            }
            6 -> {
                col.addView(Ui.card(this,
                    Ui.switchRow(this, "Cuộc gọi Zalo trên xe", "Hiện người gọi, Nghe / Gác máy trên màn, tiếng ra loa xe", prefs.enabled) {
                        prefs.enabled = it; CarLink.apply()
                    },
                    Ui.switchRow(this, "Đọc tin nhắn trên xe", "Màn xe đọc tin mới thành tiếng", prefs.msgEnabled) {
                        prefs.msgEnabled = it; CarLink.apply()
                    },
                ))
                col.addView(Ui.button(this, "Chọn app được đọc tin") { Ui.pickApps(this, prefs) })
                col.addView(Ui.button(this, "Gửi tin thử sang xe") {
                    CarLink.send(LinkMessage.Note(UUID.randomUUID().toString(), "Tin thử", packageName, "Điện thoại", "",
                        "Kết nối tốt, xe đã đọc được tin nhắn", System.currentTimeMillis()))
                })
            }
        }
    }

    private fun nav(done: Boolean?) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, Ui.dp(context, 18), 0, 0)
        }
        fun weight(v: android.view.View, w: Float) = v.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w).apply { marginEnd = Ui.dp(context, 8) }
        }
        if (step > 0) row.addView(weight(Ui.button(this, "Quay lại") { step--; lastKey = null; render() }, 1f))
        val last = step == steps.lastIndex
        val label = when { last -> "Hoàn tất"; done == false -> "Bỏ qua"; else -> "Tiếp" }
        row.addView(weight(Ui.button(this, label, primary = done != false) {
            if (last) {
                prefs.setupDone = true
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                finish()
            } else { step++; lastKey = null; render() }
        }, 2f))
        col.addView(row)
    }
}
