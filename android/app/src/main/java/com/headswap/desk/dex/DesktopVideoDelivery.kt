package com.headswap.desk.dex




/** One transport session's SDK video admissions. No receiver acknowledgement implied. */
internal class DesktopVideoDelivery {
    private var startedAt: Long? = null
    private var completedAt: Long? = null
    private var lastVideoTraffic: Long? = null
    private var closed = false

    @Synchronized fun start(nowMs: Long) {
        if (closed) return
        startedAt = nowMs
        completedAt = null // A repeated START/resume needs a newly completed video write.
        lastVideoTraffic = null
    }
    @Synchronized fun pause() { startedAt = null; completedAt = null; lastVideoTraffic = null }
    @Synchronized fun close() { closed = true; pause() }
    // SDK admission is observable. Neither SDK reports per-frame display acknowledgements.
    @Synchronized fun accepted(payloadBytes: Int, nowMs: Long) {
        val start = startedAt ?: return
        if (closed || payloadBytes <= 0 || nowMs < (lastVideoTraffic ?: start)) return
        completedAt = nowMs
        lastVideoTraffic = nowMs
    }
    @Synchronized fun hasPicture(): Boolean = !closed && startedAt != null && completedAt != null
    @Synchronized fun isFlowing(nowMs: Long): Boolean {
        val write = completedAt ?: return false
        return !closed && startedAt != null && nowMs >= write && nowMs - write <= FRESHNESS_MS
    }
    @Synchronized fun isAliveForIdleTimer(nowMs: Long): Boolean {
        val traffic = lastVideoTraffic ?: return false
        return !closed && completedAt != null && nowMs >= traffic && nowMs - traffic <= FRESHNESS_MS
    }
    companion object { const val FRESHNESS_MS = 3_000L }
}

/** Publication uses session identity; an old close cannot clear a replacement session. */
internal object DesktopConnectionState {
    private var current: DesktopVideoDelivery? = null
    @Synchronized fun attach(value: DesktopVideoDelivery) { current = value }
    @Synchronized fun detach(value: DesktopVideoDelivery) { if (current === value) current = null }
    @Synchronized fun videoIsFlowing(nowMs: Long): Boolean = current?.isFlowing(nowMs) == true
    @Synchronized fun aliveForIdleTimer(nowMs: Long): Boolean = current?.isAliveForIdleTimer(nowMs) == true
}
