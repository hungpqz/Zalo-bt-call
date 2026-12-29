package com.fytcan.zalobt

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.fytcan.zalobt.core.link.LinkSpec

/** Tùy chọn chi tiết cách đưa cuộc gọi ra xe, cuộc gọi thử, mã ghép nối và nhật ký (để dò lỗi). */
class AdvancedActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var log: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val col = Ui.page(this)
        col.addView(Ui.title(this, "Nâng cao"))
        col.addView(Ui.text(this, "Chỉ cần khi dò lỗi. Cài đặt mặc định đã chạy được trên xe.", 14f, Ui.LO))

        col.addView(Ui.label(this, "Cách đưa cuộc gọi ra xe"))
        col.addView(Ui.card(this,
            Ui.switchRow(this, "Chỉ mở kênh thoại", "Không tạo cuộc gọi giả nên Zalo không tự cúp (khuyên dùng)", prefs.scoOnly) { prefs.scoOnly = it },
            Ui.switchRow(this, "Nhận giọng nói Bluetooth", "Thêm cách mở kênh thoại; thường không cần", prefs.voiceRecognition) { prefs.voiceRecognition = it },
        ))
        col.addView(Ui.text(this, "Khi tắt \"Chỉ mở kênh thoại\" (tạo cuộc gọi giả trên xe):", 13f, Ui.LO))
        val num = EditText(this).apply {
            setText(prefs.carNumber); inputType = InputType.TYPE_CLASS_PHONE; setTextColor(Ui.HI)
        }
        col.addView(Ui.card(this,
            Ui.switchRow(this, "Báo cả lúc đổ chuông", null, prefs.bridgeRinging) { prefs.bridgeRinging = it },
            Ui.switchRow(this, "Giữ ở \"đang gọi đi\"", "Tránh Zalo tự ngắt", prefs.holdDialing) { prefs.holdDialing = it },
            Ui.switchRow(this, "Ép tiếng thoại sang Bluetooth", null, prefs.forceBluetooth) { prefs.forceBluetooth = it },
            Ui.text(this, "Số hiện trên xe", 13f, Ui.LO), num,
            Ui.button(this, "Lưu số") { prefs.carNumber = num.text.toString(); num.setText(prefs.carNumber) },
        ))

        col.addView(Ui.label(this, "Thử"))
        col.addView(Ui.button(this, "Thử 1: cuộc gọi đến giả (bấm nghe trên xe)") { CallBridge.startTest(ringing = true); refresh() })
        col.addView(Ui.button(this, "Thử 2: cuộc gọi đang nói giả 20 giây") { CallBridge.startTest(ringing = false); refresh() })
        col.addView(Ui.button(this, "Thử 3: nhận giọng nói 15 giây (tiếng bíp trên loa xe)") { CallBridge.startVoiceTest(); refresh() })

        col.addView(Ui.label(this, "Ghép nối"))
        col.addView(Ui.card(this,
            Ui.text(this, "Mã ghép nối: ${LinkSpec.formatCode(prefs.linkCode)}", 16f, Ui.HI, bold = true).apply { setTextIsSelectable(true) },
            Ui.button(this, "Đổi mã ghép nối") {
                AlertDialog.Builder(this).setMessage("Đổi mã thì phải nhập lại mã mới trên màn xe. Đổi?")
                    .setPositiveButton("Đổi") { _, _ -> prefs.newLinkCode(); CarLink.restart(); recreate() }
                    .setNegativeButton("Thôi", null).show()
            },
        ))

        col.addView(Ui.label(this, "Nhật ký"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun half(v: android.view.View) = v.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(context, 6) }
        }
        row.addView(half(Ui.button(this, "Làm mới") { refresh() }))
        row.addView(half(Ui.button(this, "Chia sẻ") { shareLog() }))
        row.addView(half(Ui.button(this, "Xóa") { EventLog.clear(); refresh() }))
        col.addView(row)
        log = Ui.text(this, "", 11f, Ui.LO).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        col.addView(Ui.card(this, log))
    }

    override fun onResume() {
        super.onResume()
        CallBridge.onChange = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onPause() { super.onPause(); CallBridge.onChange = null }

    private fun refresh() { log.text = EventLog.tail(150) }

    private fun shareLog() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Nhật ký Zalo qua xe")
            putExtra(Intent.EXTRA_TEXT, EventLog.text(90_000))
        }
        startActivity(Intent.createChooser(i, "Chia sẻ nhật ký"))
    }
}
