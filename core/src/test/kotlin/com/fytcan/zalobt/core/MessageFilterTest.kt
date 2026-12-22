package com.fytcan.zalobt.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFilterTest {
    private val now = 1_000_000_000L
    private fun plain(text: String?, title: String = "Lan", at: Long = now, big: String? = null, category: String? = "msg") = MsgNotif(
        "com.zing.zalo", "k1", category, title, null, false, text, big, false, false, false, at, emptyList())
    private fun chat(vararg m: ChatMsg, conv: String? = null) =
        plain("x").copy(conversationTitle = conv, isGroup = conv != null, messages = m.toList())

    @Test fun tinThuong() {
        val f = MessageFilter()
        assertEquals(listOf(OutMsg("Lan", "", "Về chưa?", now)), f.accept(plain("Về chưa?", title = "Lan (2 tin nhắn)"), now))
        // App cập nhật lại cùng thông báo: không đọc lại.
        assertTrue(f.accept(plain("Về chưa?"), now + 60_000).isEmpty())
        // Người đó nhắn lại đúng câu cũ sau 1 phút: vẫn đọc.
        assertEquals(1, f.accept(plain("Về chưa?", at = now + 90_000), now + 90_000).size)
    }

    @Test fun layNoiDungDayDuHon() {
        assertEquals("Mai họp lúc 8 giờ ở phòng A", MessageFilter().accept(plain("Mai họp…", big = "Mai họp lúc 8 giờ ở phòng A"), now)[0].text)
    }

    @Test fun khongCoNoiDung() {
        val f = MessageFilter()
        for (t in listOf(null, "", "😀", "Bạn có tin nhắn mới", "Bạn có 3 tin nhắn mới", "3 tin nhắn mới", "New message",
            "Đã ẩn nội dung nhạy cảm", "Sensitive notification content hidden", "[Hình ảnh]", "Lan đã gửi một ảnh", "Đã gửi 2 ảnh", "[Sticker]", "Lan sent a photo"))
            assertTrue("phải bỏ: $t", f.accept(plain(t), now).isEmpty())
    }

    @Test fun cauThatKhongBiBoNham() {
        for (t in listOf("Em gửi ảnh cho anh rồi nhé", "Có tin nhắn mới từ sếp, xem đi", "Gửi file báo cáo trước 5 giờ", "3 tin nhắn hôm qua sao không trả lời"))
            assertEquals("bị bỏ nhầm: $t", 1, MessageFilter().accept(plain(t), now).size)
    }

    @Test fun khongPhaiTinNhan() {
        val f = MessageFilter()
        assertTrue(f.accept(plain("Đang gọi").copy(isCall = true), now).isEmpty())
        assertTrue(f.accept(plain("Đang tải 40%").copy(ongoing = true), now).isEmpty())
        assertTrue(f.accept(plain("Lan: hi").copy(groupSummary = true), now).isEmpty())
        assertTrue(f.accept(plain("Bài hát", category = "transport"), now).isEmpty())
    }

    @Test fun hoiThoaiChiLayTinMoi() {
        val f = MessageFilter()
        val a = ChatMsg("Lan", "một", now - 500_000)
        val b = ChatMsg("Lan", "hai", now - 100)
        assertEquals(listOf("hai"), f.accept(chat(a, b), now).map { it.text })
        assertTrue(f.accept(chat(a, b), now).isEmpty())
        val c = ChatMsg("Nam", "ba", now + 5_000)
        assertEquals(listOf(OutMsg("Nam", "Gia đình", "ba", now + 5_000)), f.accept(chat(a, b, c, conv = "Gia đình"), now + 5_000))
    }

    @Test fun khongDocTinCuaMinh() {
        val f = MessageFilter()
        f.accept(chat(ChatMsg("Lan", "một", now)), now)
        assertTrue(f.accept(chat(ChatMsg("Lan", "một", now), ChatMsg(null, "ừ", now + 10)), now + 10).isEmpty())
        assertTrue(f.accept(chat(ChatMsg(null, "ừ", now + 20)), now + 20).isEmpty())
    }

    @Test fun thongBaoCoSanThiKhongDoc() {
        val f = MessageFilter()
        f.prime(plain("cũ"), now)
        f.prime(chat(ChatMsg("Lan", "cũ", now)), now)
        assertTrue(f.accept(plain("cũ"), now + 60_000).isEmpty())
        assertEquals(1, f.accept(chat(ChatMsg("Lan", "cũ", now), ChatMsg("Lan", "mới", now + 9)), now + 9).size)
    }

    private fun Outbox<String>.take(now: Long, ok: Boolean = true, allowed: (String) -> Boolean = { true }): List<String> {
        val out = ArrayList<String>()
        drain({ now }, allowed) { out += it; ok }
        return out
    }

    @Test fun hopThuDi() {
        val o = Outbox<String>(keepMs = 1_000, max = 2)
        o.add("a", 0); o.add("b", 0); o.add("c", 500)
        assertEquals(listOf("b", "c"), o.take(900))
        assertTrue(o.take(900).isEmpty())
        o.add("d", 0); assertTrue(o.take(2_000).isEmpty())
    }

    @Test fun guiHongThiGiuGioCu() {
        val o = Outbox<String>(keepMs = 1_000)
        o.add("a", 0); o.add("b", 500)
        assertEquals(listOf("a"), o.take(900, ok = false))   // hỏng: dừng ở tin đầu
        assertEquals(listOf("b"), o.take(1_400))             // "a" đã quá hạn tính từ lúc nhận
    }

    @Test fun appBiBoChonThiKhongGui() {
        val o = Outbox<String>()
        o.add("zalo", 0); o.add("sms", 0)
        assertEquals(listOf("sms"), o.take(10) { it != "zalo" })
    }
}
