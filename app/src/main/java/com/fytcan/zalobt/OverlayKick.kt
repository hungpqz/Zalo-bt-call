package com.fytcan.zalobt

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * Android 14+ chặn app đang chạy nền mở màn hình của app khác. Nút "Trả lời" trên thông báo Zalo mở màn cuộc gọi
 * của Zalo (nút "Gác máy" thì không), nên bấm hộ từ màn xe bị chặn. Cách được phép: app có quyền "hiện trên ứng
 * dụng khác" VÀ đang có một cửa sổ nổi hiện ra. Ở đây hiện một ô 1×1 trong suốt, bấm hộ, rồi gỡ sau 1,5 giây.
 */
object OverlayKick {
    private val main = Handler(Looper.getMainLooper())

    fun allowed(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    /** Chạy [send] trong lúc có cửa sổ nổi (nếu được cấp quyền), không thì chạy luôn. */
    fun run(ctx: Context, send: () -> Unit) {
        if (!allowed(ctx)) { EventLog.add("Chưa cấp quyền hiện trên ứng dụng khác: nút Nghe từ xe có thể bị chặn"); send(); return }
        val wm = ctx.getSystemService(WindowManager::class.java)
        val v = View(ctx)
        val lp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        )
        val added = runCatching { wm.addView(v, lp) }.isSuccess
        main.postDelayed({
            send()
            main.postDelayed({ if (added) runCatching { wm.removeView(v) } }, 1500)
        }, 150)
    }
}
