/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.lockscreen

import android.os.SystemClock
import com.android.systemui.keyguard.WakefulnessLifecycle

/**
 * Item 399.3: whether the phone sleeps, known at the moment it begins to. The broadcasts of the screen going off and on
 * come when Android is done with everything else, some hundred ms later: what moves between the lock screen and the AOD
 * must not wait for them. Main thread only.
 */
object LoxyWake {
    fun interface Listener {
        fun turned(asleep: Boolean)
    }

    var asleep = false
        private set

    private var since = 0L

    /** For how long it has been so, in ms. */
    fun age(): Long = SystemClock.uptimeMillis() - since

    private val listeners = ArrayList<Listener>()

    fun start(life: WakefulnessLifecycle) {
        asleep = sleeps(life.wakefulness)
        life.addObserver(
            object : WakefulnessLifecycle.Observer {
                override fun onStartedGoingToSleep() = tell(true)

                override fun onStartedWakingUp() = tell(false)
            }
        )
    }

    fun add(l: Listener) {
        if (l !in listeners) listeners.add(l)
    }

    fun remove(l: Listener) {
        listeners.remove(l)
    }

    private fun sleeps(w: Int) =
        w == WakefulnessLifecycle.WAKEFULNESS_ASLEEP || w == WakefulnessLifecycle.WAKEFULNESS_GOING_TO_SLEEP

    private fun tell(now: Boolean) {
        if (now == asleep) return
        asleep = now
        since = SystemClock.uptimeMillis()
        for (l in listeners.toTypedArray()) l.turned(now)
    }
}
