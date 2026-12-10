package com.fytcan.zalobt

import android.app.Notification
import android.app.PendingIntent
import android.media.AudioManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.fytcan.zalobt.core.ActionKind
import com.fytcan.zalobt.core.CallClassifier
import com.fytcan.zalobt.core.CallState
import com.fytcan.zalobt.core.NotifInfo

/** Đọc thông báo của Zalo để biết đang đổ chuông, đang gọi đi, đang nói hay đã gác. */
class ZaloListener : NotificationListenerService() {

    private val modeListener = AudioManager.OnModeChangedListener { CallBridge.onAudioModeChanged(it) }
    private var lastLogged = HashMap<String, String>()

    override fun onListenerConnected() {
        EventLog.add("Đã nối quyền đọc thông báo")
        connected = true
        getSystemService(AudioManager::class.java).addOnModeChangedListener(mainExecutor, modeListener)
        CallBridge.clearCalls()
        try {
            activeNotifications?.forEach { handle(it) }
        } catch (e: Exception) {
            EventLog.add("LỖI đọc thông báo hiện có: $e")
        }
    }

    override fun onListenerDisconnected() {
        EventLog.add("Mất quyền đọc thông báo")
        connected = false
        try { getSystemService(AudioManager::class.java).removeOnModeChangedListener(modeListener) } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 24) requestRebind(android.content.ComponentName(this, ZaloListener::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in CallClassifier.ZALO_PACKAGES) return
        lastLogged.remove(sbn.key)
        CallBridge.updateCall(sbn.key, null)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName !in CallClassifier.ZALO_PACKAGES) return
        val n = sbn.notification
        val ex = n.extras
        val actions = n.actions?.toList().orEmpty()
        val info = NotifInfo(
            packageName = sbn.packageName,
            category = n.category,
            channelId = n.channelId,
            template = ex.getString(Notification.EXTRA_TEMPLATE),
            callType = ex.getInt("android.callType", 0),
            ongoing = sbn.isOngoing || (n.flags and Notification.FLAG_ONGOING_EVENT) != 0,
            usesChronometer = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false),
            title = (ex.getCharSequence(Notification.EXTRA_TITLE)
                ?: ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))?.toString(),
            text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            actionTitles = actions.map { it.title?.toString().orEmpty() },
        )
        val state = CallClassifier.classify(info)

        // Ghi lại mọi thông báo Zalo (khi nội dung đổi) để dò lỗi nhận dạng.
        val summary = "cat=${info.category} kênh=${info.channelId} mẫu=${info.template} callType=${info.callType} " +
            "ongoing=${info.ongoing} đồngHồ=${info.usesChronometer} tiêuĐề=${info.title} nộiDung=${info.text} " +
            "nút=${info.actionTitles} => $state"
        if (lastLogged[sbn.key] != summary) {
            lastLogged[sbn.key] = summary
            EventLog.add("Thông báo Zalo: $summary")
        }

        if (state == CallState.NONE) {
            CallBridge.updateCall(sbn.key, null)
            return
        }
        fun pick(kind: ActionKind): PendingIntent? =
            actions.firstOrNull { CallClassifier.classifyAction(it.title?.toString().orEmpty()) == kind }?.actionIntent
        @Suppress("DEPRECATION")
        val call = ZaloCall(
            info = info,
            state = state,
            answer = ex.getParcelable<PendingIntent>("android.answerIntent") ?: pick(ActionKind.ANSWER),
            decline = ex.getParcelable<PendingIntent>("android.declineIntent") ?: pick(ActionKind.DECLINE),
            hangup = ex.getParcelable<PendingIntent>("android.hangUpIntent") ?: pick(ActionKind.HANGUP),
        )
        CallBridge.updateCall(sbn.key, call)
    }

    companion object {
        @Volatile var connected = false
    }
}
