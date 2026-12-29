package com.fytcan.zalobt

import android.content.Context
import com.fytcan.zalobt.core.link.LinkSpec

/** Cài đặt của app (SharedPreferences). */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Báo cho xe cả lúc Zalo đang đổ chuông (xe hiện cuộc gọi đến, bấm nghe trên xe được). */
    var bridgeRinging: Boolean
        get() = sp.getBoolean("bridgeRinging", true)
        set(v) = sp.edit().putBoolean("bridgeRinging", v).apply()

    /** Ép đường tiếng thoại sang Bluetooth (xe) khi đang gọi. */
    var forceBluetooth: Boolean
        get() = sp.getBoolean("forceBluetooth", true)
        set(v) = sp.edit().putBoolean("forceBluetooth", v).apply()

    /** Tắt hẳn: không báo cuộc gọi nào cho xe. */
    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /**
     * Giữ cuộc gọi trên xe ở trạng thái "đang gọi đi", không chuyển sang "đang nói".
     * Thử thật 2026-12-10: khi cuộc gọi tự quản lý chuyển sang đang nói, Zalo tự ngắt cuộc gọi của nó.
     */
    var holdDialing: Boolean
        get() = sp.getBoolean("holdDialing", true)
        set(v) = sp.edit().putBoolean("holdDialing", v).apply()

    /**
     * Cách báo xe. true: chỉ mở kênh thoại Bluetooth (SCO) khi Zalo đang gọi, không tạo cuộc gọi nào
     * (Zalo tự cúp khi thấy cuộc gọi tự quản lý, thử thật 2026-12-10). false: tạo cuộc gọi tự quản lý.
     */
    var scoOnly: Boolean
        get() = sp.getBoolean("scoOnly", true)
        set(v) = sp.edit().putBoolean("scoOnly", v).apply()

    /** Trong cách "chỉ mở kênh thoại": bật nhận giọng nói Bluetooth để xe chịu phát tiếng. */
    var voiceRecognition: Boolean
        get() = sp.getBoolean("voiceRecognition", false)   // 2026-12-29: không cần, xe tự ra tiếng khi DoorAlert chuyển nguồn
        set(v) = sp.edit().putBoolean("voiceRecognition", v).apply()

    /** Số gửi sang xe thay cho tên (chỉ chữ số). */
    var carNumber: String
        get() = sp.getString("carNumber", DEFAULT_NUMBER) ?: DEFAULT_NUMBER
        set(v) = sp.edit().putString("carNumber", v.filter { it.isDigit() }.ifEmpty { DEFAULT_NUMBER }).apply()

    /** Gửi tin nhắn sang DoorAlert trên màn xe để đọc. Mặc định tắt: chỉ chạy khi người dùng bật. */
    var msgEnabled: Boolean
        get() = sp.getBoolean("msgEnabled", false)
        set(v) = sp.edit().putBoolean("msgEnabled", v).apply()

    /** Có cần kết nối với màn xe không (đọc tin hoặc cuộc gọi Zalo trên màn). */
    val linkWanted: Boolean get() = msgEnabled || enabled

    /** Đã chạy xong trình thiết lập từng bước. */
    var setupDone: Boolean
        get() = sp.getBoolean("setupDone", false)
        set(v) = sp.edit().putBoolean("setupDone", v).apply()

    /** App được đọc tin (tên gói). */
    var msgApps: Set<String>
        get() = sp.getStringSet("msgApps", null)?.toSet() ?: DEFAULT_APPS
        set(v) = sp.edit().putStringSet("msgApps", v).apply()

    /** Mã ghép nối 12 số, nhập một lần trên màn xe. */
    val linkCode: String
        get() = sp.getString("linkCode", null) ?: newLinkCode()

    fun newLinkCode(): String = LinkSpec.newCode().also { sp.edit().putString("linkCode", it).commit() }

    companion object {
        val DEFAULT_APPS = setOf("com.zing.zalo", "com.facebook.orca", "com.google.android.apps.messaging", "com.android.mms",
            "com.whatsapp", "org.telegram.messenger", "com.viber.voip")
        const val DEFAULT_NUMBER = "0999999999"
    }
}
