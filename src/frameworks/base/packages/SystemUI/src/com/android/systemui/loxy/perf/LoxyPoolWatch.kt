/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.loxy.perf

import android.content.Context
import android.os.DropBoxManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Loxy (item 302): notices when SystemUI's background workers ("SystemUIBg") stop answering and writes down who holds them.
 *
 * On 22 Dec, after an unlock, their work arrived 10 and 28 s late in one go and the status bar stayed empty until SystemUI was
 * restarted; four minutes earlier all eight were idle. A question every few seconds, answered by a worker, costs nothing; when
 * no answer comes, the stacks of the workers go to the log and to the drop box ([TAG]). If only a wake-up was lost, the next
 * question brings it.
 */
class LoxyPoolWatch(private val context: Context, private val pool: CoroutineDispatcher) {
    private val thread = HandlerThread("LoxyPoolWatch", Process.THREAD_PRIORITY_BACKGROUND)
    private lateinit var handler: Handler
    private var lastReport = -REPORT_EVERY_MS

    /** The question that has no answer yet (0: none); a worker clears it. */
    @Volatile private var asked = 0L
    private var reported = false

    fun start() {
        thread.start()
        handler = Handler(thread.looper)
        handler.postDelayed(::tick, FIRST_MS)
    }

    private fun tick() {
        val now = SystemClock.uptimeMillis()
        if (asked == 0L) {
            asked = now
            reported = false
            pool.dispatch(EmptyCoroutineContext) { answered(now) }
        } else if (!reported && now - asked >= LATE_MS) {
            reported = true
            report(now - asked)
        }
        handler.postDelayed(::tick, if (asked != 0L && !reported) LATE_MS else EVERY_MS)
    }

    private fun answered(question: Long) {
        val late = SystemClock.uptimeMillis() - question
        if (late >= LATE_MS) Log.w(TAG, "background workers answered after $late ms")
        asked = 0L
    }

    private fun report(waited: Long) {
        val now = SystemClock.uptimeMillis()
        if (now - lastReport < REPORT_EVERY_MS) return
        lastReport = now
        val text = StringBuilder("no answer for ").append(waited).append(" ms\n")
        for (t in threads()) {
            if (!t.name.startsWith("SystemUIBg") && !t.name.startsWith("IntrinsicQueue")) continue
            text.append('\n').append(t.name).append(' ').append(t.state).append('\n')
            for (frame in t.stackTrace) text.append("    at ").append(frame).append('\n')
        }
        text.lineSequence().forEach { Log.w(TAG, it) }
        context.getSystemService(DropBoxManager::class.java)?.addText(TAG, text.toString())
    }

    private fun threads(): List<Thread> {
        var group = Thread.currentThread().threadGroup ?: return emptyList()
        while (true) group = group.parent ?: break
        val all = arrayOfNulls<Thread>(group.activeCount() * 2 + 16)
        val n = group.enumerate(all, true)
        return all.take(n).filterNotNull()
    }

    private companion object {
        const val TAG = "LoxyPoolWatch"
        const val FIRST_MS = 30_000L
        const val EVERY_MS = 5_000L
        const val LATE_MS = 3_000L
        const val REPORT_EVERY_MS = 60_000L
    }
}
