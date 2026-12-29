package com.fytcan.zalobt

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder

/** Dịch vụ nền có thông báo thường trực: để HyperOS không tắt đường gửi tin sang xe. */
class LinkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Kết nối với xe", NotificationManager.IMPORTANCE_LOW))
        try {
            startForeground(ID, notification(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            running = true
        } catch (e: Exception) {
            EventLog.add("Không giữ được dịch vụ nền: $e")
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "car_link"
        private const val ID = 11
        @Volatile private var running = false

        /** Chạy hoặc dừng theo cài đặt. Không có dịch vụ này thì tin vẫn gửi được khi quyền đọc thông báo còn nối. */
        fun sync(ctx: Context) {
            val want = Prefs(ctx).linkWanted &&
                ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            val i = Intent(ctx, LinkService::class.java)
            if (want && !running) {
                // Android không cho bật dịch vụ từ nền nếu app còn bị tối ưu pin: bỏ qua, mở app là bật lại.
                runCatching { ctx.startForegroundService(i) }.onFailure { EventLog.add("Chưa bật được dịch vụ nền: ${it.message}") }
            } else if (!want && running) ctx.stopService(i)
        }

        fun refresh(ctx: Context) {
            if (running) runCatching { ctx.getSystemService(NotificationManager::class.java).notify(ID, notification(ctx)) }
        }

        private fun notification(ctx: Context): Notification = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Đọc tin nhắn trên xe")
            .setContentText(CarLink.statusText().replaceFirstChar { it.uppercase() })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
    }
}
