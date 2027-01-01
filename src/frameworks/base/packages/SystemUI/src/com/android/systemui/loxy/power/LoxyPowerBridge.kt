/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.power

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import android.view.WindowManagerGlobal
import android.window.ScreenCaptureInternal
import com.android.systemui.loxy.LoxyPrefs
import com.loxy.common.LoxyKeys
import com.loxy.drawing.power.CrossingPainter
import com.loxy.drawing.power.CrystalPicture
import java.util.concurrent.Executors

/**
 * Item 317.22: switching off and restarting. The picture on the screen goes into the crystal of the boot animation
 * ([CrossingPainter], the same one the choice page draws), the phone does its work behind it, and the shutdown animation
 * takes the crystal over where it stands. "loxy_power_anim" = crystal | a way of going dark | off.
 *
 * Used for every way of switching off: the power menu calls [run], everything else reaches [cover] through ShutdownUi.
 */
object LoxyPowerBridge {
    private const val TAG = "LoxyPowerBridge"
    const val KIND_OFF = 0
    const val KIND_RESTART = 1

    /** The action runs after this in any case. */
    private const val LATEST_MS = 1500L

    /** An action that led to nothing gives the screen back after this. */
    private const val NOTHING_MS = 10000L

    internal const val TYPE = WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY

    private val main = Handler(Looper.getMainLooper())
    private var cover: Cover? = null

    internal fun style(context: Context) = LoxyPrefs.getString(context, LoxyKeys.POWER_ANIM, CrossingPainter.CRYSTAL)

    /** Covers the screen, then runs [action]; runs it at once when switched off or on failure. */
    @JvmStatic
    fun run(context: Context, kind: Int, action: Runnable) {
        if (!start(context, kind == KIND_RESTART, action)) action.run()
    }

    /** The phone is being switched off already: true when the screen is covered, false = show the system's own page. */
    @JvmStatic
    fun cover(context: Context, restart: Boolean): Boolean {
        cover?.let {
            it.keep()
            return true
        }
        return start(context, restart, null).also { if (it) cover?.keep() }
    }

    private fun start(context: Context, restart: Boolean, action: Runnable?): Boolean {
        val style = style(context)
        if (style == CrossingPainter.OFF || cover != null) return false
        return try {
            cover = Cover(context, style, restart, action).also { it.start() }
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "no crossing", e)
            cover = null
            false
        }
    }

    /** A context for a window over everything on the phone's own display. */
    internal fun overlay(context: Context): Context =
        context.createDisplayContext(context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
            .createWindowContext(TYPE, null)

    internal fun params(title: String) =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.title = title
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }

    private class Cover(context: Context, private val style: String, private val restart: Boolean, private var action: Runnable?) {
        private val overlay = overlay(context)
        private val wm = overlay.getSystemService(WindowManager::class.java)
        private var view: View? = null
        private var kept = false
        private val latest = Runnable { act() }
        private val nothing = Runnable { if (!kept) remove() }

        fun start() {
            main.postDelayed(latest, LATEST_MS)
            // the picture and the crystal take a moment; not on the main thread
            val worker = Executors.newSingleThreadExecutor()
            worker.execute {
                val picture = if (style == CrossingPainter.CRYSTAL) capture() else null
                val crystal = CrystalPicture.load()
                main.post { show(picture, crystal) }
            }
            worker.shutdown()
        }

        private fun show(picture: Bitmap?, crystal: Bitmap?) {
            if (cover !== this) return
            try {
                val kind = if (style == CrossingPainter.CRYSTAL && (picture == null || crystal == null)) "fade" else style
                val v = CrossingView(overlay, CrossingPainter(crystal), kind, picture, restart) { act() }
                wm.addView(v, params("LoxyPowerCrossing"))
                view = v
            } catch (e: RuntimeException) {
                Log.w(TAG, "no crossing", e)
                act()
            }
        }

        /** What was asked for, once. */
        private fun act() {
            main.removeCallbacks(latest)
            val todo = action ?: return
            action = null
            main.postDelayed(nothing, NOTHING_MS)
            todo.run()
        }

        /** The phone really goes off: nothing gives the screen back any more. */
        fun keep() {
            kept = true
            main.removeCallbacks(nothing)
        }

        private fun remove() {
            view?.let { if (it.isAttachedToWindow) wm.removeView(it) }
            view = null
            if (cover === this) cover = null
        }
    }

    private fun capture(): Bitmap? =
        try {
            val listener = ScreenCaptureInternal.createSyncCaptureListener()
            WindowManagerGlobal.getWindowManagerService()
                ?.captureDisplay(Display.DEFAULT_DISPLAY, ScreenCaptureInternal.CaptureArgs.Builder().build(), listener)
            listener.buffer?.asBitmap()
        } catch (e: Exception) {
            Log.w(TAG, "no picture of the screen", e)
            null
        }

    private class CrossingView(
        context: Context, private val painter: CrossingPainter, private val style: String, private val picture: Bitmap?,
        private val restart: Boolean, private val onDark: () -> Unit,
    ) : View(context) {
        private val began = SystemClock.uptimeMillis()
        private val unit = resources.displayMetrics.density
        private val node = RenderNode("picture")
        private var told = false

        override fun onDraw(c: Canvas) {
            val t = (SystemClock.uptimeMillis() - began) / 1000f
            val w = width.toFloat()
            val h = height.toFloat()
            // the boot animation shows its pixels one to one
            val effect = if (picture != null) painter.closing(t, w, h, unit, 1f, restart) else null
            if (effect != null && picture != null && c.isHardwareAccelerated) {
                node.setPosition(0, 0, width, height)
                val rc = node.beginRecording()
                rc.drawBitmap(picture, null, android.graphics.RectF(0f, 0f, w, h), null)
                node.endRecording()
                node.setRenderEffect(effect)
                c.drawRenderNode(node)
            } else {
                painter.dark(c, if (style == CrossingPainter.CRYSTAL) "fade" else style, t, w, h, unit, 1f, restart)
            }
            if (!told && t >= CrossingPainter.CLOSED_AT) {
                told = true
                post { onDark() }
            }
            postInvalidateOnAnimation()
        }
    }
}
