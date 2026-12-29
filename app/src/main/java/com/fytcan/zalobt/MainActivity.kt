package com.fytcan.zalobt

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.fytcan.zalobt.core.link.LinkMessage
import com.fytcan.zalobt.core.link.LinkSpec
import java.util.UUID

/** Màn hình duy nhất: kiểm tra quyền, cài đặt, thử, nhật ký. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var log: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        col.addView(text("Zalo qua xe ${BuildConfig.VERSION_NAME}", 20f, bold = true))
        col.addView(text("Gửi tin nhắn (Zalo, Messenger, SMS…) sang DoorAlert trên màn xe để đọc thành tiếng.", 14f))

        status = text("", 15f)
        col.addView(status)

        col.addView(button("1. Cấp quyền đọc thông báo") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        col.addView(button("2. Cấp quyền Bluetooth") {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.POST_NOTIFICATIONS), 1)
        })
        col.addView(button("3. Cho chạy nền (không tối ưu pin)") {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                openAppDetails()
            }
        })
        col.addView(button("4. Xiaomi: bật Tự khởi động") { openXiaomiAutostart() })
        col.addView(button("5. Cho hiện trên ứng dụng khác (để bấm Nghe từ màn xe)") {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) }
        })

        addMessageSection(col)

        col.addView(text("Cuộc gọi Zalo ra loa xe (thử nghiệm)", 18f, bold = true))
        col.addView(text("Đã thử trên xe: chưa ra được tiếng vì Zalo tự ngắt khi thấy cuộc gọi khác.", 13f))
        col.addView(check("Bật (báo cuộc gọi Zalo cho xe)", prefs.enabled) { prefs.enabled = it })
        col.addView(check("Chỉ mở kênh thoại sang xe, không tạo cuộc gọi (Zalo không bị ngắt; xe có thể không hiện cuộc gọi)", prefs.scoOnly) { prefs.scoOnly = it })
        col.addView(check("   + Bật \"nhận giọng nói\" Bluetooth để xe mở kênh thoại", prefs.voiceRecognition) { prefs.voiceRecognition = it })
        col.addView(text("Các ô dưới chỉ dùng khi bỏ ô trên (tạo cuộc gọi trên xe):", 13f))
        col.addView(check("Báo cả lúc đang đổ chuông (nghe/từ chối trên xe)", prefs.bridgeRinging) { prefs.bridgeRinging = it })
        col.addView(check("Giữ cuộc gọi trên xe ở \"đang gọi đi\" (tránh Zalo tự ngắt)", prefs.holdDialing) { prefs.holdDialing = it })
        col.addView(check("Ép tiếng thoại sang Bluetooth (xe)", prefs.forceBluetooth) { prefs.forceBluetooth = it })

        col.addView(text("Số hiện trên xe (lưu số này vào danh bạ tên \"Zalo\" để xe hiện chữ Zalo):", 14f))
        val num = EditText(this).apply {
            setText(prefs.carNumber)
            inputType = InputType.TYPE_CLASS_PHONE
        }
        col.addView(num)
        col.addView(button("Lưu số") { prefs.carNumber = num.text.toString(); num.setText(prefs.carNumber) })

        col.addView(button("Thử 1: cuộc gọi đến giả (xe đổ chuông, bấm nghe trên xe)") {
            CallBridge.startTest(ringing = true); refresh()
        })
        col.addView(button("Thử 2: cuộc gọi đang nói giả 20 giây") {
            CallBridge.startTest(ringing = false); refresh()
        })
        col.addView(button("Thử 3: nhận giọng nói Bluetooth 15 giây (nghe tiếng bíp trên loa xe)") {
            CallBridge.startVoiceTest(); refresh()
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Làm mới") { refresh() })
        row.addView(button("Chia sẻ nhật ký") { shareLog() })
        row.addView(button("Xóa nhật ký") { EventLog.clear(); refresh() })
        col.addView(row)

        log = text("", 11f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        col.addView(log)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        CallBridge.onChange = { runOnUiThread { refresh() } }
        CarLink.onChange = { runOnUiThread { refresh() } }
        CarLink.apply()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        CallBridge.onChange = null
        CarLink.onChange = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        CarLink.restart()   // vừa có quyền Bluetooth thì mở cổng chờ xe ngay
        refresh()
    }

    /** Phần đọc tin nhắn trên xe: bật, mã ghép nối, chọn app, thử. */
    private fun addMessageSection(col: LinearLayout) {
        col.addView(text("Đọc tin nhắn trên xe", 18f, bold = true))
        col.addView(check("Gửi tin nhắn sang màn xe", prefs.msgEnabled) { prefs.msgEnabled = it; CarLink.apply(); refresh() })
        val code = text("", 22f, bold = true).apply { setTextIsSelectable(true) }
        fun showCode() { code.text = "Mã ghép nối: ${LinkSpec.formatCode(prefs.linkCode)}" }
        showCode()
        col.addView(code)
        col.addView(text("Trên màn xe: DoorAlert → Cài đặt → Đọc tin nhắn → nhập mã này → Tìm điện thoại. Chỉ làm một lần.", 13f))
        col.addView(button("Cho xe tìm thấy điện thoại (2 phút)") {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE), 1)
            } else try {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
            } catch (e: Exception) {
                EventLog.add("Không bật được chế độ cho tìm thấy: $e"); refresh()
            }
        })
        col.addView(button("Chọn app được đọc") { pickApps() })
        col.addView(button("Gửi tin thử sang xe") {
            CarLink.send(LinkMessage.Note(UUID.randomUUID().toString(), "Tin thử", packageName, "Điện thoại", "",
                "Kết nối tốt, xe đã đọc được tin nhắn", System.currentTimeMillis()))
            toast(if (CarLink.connected) "Đã gửi" else "Xe chưa nối: tin sẽ gửi nếu xe nối trong 2 phút tới")
        })
        col.addView(button("Đổi mã ghép nối") {
            AlertDialog.Builder(this).setMessage("Đổi mã thì phải nhập lại mã mới trên màn xe. Đổi?")
                .setPositiveButton("Đổi") { _, _ -> prefs.newLinkCode(); showCode(); CarLink.restart(); refresh() }
                .setNegativeButton("Thôi", null).show()
        })
    }

    private fun pickApps() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val chosen = prefs.msgApps.toMutableSet()
        // App đang chọn lên đầu, còn lại theo tên.
        val apps = packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.distinct()
            .filter { it != packageName }.map { it to MessageForwarder.appLabel(this, it) }
            .sortedWith(compareByDescending<Pair<String, String>> { it.first in chosen }.thenBy { it.second.lowercase() })
        AlertDialog.Builder(this).setTitle("App được đọc trên xe")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), BooleanArray(apps.size) { apps[it].first in chosen }) { _, i, on ->
                if (on) chosen.add(apps[i].first) else chosen.remove(apps[i].first)
            }
            .setPositiveButton("Lưu") { _, _ -> prefs.msgApps = chosen }
            .setNegativeButton("Thôi", null).show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun refresh() {
        val notif = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        val bt = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val zaloInstalled = try { packageManager.getPackageInfo("com.zing.zalo", 0); true } catch (_: Exception) { false }
        fun ok(b: Boolean) = if (b) "✓" else "✗"
        status.text = buildString {
            appendLine()
            appendLine("${ok(notif)} Quyền đọc thông báo${if (notif && !ZaloListener.connected) " (đang chờ nối)" else ""}")
            appendLine("${ok(bt)} Quyền Bluetooth")
            appendLine("${ok(battery)} Không bị tối ưu pin")
            appendLine("${ok(zaloInstalled)} Có cài Zalo")
            appendLine()
            appendLine("Đọc tin trên xe: ${CarLink.statusText()}")
            appendLine("Zalo: ${stateName(CallBridge.zaloState)}   Đang báo xe: ${stateName(CallBridge.bridged)}" +
                if (CallBridge.isTesting()) " (thử)" else "")
        }
        log.text = EventLog.tail(120)
    }

    private fun stateName(s: com.fytcan.zalobt.core.CallState) = when (s) {
        com.fytcan.zalobt.core.CallState.NONE -> "không gọi"
        com.fytcan.zalobt.core.CallState.RINGING -> "đổ chuông"
        com.fytcan.zalobt.core.CallState.DIALING -> "đang gọi đi"
        com.fytcan.zalobt.core.CallState.ACTIVE -> "đang nói"
    }

    private fun shareLog() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Nhật ký Zalo qua xe")
            putExtra(Intent.EXTRA_TEXT, EventLog.text(90_000))
        }
        startActivity(Intent.createChooser(i, "Chia sẻ nhật ký"))
    }

    private fun openXiaomiAutostart() {
        val tries = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.miui.securitycenter", "com.miui.appmanager.ApplicationsDetailsActivity"),
        )
        for (c in tries) {
            try {
                startActivity(Intent().setComponent(c).putExtra("package_name", packageName))
                return
            } catch (_: Exception) {
            }
        }
        openAppDetails()
    }

    private fun openAppDetails() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 8, 0, 8)
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun check(label: String, value: Boolean, onSet: (Boolean) -> Unit) = CheckBox(this).apply {
        text = label
        isChecked = value
        setOnCheckedChangeListener { _, v -> onSet(v) }
    }
}
