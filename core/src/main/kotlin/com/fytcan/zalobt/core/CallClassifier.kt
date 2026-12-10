package com.fytcan.zalobt.core

/**
 * Trạng thái cuộc gọi Zalo đoán từ thông báo của Zalo.
 */
enum class CallState { NONE, RINGING, DIALING, ACTIVE }

/** Loại nút trên thông báo cuộc gọi. */
enum class ActionKind { ANSWER, DECLINE, HANGUP, OTHER }

/**
 * Bản tóm tắt một thông báo (không phụ thuộc Android) để phân loại và để ghi log.
 * callType: giá trị "android.callType" của Notification.CallStyle (1 = đến, 2 = đang gọi, 3 = sàng lọc), 0 nếu không có.
 */
data class NotifInfo(
    val packageName: String,
    val category: String?,
    val channelId: String?,
    val template: String?,
    val callType: Int,
    val ongoing: Boolean,
    val usesChronometer: Boolean,
    val title: String?,
    val text: String?,
    val actionTitles: List<String>,
)

object CallClassifier {
    val ZALO_PACKAGES = setOf("com.zing.zalo")

    private val ANSWER_WORDS = listOf("trả lời", "nghe", "chấp nhận", "answer", "accept", "pick up")
    private val DECLINE_WORDS = listOf("từ chối", "decline", "reject", "dismiss")
    private val HANGUP_WORDS = listOf("kết thúc", "gác máy", "cúp máy", "hủy", "huỷ", "end", "hang up", "cancel")
    private val DIALING_WORDS = listOf("đang gọi", "đang đổ chuông", "đang kết nối", "calling", "ringing", "connecting")
    private val INCOMING_WORDS = listOf("cuộc gọi đến", "đang gọi cho bạn", "gọi thoại đến", "gọi video đến", "incoming")

    fun classifyAction(title: String): ActionKind {
        val t = title.trim().lowercase()
        // Xét "từ chối" trước, "kết thúc" sau cùng (vì "hủy" có thể nằm trong chữ khác).
        return when {
            DECLINE_WORDS.any { t.contains(it) } -> ActionKind.DECLINE
            ANSWER_WORDS.any { t.contains(it) } -> ActionKind.ANSWER
            HANGUP_WORDS.any { t.contains(it) } -> ActionKind.HANGUP
            else -> ActionKind.OTHER
        }
    }

    /** Thông báo có phải thông báo cuộc gọi Zalo không. */
    fun isCallNotification(n: NotifInfo): Boolean {
        if (n.packageName !in ZALO_PACKAGES) return false
        if (n.callType > 0) return true
        val hasAnswer = n.actionTitles.any { classifyAction(it) == ActionKind.ANSWER }
        // Thông báo cuộc gọi nhỡ cũng có thể mang loại "call" nhưng không "ongoing": bỏ qua.
        if (n.category == "call") return n.ongoing || hasAnswer
        if (n.template?.contains("CallStyle") == true) return true
        if (n.channelId?.lowercase()?.contains("call") == true && n.ongoing) return true
        return false
    }

    fun classify(n: NotifInfo): CallState {
        if (!isCallNotification(n)) return CallState.NONE
        when (n.callType) {
            1 -> return CallState.RINGING
            // Zalo: callType 2 + "Calling..." cho cả lúc gọi đi lẫn lúc đã nối máy (kiểm trên máy thật
            // 2026-12-10), nên coi là đang gọi. Tiếng chờ cũng nên ra loa xe.
            2 -> return CallState.ACTIVE
        }
        val kinds = n.actionTitles.map { classifyAction(it) }
        if (ActionKind.ANSWER in kinds) return CallState.RINGING
        if (n.usesChronometer) return CallState.ACTIVE
        return guessFromText(n) ?: CallState.ACTIVE
    }

    private fun guessFromText(n: NotifInfo): CallState? {
        val s = listOfNotNull(n.title, n.text).joinToString(" ").lowercase()
        if (INCOMING_WORDS.any { s.contains(it) }) return CallState.RINGING
        if (DIALING_WORDS.any { s.contains(it) }) return CallState.DIALING
        return null
    }

    /** Tên người gọi để hiện lên màn xe. */
    fun callerName(n: NotifInfo): String {
        val t = n.title?.trim().orEmpty()
        return t.ifEmpty { "Zalo" }
    }
}
