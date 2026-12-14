package com.headswap.desk.dex



import org.junit.Assert.*
import org.junit.Test

class DesktopVideoDeliveryTest {
    private fun DesktopVideoDelivery.video(at: Long, bytes: Int = 100) =
        accepted(bytes, at)

    @Test fun startingProvidesNoSuccessGrace() {
        val delivery = DesktopVideoDelivery()
        delivery.video(99)
        assertFalse(delivery.isFlowing(99))
        delivery.start(100)
        assertFalse(delivery.isFlowing(100))
        assertFalse(delivery.isFlowing(2_000))
        delivery.video(2_001)
        assertTrue(delivery.isFlowing(2_001))
    }

    @Test fun onlyAcceptedNonemptyVideoDataCounts() {
        val delivery = DesktopVideoDelivery().apply { start(100) }
        delivery.video(104, bytes = 0)
        delivery.video(105, bytes = -1)
        assertFalse(delivery.isFlowing(105))
        delivery.video(106)
        assertTrue(delivery.isFlowing(106))
    }

    @Test fun idleStreamLosesFreshnessUntilAnotherFrame() {
        val delivery = DesktopVideoDelivery().apply { start(0); video(100) }
        assertTrue(delivery.isFlowing(3_100))
        assertFalse(delivery.isFlowing(3_101))
        // A queued frame, command or repeated UI poll cannot renew this timestamp.
        assertFalse(delivery.isFlowing(4_000))
        delivery.video(4_001)
        assertTrue(delivery.isFlowing(4_001))
    }

    @Test fun pauseAndResumeRequireANewAcceptedFrame() {
        val delivery = DesktopVideoDelivery().apply { start(100); video(101) }
        delivery.pause()
        assertFalse(delivery.isFlowing(102))
        delivery.video(103) // Completion while paused is not remembered.
        delivery.start(104)
        assertFalse(delivery.isFlowing(104))
        delivery.video(105)
        assertTrue(delivery.isFlowing(105))
        delivery.start(106) // A repeated START is a fresh receiving phase, too.
        assertFalse(delivery.isFlowing(106))
    }

    @Test fun closeIsIrreversibleForLateCallbacks() {
        val delivery = DesktopVideoDelivery().apply { start(100); video(101) }
        delivery.close()
        assertFalse(delivery.isFlowing(102))
        delivery.start(103)
        delivery.video(104)
        delivery.pause()
        delivery.start(105)
        assertFalse(delivery.isFlowing(105))
    }

    @Test fun staleOrReversedClockValuesCannotRefreshDelivery() {
        val delivery = DesktopVideoDelivery().apply { start(100) }
        delivery.video(99)
        assertFalse(delivery.isFlowing(100))
        delivery.video(200)
        assertFalse(delivery.isFlowing(199))
        delivery.video(150)
        assertTrue(delivery.isFlowing(3_200))
        assertFalse(delivery.isFlowing(3_201))
    }

    @Test fun replacementSessionCannotInheritSuccessOrBeClearedByOldClose() {
        val old = DesktopVideoDelivery().apply { start(100); video(101) }
        val current = DesktopVideoDelivery().apply { start(102) }
        try {
            DesktopConnectionState.attach(old)
            assertTrue(DesktopConnectionState.videoIsFlowing(102))
            DesktopConnectionState.attach(current)
            assertFalse(DesktopConnectionState.videoIsFlowing(103))
            current.video(104)
            old.close()
            DesktopConnectionState.detach(old)
            old.video(105)
            assertTrue(DesktopConnectionState.videoIsFlowing(105))
            current.close()
            DesktopConnectionState.detach(current)
            assertFalse(DesktopConnectionState.videoIsFlowing(106))
        } finally {
            DesktopConnectionState.detach(current)
            DesktopConnectionState.detach(old)
        }
    }

}
