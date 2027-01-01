/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.lockscreen

import android.animation.ValueAnimator
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.InputWindowHandle
import android.view.WindowManager
import android.window.WindowInfosListener
import com.android.internal.loxy.LoxyWallPush
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.NotificationShadeWindowController
import com.android.systemui.wallpapers.domain.interactor.WallpaperFocalAreaInteractor
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySpringValue
import com.loxy.common.LoxySprings
import com.loxy.common.LoxyUnlockMotion
import com.loxy.common.LoxyWallMotion
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Item 281: one movement of the wallpaper from the AOD over the lock screen to the home screen ([LoxyUnlockMotion]).
 * The nearer the home screen, the nearer the picture is to its own size; a swipe up takes it along, letting go of it
 * leaves the rest to the spring. The wallpaper's process moves its layer itself ([LoxyWallPush]); what is said here is
 * only where to.
 *
 * Bulgu 331: it also tells the lock screen clock where the picture really is ([LoxyWallMotion]), read from
 * SurfaceFlinger, so that the picture's subject in front of the numerals lies exactly on itself.
 */
@SysUISingleton
class LoxyWallFlow
@Inject
constructor(
    private val context: Context,
    private val transitions: KeyguardTransitionInteractor,
    private val keyguard: KeyguardInteractor,
    private val entry: DeviceEntryInteractor,
    private val shadeWindow: NotificationShadeWindowController,
    private val shade: dagger.Lazy<ShadeInteractor>,
    @Application private val scope: CoroutineScope,
) {
    private data class Aim(val scale: Float, val locked: Boolean)

    private val main = Handler(Looper.getMainLooper())
    private val link = LoxyWallLink(context)
    private val wallpapers by lazy { WallpaperManager.getInstance(context) }
    private val screen = RectF()
    private var target = 1f
    private var sent = -1f
    private var pivotX = 0.5f
    private var pivotY = 0.5f
    private var on = true
    private var locked = false
    private var zoomOut = 0f

    /** The clock's own copy of the wallpaper's spring: both start with the same command. */
    private val here = LoxySpringValue(1f, LoxyUnlockMotion.WALL) { v, _, _ -> publish(v) }

    fun start() {
        val window = context.getSystemService(WindowManager::class.java)
        screen.set(window.maximumWindowMetrics.bounds)
        on = LoxyPrefs.getBool(context, LoxyKeys.WALL_FLOW, true)
        LoxyWallMotion.onSurface { ask() }
        link.start()
        scope.launch { shade.get().anyExpansion.map { it > 0f }.distinctUntilChanged().collect { link.panel(it) } }
        LoxyPrefs.addListener { key ->
            if (key == LoxyKeys.WALL_FLOW) {
                main.post {
                    on = LoxyPrefs.getBool(context, LoxyKeys.WALL_FLOW, true)
                    aim(target, force = true)
                }
            }
        }
        try {
            // a new wallpaper starts at its own size: tell it where it belongs
            wallpapers.addOnColorsChangedListener(
                { _, _ ->
                    aim(target, force = true)
                    main.postDelayed({ ask() }, SETTLED_MS)
                },
                main,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "No news of a new wallpaper", e)
        }
        scope.launch {
            combine(
                    entry.isDeviceEntered,
                    transitions.transitionValue(Scenes.Gone, KeyguardState.GONE),
                    transitions.transitionValue(KeyguardState.AOD),
                    transitions.transitionValue(KeyguardState.DOZING),
                ) { entered, gone, aod, dozing ->
                    val asleep = max(aod, dozing).coerceIn(0f, 1f)
                    val lock = if (entered) 0f else 1f - gone.coerceIn(0f, 1f)
                    val near = LoxyUnlockMotion.WALL_LOCK - 1f
                    val deeper = LoxyUnlockMotion.WALL_AOD - LoxyUnlockMotion.WALL_LOCK
                    Aim(1f + max(lock, asleep) * near + asleep * deeper, !entered || asleep > 0f)
                }
                .distinctUntilChanged()
                .collect { next ->
                    // awake again: the window manager is done with whatever the home screen did to the wallpaper
                    val woke = locked && target > LoxyUnlockMotion.WALL_LOCK && next.scale <= LoxyUnlockMotion.WALL_LOCK
                    val turned = next.locked != locked
                    locked = next.locked
                    aim(next.scale)
                    if (turned && !locked) forget() else if (turned || woke) ask()
                }
        }
        scope.launch {
            val most = WallpaperFocalAreaInteractor.getSystemWallpaperMaximumScale(context)
            keyguard.zoomOut.collect { z ->
                zoomOut = z
                LoxyWallMotion.shade((most + (1f - most) * z) / most)
                if (z == 0f && waiting) ask()
            }
        }
    }

    private fun aim(scale: Float, force: Boolean = false) {
        target = scale
        val to = if (on) scale else 1f
        val end = to == 1f || to == LoxyUnlockMotion.WALL_LOCK || to == LoxyUnlockMotion.WALL_AOD
        if (!force && (to == sent || (!end && abs(to - sent) < STEP))) return
        val token = shadeWindow.windowRootView?.windowToken ?: return
        sent = to
        val spring = LoxySprings.tuned(context.contentResolver, LoxyUnlockMotion.WALL)
        val now = !ValueAnimator.areAnimatorsEnabled()
        val extras = Bundle()
        extras.putFloatArray(LoxyWallPush.EXTRA_SPRING, spring)
        extras.putBoolean(LoxyWallPush.EXTRA_NOW, now)
        try {
            wallpapers.sendWallpaperCommand(token, LoxyWallPush.COMMAND, whole(to), whole(pivotX), whole(pivotY), extras)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The wallpaper cannot be told", e)
            return
        }
        if (now || !LoxyWallMotion.watched()) {
            here.snapTo(to)
        } else {
            here.setSpring(spring)
            here.animateTo(to)
        }
    }

    private fun publish(scale: Float) =
        LoxyWallMotion.push(max(1f, scale), if (on) LoxyUnlockMotion.WALL_LOCK else 1f, pivotX, pivotY)

    private fun whole(part: Float) = (part * LoxyWallPush.ONE).roundToInt()

    // ------------------------------------------------------------------ where the wallpaper is
    private var waiting = false
    private var asking = false

    private val windows =
        object : WindowInfosListener() {
            override fun onWindowInfosChanged(handles: Array<InputWindowHandle>, displays: Array<DisplayInfo>) = look(handles)
        }

    /** Reads once where the wallpaper's window is; not while the shade pushes it back. */
    private fun ask() {
        if (!locked) return
        waiting = zoomOut != 0f
        if (waiting || asking) return
        asking = true
        try {
            windows.register()?.first?.let { look(it) }
        } catch (e: RuntimeException) {
            asking = false
            Log.w(TAG, "The wallpaper's place cannot be read", e)
        }
    }

    private fun forget() {
        waiting = false
        if (!asking) return
        asking = false
        windows.unregister()
    }

    /** Any thread. The first wallpaper in the list is the one on the screen; none yet: the next list may have it. */
    private fun look(handles: Array<InputWindowHandle>) {
        val wall =
            handles.firstOrNull {
                it.layoutParamsType == WindowManager.LayoutParams.TYPE_WALLPAPER && it.displayId == Display.DEFAULT_DISPLAY
            } ?: return
        val toScreen = Matrix()
        val seen = wall.transform ?: return
        if (!seen.invert(toScreen)) return
        main.post { found(toScreen) }
    }

    private fun found(toScreen: Matrix) {
        if (!asking) return
        forget()
        if (zoomOut != 0f) {
            waiting = true
            return
        }
        val w = LoxyWallMotion.surfaceWidth()
        val h = LoxyWallMotion.surfaceHeight()
        val place = if (w > 0 && h > 0) RectF(0f, 0f, w.toFloat(), h.toFloat()) else RectF(screen)
        toScreen.mapRect(place)
        if (place.isEmpty) return
        LoxyWallMotion.place(place, screen.centerX(), screen.centerY())
        // The middle of the screen stays where it is, not the middle of a picture wider than the screen.
        val x = ((screen.centerX() - place.left) / place.width()).coerceIn(0f, 1f)
        val y = ((screen.centerY() - place.top) / place.height()).coerceIn(0f, 1f)
        if (abs(x - pivotX) > 0.0005f || abs(y - pivotY) > 0.0005f) {
            pivotX = x
            pivotY = y
            aim(target, force = true)
            publish(here.value())
        }
    }

    private companion object {
        const val TAG = "LoxyWallFlow"

        /** The least change of a swipe that is worth a message: half a pixel at the screen's edge. */
        const val STEP = 0.0005f
        const val SETTLED_MS = 600L
    }
}
