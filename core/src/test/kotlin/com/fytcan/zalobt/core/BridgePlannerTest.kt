package com.fytcan.zalobt.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BridgePlannerTest {
    private fun plan(b: CallState, z: CallState, ringing: Boolean = true) =
        BridgePlanner.plan(b, z, "Minh", ringing)

    @Test fun sameStateNothing() {
        assertEquals(emptyList<BridgeAction>(), plan(CallState.ACTIVE, CallState.ACTIVE))
        assertEquals(emptyList<BridgeAction>(), plan(CallState.NONE, CallState.NONE))
    }

    @Test fun incomingFlow() {
        assertEquals(listOf(BridgeAction.StartIncoming("Minh")), plan(CallState.NONE, CallState.RINGING))
        assertEquals(listOf(BridgeAction.SetActive), plan(CallState.RINGING, CallState.ACTIVE))
        assertEquals(listOf(BridgeAction.End), plan(CallState.ACTIVE, CallState.NONE))
    }

    @Test fun ringingDisabledWaitsForActive() {
        assertEquals(emptyList<BridgeAction>(), plan(CallState.NONE, CallState.RINGING, ringing = false))
        assertEquals(listOf(BridgeAction.StartActive("Minh")), plan(CallState.NONE, CallState.ACTIVE, ringing = false))
    }

    @Test fun outgoingFlow() {
        assertEquals(listOf(BridgeAction.StartOutgoing("Minh")), plan(CallState.NONE, CallState.DIALING))
        assertEquals(listOf(BridgeAction.SetActive), plan(CallState.DIALING, CallState.ACTIVE))
    }

    @Test fun neverGoesBackwards() {
        assertEquals(emptyList<BridgeAction>(), plan(CallState.ACTIVE, CallState.DIALING))
        assertEquals(emptyList<BridgeAction>(), plan(CallState.ACTIVE, CallState.RINGING))
    }

    @Test fun afterState() {
        assertEquals(CallState.RINGING, BridgePlanner.after(CallState.NONE, listOf(BridgeAction.StartIncoming("x"))))
        assertEquals(CallState.NONE, BridgePlanner.after(CallState.ACTIVE, listOf(BridgeAction.End)))
        assertEquals(CallState.ACTIVE, BridgePlanner.after(CallState.ACTIVE, emptyList()))
    }
}
