package com.fytcan.zalobt.core

/** Việc cần làm với "cuộc gọi Bluetooth" (cuộc gọi tự quản lý báo cho xe). */
sealed class BridgeAction {
    /** Tạo cuộc gọi đến trên xe (đang đổ chuông). */
    data class StartIncoming(val name: String) : BridgeAction()
    /** Tạo cuộc gọi đi trên xe (đang quay số). */
    data class StartOutgoing(val name: String) : BridgeAction()
    /** Tạo cuộc gọi rồi chuyển ngay sang đang nói (khi app bắt được cuộc gọi lúc đã nối máy). */
    data class StartActive(val name: String) : BridgeAction()
    object SetActive : BridgeAction()
    object End : BridgeAction()
}

/**
 * Quyết định việc cần làm khi trạng thái Zalo đổi.
 * bridged: trạng thái cuộc gọi Bluetooth hiện tại (NONE nếu chưa có).
 * Trả về danh sách rỗng nếu không cần làm gì.
 */
object BridgePlanner {
    fun plan(bridged: CallState, zalo: CallState, name: String, bridgeRinging: Boolean): List<BridgeAction> {
        if (zalo == bridged) return emptyList()
        return when (zalo) {
            CallState.NONE -> listOf(BridgeAction.End)
            CallState.RINGING -> when {
                !bridgeRinging -> emptyList()
                bridged == CallState.NONE -> listOf(BridgeAction.StartIncoming(name))
                else -> emptyList() // không lùi trạng thái
            }
            CallState.DIALING -> when (bridged) {
                CallState.NONE -> listOf(BridgeAction.StartOutgoing(name))
                else -> emptyList()
            }
            CallState.ACTIVE -> when (bridged) {
                CallState.NONE -> listOf(BridgeAction.StartActive(name))
                else -> listOf(BridgeAction.SetActive)
            }
        }
    }

    /** Trạng thái cuộc gọi Bluetooth sau khi làm xong các việc. */
    fun after(bridged: CallState, actions: List<BridgeAction>): CallState {
        if (actions.isEmpty()) return bridged
        return when (actions.last()) {
            BridgeAction.End -> CallState.NONE
            is BridgeAction.StartIncoming -> CallState.RINGING
            is BridgeAction.StartOutgoing -> CallState.DIALING
            is BridgeAction.StartActive, BridgeAction.SetActive -> CallState.ACTIVE
        }
    }
}
