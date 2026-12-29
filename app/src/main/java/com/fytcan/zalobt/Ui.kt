package com.fytcan.zalobt

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat

/** Màu và khối giao diện dùng chung (View thường, không Compose). Nền tối, thẻ bo góc, nút to. */
object Ui {
    const val BG = 0xFF0E141B.toInt()
    const val CARD = 0xFF17212B.toInt()
    const val EDGE = 0xFF243241.toInt()
    const val HI = 0xFFF1F5F9.toInt()
    const val LO = 0xFF94A3B8.toInt()
    const val ACCENT = 0xFF22D3EE.toInt()
    const val OK = 0xFF4ADE80.toInt()
    const val BAD = 0xFFF87171.toInt()
    const val WARN = 0xFFFBBF24.toInt()

    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    /** Khung cuộn toàn màn, trả về cột bên trong. */
    fun page(a: Activity): LinearLayout {
        a.window.statusBarColor = BG
        a.window.navigationBarColor = BG
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 18), dp(a, 18), dp(a, 18), dp(a, 28))
        }
        a.setContentView(ScrollView(a).apply { setBackgroundColor(BG); addView(col) })
        return col
    }

    fun text(c: Context, s: CharSequence, size: Float = 15f, color: Int = HI, bold: Boolean = false) = TextView(c).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.15f)
    }

    fun title(c: Context, s: String) = text(c, s, 26f, HI, bold = true).apply { setPadding(0, 0, 0, dp(c, 4)) }
    fun label(c: Context, s: String) = text(c, s.uppercase(), 12f, LO, bold = true).apply {
        letterSpacing = 0.08f; setPadding(dp(c, 4), dp(c, 18), 0, dp(c, 8))
    }

    fun card(c: Context, vararg views: View) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
        background = GradientDrawable().apply { setColor(CARD); cornerRadius = dp(c, 18).toFloat(); setStroke(dp(c, 1), EDGE) }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(c, 10) }
        views.forEach { addView(it) }
    }

    /** Nút to: [primary] = nền xanh, còn lại viền. */
    fun button(c: Context, s: String, primary: Boolean = false, onClick: () -> Unit) = TextView(c).apply {
        text = s; textSize = 16f; gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (primary) BG else HI)
        setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
        background = GradientDrawable().apply {
            cornerRadius = dp(c, 14).toFloat()
            if (primary) setColor(ACCENT) else { setColor(Color.TRANSPARENT); setStroke(dp(c, 1), EDGE) }
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(c, 8) }
        setOnClickListener { onClick() }
    }

    /** Dòng công tắc: tiêu đề + mô tả + Switch. */
    fun switchRow(c: Context, titleText: String, sub: String?, value: Boolean, onSet: (Boolean) -> Unit): View {
        val sw = Switch(c).apply { isChecked = value; setOnCheckedChangeListener { _, v -> onSet(v) } }
        val texts = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(text(c, titleText, 16f, HI, bold = true))
            if (sub != null) addView(text(c, sub, 13f, LO))
        }
        return LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(c, 6), 0, dp(c, 6))
            addView(texts); addView(sw)
            setOnClickListener { sw.toggle() }
        }
    }

    /** Dòng trạng thái: chấm màu + chữ. */
    fun statusRow(c: Context, ok: Boolean?, s: String) = text(c, "", 15f).apply {
        val dot = when (ok) { true -> "●  "; false -> "●  "; null -> "○  " }
        val col = when (ok) { true -> OK; false -> BAD; null -> WARN }
        text = android.text.SpannableString(dot + s).apply {
            setSpan(android.text.style.ForegroundColorSpan(col), 0, 1, 0)
        }
        setPadding(0, dp(c, 3), 0, dp(c, 3))
    }

    // ---------- Kiểm tra quyền ----------

    fun notifOk(c: Context) = NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)
    fun btOk(c: Context) = c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
        c.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
    fun batteryOk(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
    fun overlayOk(c: Context) = Settings.canDrawOverlays(c)
    fun zaloInstalled(c: Context) = runCatching { c.packageManager.getPackageInfo("com.zing.zalo", 0) }.isSuccess

    // ---------- Mở trang cài đặt ----------

    fun openNotif(a: Activity) = runCatching { a.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    fun askBluetooth(a: Activity) = a.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.POST_NOTIFICATIONS), 1)
    fun openBattery(a: Activity) {
        runCatching { a.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${a.packageName}"))) }
            .onFailure { openAppDetails(a) }
    }
    fun openOverlay(a: Activity) = runCatching {
        a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${a.packageName}")))
    }
    fun openXiaomiAutostart(a: Activity) {
        val tries = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.miui.securitycenter", "com.miui.appmanager.ApplicationsDetailsActivity"),
        )
        for (cn in tries) if (runCatching { a.startActivity(Intent().setComponent(cn).putExtra("package_name", a.packageName)) }.isSuccess) return
        openAppDetails(a)
    }
    fun openAppDetails(a: Activity) = runCatching {
        a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.packageName}")))
    }

    /** Cho xe tìm thấy điện thoại qua Bluetooth 2 phút (lần đầu ghép nối). */
    fun discoverable(a: Activity) {
        if (!btOk(a)) { askBluetooth(a); return }
        runCatching {
            a.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        }.onFailure { EventLog.add("Không bật được chế độ cho tìm thấy: $it") }
    }

    /** Chọn app được đọc tin trên xe. */
    fun pickApps(a: Activity, prefs: Prefs) {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val chosen = prefs.msgApps.toMutableSet()
        val apps = a.packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.distinct()
            .filter { it != a.packageName }.map { it to MessageForwarder.appLabel(a, it) }
            .sortedWith(compareByDescending<Pair<String, String>> { it.first in chosen }.thenBy { it.second.lowercase() })
        AlertDialog.Builder(a).setTitle("App được đọc trên xe")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), BooleanArray(apps.size) { apps[it].first in chosen }) { _, i, on ->
                if (on) chosen.add(apps[i].first) else chosen.remove(apps[i].first)
            }
            .setPositiveButton("Lưu") { _, _ -> prefs.msgApps = chosen }
            .setNegativeButton("Thôi", null).show()
    }
}
