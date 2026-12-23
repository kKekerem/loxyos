/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.power

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.SystemProperties
import android.util.Log
import android.view.View
import android.view.WindowManager
import com.loxy.drawing.power.CrossingPainter
import com.loxy.drawing.power.CrystalPicture
import java.util.concurrent.Executors

/**
 * Item 317.22: the first picture after the boot animation. The lock screen lies ready under black; when the animation is
 * over it comes out of the crystal, or the way "loxy_power_anim" says. Nothing here can hold the phone up: the cover takes
 * no touches, waits only while the boot animation itself is on the screen, and is taken away by a timer of its own.
 */
object LoxyBootDoor {
    private const val TAG = "LoxyBootDoor"
    private const val LOOK_MS = 32L

    /** Longest wait for quiet frames once the animation is gone. */
    private const val QUIET_MS = 500L

    /** After this the cover is taken away whatever it is doing. */
    private const val LATEST_MS = 2500L

    private val main = Handler(Looper.getMainLooper())

    private fun booting() = SystemProperties.get("init.svc.bootanim") == "running" && SystemProperties.get("sys.boot_completed") != "1"

    @JvmStatic
    fun start(context: Context) {
        val style = LoxyPowerBridge.style(context)
        if (style == CrossingPainter.OFF || !booting()) return
        val overlay = LoxyPowerBridge.overlay(context)
        val wm = overlay.getSystemService(WindowManager::class.java)
        val view = DoorView(overlay, style)
        wm.addView(view, LoxyPowerBridge.params("LoxyBootDoor"))
        view.onOpen = { remove(wm, view) }
        val worker = Executors.newSingleThreadExecutor()
        worker.execute {
            val crystal = CrystalPicture.load()
            main.post { view.painter = CrossingPainter(crystal) }
        }
        worker.shutdown()
        main.postDelayed(
            object : Runnable {
                override fun run() {
                    if (SystemProperties.get("init.svc.bootanim") == "running") {
                        main.postDelayed(this, LOOK_MS)
                        return
                    }
                    view.open()
                    main.postDelayed({ remove(wm, view) }, LATEST_MS)
                }
            },
            LOOK_MS,
        )
    }

    private fun remove(wm: WindowManager, view: View) {
        try {
            if (view.isAttachedToWindow) wm.removeViewImmediate(view)
        } catch (e: RuntimeException) {
            Log.w(TAG, "cover already gone", e)
        }
    }

    private class DoorView(context: Context, private val style: String) : View(context) {
        var painter: CrossingPainter? = null
        var onOpen: () -> Unit = {}
        private val unit = resources.displayMetrics.density
        private var asked = 0L
        private var began = 0L
        private var last = 0L
        private var quiet = 0

        fun open() {
            asked = SystemClock.uptimeMillis()
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val now = SystemClock.uptimeMillis()
            if (asked != 0L && began == 0L) {
                // the phone is busiest now: begin when frames come one after the other
                quiet = if (now - last < 40L) quiet + 1 else 0
                last = now
                if (quiet >= 3 || now - asked > QUIET_MS) began = now
            }
            val p = painter
            val t = (now - began) / 1000f
            val w = width.toFloat()
            val h = height.toFloat()
            when {
                began == 0L -> c.drawColor(Color.BLACK)
                p == null -> return done()
                style == CrossingPainter.CRYSTAL -> if (!p.opening(c, t, w, h, unit, 1f)) return done()
                else -> if (!p.bright(c, style, t, w, h, unit)) return done()
            }
            if (asked != 0L) postInvalidateOnAnimation()
        }

        private fun done() {
            post { onOpen() }
        }
    }
}
