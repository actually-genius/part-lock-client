package com.partlock.controller

import com.partlock.controller.sync.ControllerSyncState
import org.junit.Assert.*
import org.junit.Test

class ControllerSyncManagerTest {

    @Test
    fun testControllerSyncStateTransitions() {
        val idle = ControllerSyncState.Idle
        assertFalse(idle.isRefreshing)

        val refreshing = ControllerSyncState.Refreshing
        assertTrue(refreshing.isRefreshing)

        val success = ControllerSyncState.Success(123456789L)
        assertFalse(success.isRefreshing)
        assertEquals(123456789L, success.timestamp)

        val error = ControllerSyncState.Error("Server timeout", 987654321L)
        assertFalse(error.isRefreshing)
        assertEquals("Server timeout", error.message)
        assertEquals(987654321L, error.timestamp)
    }

    @Test
    fun testSyncStateEqualityAndTypes() {
        val state1 = ControllerSyncState.Idle
        val state2 = ControllerSyncState.Idle
        assertEquals(state1, state2)

        val err1 = ControllerSyncState.Error("Failed", 1000L)
        val err2 = ControllerSyncState.Error("Failed", 1000L)
        assertEquals(err1, err2)

        val errDiff = ControllerSyncState.Error("Different", 1000L)
        assertNotEquals(err1, errDiff)
    }
}
