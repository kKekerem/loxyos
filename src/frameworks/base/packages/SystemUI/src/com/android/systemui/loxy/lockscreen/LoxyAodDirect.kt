/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.lockscreen

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.IRemoteAnimationFinishedCallback
import android.view.IRemoteAnimationRunner
import android.view.RemoteAnimationTarget
import android.view.SurfaceControl
import com.android.systemui.loxy.LoxyPrefs
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySpringValue

/**
 * Item 404.7: the screen goes straight to the always-on display. Android darkens everything first, takes the app away
 * behind the dark and lets the wallpaper come back afterwards; some ways (from the shade, from an app lying on its side)
 * even switch the display off in between. Here the display stays on, the clock is there from the first moment and takes
 * the AOD's shape while it comes, and the app melts into the ground behind it.
 *
 * Only while the always-on display is on: the callers know that.
 */
object LoxyAodDirect {
    /** A clock that comes this soon after the phone fell asleep comes because of it. */
    private const val JUST_NOW_MS = 700L

    @JvmStatic
    fun on(): Boolean = LoxyPrefs.getBool(LoxyKeys.AOD_DIRECT, true) && ValueAnimator.areAnimatorsEnabled()

    /** Whether what appears now is on its way from a screen that was on a moment ago. */
    fun arriving(): Boolean = LoxyWake.asleep && LoxyWake.age() < JUST_NOW_MS && on()
}

/**
 * What the window manager lets SystemUI play while the lock screen appears over an app or the home screen. When the phone
 * falls asleep the app fades on a spring, with the wallpaper already there below it; in every other case it is gone at
 * once, as Android has it.
 */
class LoxyAppLeaves : IRemoteAnimationRunner.Stub() {
    private val main = Handler(Looper.getMainLooper())

    /** Main thread only. */
    private var playing: Leaving? = null

    override fun onAnimationStart(
        transit: Int,
        apps: Array<RemoteAnimationTarget>?,
        wallpapers: Array<RemoteAnimationTarget>?,
        nonApps: Array<RemoteAnimationTarget>?,
        finished: IRemoteAnimationFinishedCallback,
    ) {
        main.post {
            playing?.end()
            val leaving = apps.orEmpty().filter { it.mode == RemoteAnimationTarget.MODE_CLOSING }
            if (leaving.isEmpty() || !LoxyWake.asleep || !LoxyAodDirect.on()) {
                tell(finished)
                return@post
            }
            val coming =
                (apps.orEmpty().asList() + wallpapers.orEmpty()).filter { it.mode == RemoteAnimationTarget.MODE_OPENING }
            playing = Leaving(leaving, coming, finished).also { it.start() }
        }
    }

    override fun onAnimationCancelled() {
        main.post { playing?.end() }
    }

    private fun tell(finished: IRemoteAnimationFinishedCallback) {
        try {
            finished.onAnimationFinished()
        } catch (e: RemoteException) {
            Log.w(TAG, "The window manager is gone", e)
        }
    }

    private inner class Leaving(
        private val leaving: List<RemoteAnimationTarget>,
        coming: List<RemoteAnimationTarget>,
        private val finished: IRemoteAnimationFinishedCallback,
    ) {
        private val t = SurfaceControl.Transaction()
        private var over = false
        private val late = Runnable { end() }
        private val there =
            LoxySpringValue(1f, SPRING) { value, _, settled ->
                if (settled || value < GONE) end() else show(value)
            }

        init {
            // the ground is there from the first frame: the app fades into it, not into nothing
            for (c in coming) if (c.leash?.isValid == true) t.setAlpha(c.leash, 1f)
        }

        fun start() {
            show(1f)
            // no transition may hold up the ones after it, whatever happens to the frames of a display going to sleep
            main.postDelayed(late, LATEST_MS)
            there.animateTo(0f)
        }

        private fun show(alpha: Float) {
            for (a in leaving) if (a.leash?.isValid == true) t.setAlpha(a.leash, alpha)
            t.apply()
        }

        fun end() {
            if (over) return
            over = true
            there.stop()
            main.removeCallbacks(late)
            show(0f)
            t.close()
            if (playing === this) playing = null
            tell(finished)
        }
    }

    private companion object {
        const val TAG = "LoxyAppLeaves"
        val SPRING = floatArrayOf(240f, 1f)
        const val GONE = 0.006f
        const val LATEST_MS = 900L
    }
}
