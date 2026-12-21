package com.drdisagree.teledrive.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudAppUpdaterTest {

    private val min = 60_000L
    private val now = 1_790_000_000_000L
    private val up = 5_000_000L

    @Test
    fun neverCheckedIsDue() {
        assertTrue(CloudAppUpdater.isAutoCheckDue(now, 0L, up, 0L))
    }

    @Test
    fun checkWithinOneHourIsNotDue() {
        assertFalse(CloudAppUpdater.isAutoCheckDue(now, now - 59 * min, up, 0L))
    }

    @Test
    fun checkOverOneHourIsDue() {
        assertTrue(CloudAppUpdater.isAutoCheckDue(now, now - 61 * min, up, 0L))
    }

    @Test
    fun futureTimestampIsDueImmediately() {
        assertTrue(CloudAppUpdater.isAutoCheckDue(now, now + 180 * min, up, 0L))
    }

    @Test
    fun unansweredInFlightNotRetriedWithinFiveMinutes() {
        assertFalse(CloudAppUpdater.isAutoCheckDue(now, now - 3 * 60 * min, up, up - 4 * min))
        assertTrue(CloudAppUpdater.isAutoCheckDue(now, now - 3 * 60 * min, up, up - 5 * min))
    }
}
