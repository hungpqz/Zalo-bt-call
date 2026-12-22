package com.fytcan.zalobt

import android.app.Notification
import android.app.Person
import android.content.Context
import android.service.notification.StatusBarNotification
import com.fytcan.zalobt.core.ChatMsg
import com.fytcan.zalobt.core.MessageFilter
import com.fytcan.zalobt.core.MsgNotif
import com.fytcan.zalobt.core.link.LinkMessage
import java.util.UUID

/** Thông báo của các app đã chọn → tin mới có nội dung → gửi sang xe. Nhật ký không ghi nội dung tin. */
class MessageForwarder(private val ctx: Context) {
    private val filter = MessageFilter()
    private val prefs = Prefs(ctx)

    fun prime(sbn: StatusBarNotification) {
        if (wanted(sbn)) filter.prime(read(sbn, false, emptyList()), System.currentTimeMillis())
    }

    fun onPosted(sbn: StatusBarNotification, isCall: Boolean, active: () -> List<StatusBarNotification>) {
        if (!wanted(sbn)) return
        val out = filter.accept(read(sbn, isCall, active()), System.currentTimeMillis())
        val label = appLabel(ctx, sbn.packageName)
        if (out.isEmpty()) {
            EventLog.add("Tin $label: bỏ qua (${filter.lastReason})")
            return
        }
        for (m in out) {
            CarLink.send(LinkMessage.Note(UUID.randomUUID().toString(), label, sbn.packageName, m.sender, m.group, m.text, m.timeMs))
        }
        EventLog.add("Tin $label: ${out.size} tin, dài ${out.sumOf { it.text.length }} chữ" +
            if (CarLink.connected) ", gửi sang xe" else ", xe chưa nối")
    }

    private fun wanted(sbn: StatusBarNotification) =
        sbn.packageName != ctx.packageName && prefs.msgEnabled && sbn.packageName in prefs.msgApps

    private fun read(sbn: StatusBarNotification, isCall: Boolean, active: List<StatusBarNotification>): MsgNotif {
        val n = sbn.notification
        val ex = n.extras
        @Suppress("DEPRECATION")
        val me = ex.getParcelable<Person>(Notification.EXTRA_MESSAGING_PERSON)?.name?.toString()
        @Suppress("DEPRECATION")
        val msgs = Notification.MessagingStyle.Message.getMessagesFromBundleArray(ex.getParcelableArray(Notification.EXTRA_MESSAGES))
            .map { m -> ChatMsg(m.senderPerson?.name?.toString()?.takeIf { it != me }, m.text?.toString().orEmpty(), m.timestamp) }
        // Có app chỉ đăng đúng một thông báo "gộp" mà không có thông báo con: khi đó vẫn phải đọc.
        val summary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0 &&
            active.any { it.key != sbn.key && it.packageName == sbn.packageName && it.groupKey == sbn.groupKey }
        return MsgNotif(
            packageName = sbn.packageName,
            key = sbn.key,
            category = n.category,
            title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            conversationTitle = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            isGroup = ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false),
            text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            ongoing = sbn.isOngoing || (n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            groupSummary = summary,
            isCall = isCall,
            whenMs = n.`when`,
            messages = msgs,
        )
    }

    companion object {
        fun appLabel(ctx: Context, pkg: String): String = runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))
    }
}
