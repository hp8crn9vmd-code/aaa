// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import android.os.Handler
import android.os.Looper

/** Handoff by process-local object. Secrets never leave the process in an intent or saved state. */
object PendingStart {
    class Request(val plan: RoutePlan, val access: Access)
    private val main = Handler(Looper.getMainLooper())
    private var pending: Request? = null
    private val expire = Runnable { take()?.access?.close() }
    @Synchronized fun offer(request: Request) {
        take()?.access?.close()
        pending = request
        main.postDelayed(expire, 30_000)
    }
    @Synchronized fun take(): Request? {
        main.removeCallbacks(expire)
        return pending.also { pending = null }
    }
}

object Report {
    private val records = ArrayDeque<String>()
    @Volatile var live: Connection? = null
    @Synchronized fun log(detail: String) {
        if (records.size >= 80) records.removeFirst()
        records.addLast(detail)
        com.headswap.desk.AppLog.i("LAB " + detail, false)
    }
    @Synchronized fun text() = (live?.summary() ?: "Idle") + "\n" + records.reversed().joinToString("\n")
}
