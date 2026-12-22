package com.fytcan.zalobt.core

/** Một dòng trong thông báo kiểu hội thoại (MessagingStyle). [sender] null = chính chủ máy nhắn. */
data class ChatMsg(val sender: String?, val text: String, val timeMs: Long)

/** Bản tóm tắt một thông báo tin nhắn (không phụ thuộc Android). */
data class MsgNotif(
    val packageName: String,
    val key: String,
    val category: String?,
    val title: String?,
    val conversationTitle: String?,
    val isGroup: Boolean,
    val text: String?,
    val bigText: String?,
    val ongoing: Boolean,
    val groupSummary: Boolean,
    val isCall: Boolean,
    val whenMs: Long,
    val messages: List<ChatMsg>,
)

/** Tin rút ra được để gửi sang xe. */
data class OutMsg(val sender: String, val group: String, val text: String, val timeMs: Long)

/**
 * Lọc thông báo thành tin mới CÓ NỘI DUNG:
 * - bỏ cuộc gọi, thông báo thường trực (đang phát nhạc, đang tải), thông báo gộp nhóm, tiến trình;
 * - bỏ tin bị ẩn nội dung ("Bạn có tin nhắn mới") và tin chỉ là ảnh / nhãn dán;
 * - app cập nhật lại cùng thông báo thì không gửi lại tin cũ.
 */
class MessageFilter {
    /** Lý do bỏ qua lần gần nhất (ghi nhật ký để dò lỗi, không chứa nội dung tin). */
    var lastReason: String = ""
        private set

    /** Hội thoại → thời điểm tin mới nhất đã xét. */
    private val lastTime = LruMap<String, Long>(300)
    /** Tin thường (không phải MessagingStyle) đã gửi: nội dung → (when của thông báo, lúc nhận). */
    private val sentPlain = LruMap<String, Pair<Long, Long>>(300)

    /** Thông báo đã có sẵn lúc app vừa chạy: đánh dấu là cũ, không đọc. */
    fun prime(n: MsgNotif, nowMs: Long) { accept(n, nowMs) }

    fun accept(n: MsgNotif, nowMs: Long): List<OutMsg> {
        lastReason = when {
            n.isCall || n.category == "call" || n.category == "missed_call" -> "cuộc gọi"
            n.ongoing -> "thường trực"
            n.groupSummary -> "thông báo gộp"
            n.category in SKIP_CATEGORIES -> "loại ${n.category}"
            else -> ""
        }
        if (lastReason.isNotEmpty()) return emptyList()
        val out = if (n.messages.any { it.sender != null }) fromChat(n, nowMs) else fromPlain(n, nowMs)
        if (out.isEmpty() && lastReason.isEmpty()) lastReason = "không có tin mới"
        return out
    }

    private fun fromChat(n: MsgNotif, now: Long): List<OutMsg> {
        val conv = n.packageName + "|" + n.key
        val known = lastTime[conv]
        val newest = n.messages.maxOf { it.timeMs }
        // Lần đầu thấy hội thoại: thông báo có thể kèm cả tin cũ, chỉ lấy tin trong 1 phút gần nhất.
        val fresh = if (known != null) n.messages.filter { it.timeMs > known }
        else n.messages.filter { it.timeMs > now - FIRST_WINDOW_MS }.ifEmpty { listOf(n.messages.last()) }
        lastTime[conv] = maxOf(newest, known ?: 0)
        val group = if (n.isGroup || !n.conversationTitle.isNullOrBlank())
            cleanTitle(n.conversationTitle ?: n.title.orEmpty()) else ""
        return fresh.filter { it.sender != null && usable(it.text) }.map {
            val s = cleanTitle(it.sender!!)
            OutMsg(s, if (group == s) "" else group, it.text.trim(), it.timeMs)
        }
    }

    private fun fromPlain(n: MsgNotif, now: Long): List<OutMsg> {
        // Có tin nhưng tất cả là của chính mình (vừa trả lời): không đọc.
        if (n.messages.isNotEmpty()) { lastReason = "tin của mình"; return emptyList() }
        val short = n.text?.trim().orEmpty()
        val big = n.bigText?.trim().orEmpty()
        val text = if (big.length > short.length) big else short
        if (!usable(text)) return emptyList()
        val title = cleanTitle(n.title.orEmpty())
        val id = "${n.packageName}|$title|$text"
        val prev = sentPlain[id]
        sentPlain[id] = n.whenMs to now
        if (prev != null && (prev.first == n.whenMs || now - prev.second < REPOST_MS)) { lastReason = "đã gửi"; return emptyList() }
        return listOf(OutMsg(title, "", text, n.whenMs.takeIf { it > 0 } ?: now))
    }

    private fun usable(text: String): Boolean {
        val t = text.trim().lowercase().trimEnd('.', '!', '…')
        lastReason = when {
            t.none { it.isLetterOrDigit() } -> "không có chữ"
            HIDDEN.any { it.matches(t) } -> "nội dung bị ẩn"
            MEDIA_ONLY.any { it.matches(t) } -> "chỉ là ảnh/nhãn dán"
            else -> return true
        }
        return false
    }

    companion object {
        private const val FIRST_WINDOW_MS = 60_000L
        private const val REPOST_MS = 10_000L
        private val SKIP_CATEGORIES = setOf("transport", "progress", "service", "sys", "alarm", "navigation", "stopwatch", "location_sharing")

        /** "Lan (3 tin nhắn)", "Lan: 2 new messages" → "Lan". */
        private val COUNT = Regex("""\s*[(:]\s*\d+\s*(tin nhắn|tin|new messages?|messages?)[^)]*\)?\s*$""", RegexOption.IGNORE_CASE)

        fun cleanTitle(s: String): String = COUNT.replace(s, "").trim()

        private val HIDDEN = listOf(
            Regex("""(bạn )?(vừa )?(có|nhận được) (\d+ |một )?(tin nhắn|thông báo)( mới)?( chưa đọc)?"""),
            Regex("""\d+ (tin nhắn|thông báo)( mới| chưa đọc)?"""),
            Regex("""tin nhắn mới|thông báo mới"""),
            Regex("""(you have )?(a |\d+ )?new (messages?|notifications?)"""),
            Regex("""\d+ (unread )?messages?"""),
            Regex("""(đã ẩn nội dung|nội dung (đã )?bị ẩn|đã ẩn nội dung nhạy cảm|sensitive notification content hidden|content hidden)( thông báo| nhạy cảm)?"""),
        )

        private const val THING = """(hình ảnh|ảnh|hình|video|sticker|nhãn dán|gif|ảnh gif|tin nhắn thoại|tin thoại|file|tệp|tệp tin|photo|image|voice message|attachment)"""
        private val MEDIA_ONLY = listOf(
            Regex("""[\[(]\s*$THING\s*[\])]"""),
            Regex(THING),
            Regex("""(.{1,40} )?(đã |vừa )?gửi (cho bạn )?(một |\d+ )?$THING( cho bạn)?"""),
            Regex("""(.{1,40} )?sent (you )?(a |an |\d+ )?${THING}s?"""),
        )
    }

    private class LruMap<K, V>(private val max: Int) : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
    }
}

/**
 * Tin chờ gửi: giữ khi xe chưa nối hoặc đang gọi điện, quá [keepMs] thì bỏ
 * (lên xe không phải nghe lại tin của cả buổi).
 */
class Outbox<T>(private val keepMs: Long = 2 * 60_000L, private val max: Int = 10) {
    private val items = ArrayDeque<Pair<T, Long>>()

    @Synchronized fun add(m: T, nowMs: Long) {
        items.addLast(m to nowMs)
        while (items.size > max) items.removeFirst()
    }

    /**
     * Gửi lần lượt tin còn hạn và còn được phép ([allowed]). [send] trả false (mất kết nối) thì dừng,
     * tin đó về lại đầu hàng với giờ cũ: nối lại nhiều lần cũng không giữ tin quá hạn.
     */
    fun drain(nowMs: () -> Long, allowed: (T) -> Boolean, send: (T) -> Boolean) {
        while (true) {
            val e = synchronized(this) { items.removeFirstOrNull() } ?: return
            if (nowMs() - e.second > keepMs || !allowed(e.first)) continue
            if (!send(e.first)) {
                synchronized(this) { items.addFirst(e); while (items.size > max) items.removeFirst() }
                return
            }
        }
    }
}
