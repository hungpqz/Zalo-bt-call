package com.fytcan.zalobt.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallClassifierTest {
    private fun n(
        pkg: String = "com.zing.zalo",
        category: String? = "call",
        channel: String? = null,
        template: String? = null,
        callType: Int = 0,
        ongoing: Boolean = true,
        chrono: Boolean = false,
        title: String? = "Minh",
        text: String? = null,
        actions: List<String> = emptyList(),
    ) = NotifInfo(pkg, category, channel, template, callType, ongoing, chrono, title, text, actions)

    @Test fun otherAppIgnored() {
        assertEquals(CallState.NONE, CallClassifier.classify(n(pkg = "com.facebook.orca")))
    }

    @Test fun messageNotificationIgnored() {
        assertFalse(CallClassifier.isCallNotification(n(category = "msg", ongoing = false)))
        assertEquals(CallState.NONE, CallClassifier.classify(n(category = null, channel = "messages")))
    }

    @Test fun missedCallIgnored() {
        assertFalse(CallClassifier.isCallNotification(n(ongoing = false, text = "Cuộc gọi nhỡ", actions = listOf("Gọi lại"))))
        assertTrue(CallClassifier.isCallNotification(n(ongoing = false, actions = listOf("Từ chối", "Trả lời"))))
    }

    @Test fun callChannelOnlyWhenOngoing() {
        assertTrue(CallClassifier.isCallNotification(n(category = null, channel = "zalo_call_channel")))
        assertFalse(CallClassifier.isCallNotification(n(category = null, channel = "missed_call", ongoing = false)))
    }

    @Test fun callStyleTypes() {
        assertEquals(CallState.RINGING, CallClassifier.classify(n(callType = 1)))
        assertEquals(CallState.ACTIVE, CallClassifier.classify(n(callType = 2, chrono = true)))
        assertEquals(CallState.ACTIVE, CallClassifier.classify(n(callType = 2, text = "Calling...")))
    }

    @Test fun realZaloNotifications() {
        // Thông báo thật của Zalo 2026-12-10 (Xiaomi 15T): không ongoing, CallStyle.
        val ring = n(category = "call", channel = "zalo_03_call_channel_x", template = "android.app.Notification\$CallStyle",
            callType = 1, ongoing = false, text = "Incoming voice call", actions = listOf("Decline", "Answer"))
        assertEquals(CallState.RINGING, CallClassifier.classify(ring))
        val talk = ring.copy(callType = 2, text = "Calling...", actionTitles = listOf("Hang Up"))
        assertEquals(CallState.ACTIVE, CallClassifier.classify(talk))
        val msg = n(category = "msg", template = "android.app.Notification\$MessagingStyle", ongoing = false, text = "You have new messages")
        assertEquals(CallState.NONE, CallClassifier.classify(msg))
        assertEquals(ActionKind.HANGUP, CallClassifier.classifyAction("Hang Up"))
    }

    @Test fun answerButtonMeansRinging() {
        assertEquals(CallState.RINGING, CallClassifier.classify(n(actions = listOf("Từ chối", "Trả lời"))))
        assertEquals(CallState.RINGING, CallClassifier.classify(n(actions = listOf("Decline", "Answer"))))
    }

    @Test fun chronometerMeansActive() {
        assertEquals(CallState.ACTIVE, CallClassifier.classify(n(chrono = true, actions = listOf("Kết thúc"))))
    }

    @Test fun textGuesses() {
        assertEquals(CallState.DIALING, CallClassifier.classify(n(text = "Đang đổ chuông", actions = listOf("Hủy"))))
        assertEquals(CallState.RINGING, CallClassifier.classify(n(text = "Cuộc gọi thoại đến")))
        assertEquals(CallState.ACTIVE, CallClassifier.classify(n(text = "00:12")))
    }

    @Test fun actionKinds() {
        assertEquals(ActionKind.ANSWER, CallClassifier.classifyAction("Trả lời"))
        assertEquals(ActionKind.ANSWER, CallClassifier.classifyAction("NGHE"))
        assertEquals(ActionKind.DECLINE, CallClassifier.classifyAction("Từ chối"))
        assertEquals(ActionKind.HANGUP, CallClassifier.classifyAction("Kết thúc"))
        assertEquals(ActionKind.HANGUP, CallClassifier.classifyAction("Hang up"))
        assertEquals(ActionKind.OTHER, CallClassifier.classifyAction("Loa ngoài"))
    }

    @Test fun callerNameFallback() {
        assertEquals("Minh", CallClassifier.callerName(n()))
        assertEquals("Zalo", CallClassifier.callerName(n(title = " ")))
    }
}
