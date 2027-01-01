/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.fx

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.android.internal.loxy.LoxyMaterial
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.plugins.VolumeDialogController
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.power.shared.model.WakefulnessState
import com.android.systemui.res.R
import com.android.systemui.volume.Events
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySprings
import com.loxy.drawing.key.KeyMotion
import com.loxy.drawing.key.KeyPainter
import javax.inject.Inject
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Hardware key press effects ([LoxyKeys.BUTTON_ANIM]), drawn on the screen edge next to the key:
 * - power: when the power key wakes the device or puts it to sleep ([PowerInteractor]);
 * - volume up / down: every volume key press that shows the volume panel
 *   ([VolumeDialogController]); the direction comes from the level change, or from the limit
 *   when the level is already at its minimum / maximum.
 *
 * Key positions: the power key is at `physical_power_button_center_screen_location_y` on the
 * right edge (natural orientation), the volume rocker below it (Pixel / emulator skin layout).
 */
@SysUISingleton
class LoxyButtonFx
@Inject
constructor(
    private val context: Context,
    private val overlay: LoxyFxOverlay,
    private val volumeDialogController: VolumeDialogController,
    private val powerInteractor: PowerInteractor,
    @Application private val scope: CoroutineScope,
    @Main private val mainHandler: Handler,
) {
    private val painter = KeyPainter()
    private var lastStream = -1
    private var lastLevel = -1
    private var levelMin = 0
    private var pendingDir = 0

    private val volumeCallbacks =
        object : VolumeDialogController.Callbacks {
            override fun onShowRequested(reason: Int, keyguardLocked: Boolean, lockTaskModeState: Int) {
                if (reason != Events.SHOW_REASON_VOLUME_CHANGED) return
                val dir =
                    when {
                        pendingDir != 0 -> pendingDir
                        lastLevel >= 0 && lastLevel <= levelMin -> -1
                        else -> 1
                    }
                pendingDir = 0
                play(if (dir > 0) Key.VOLUME_UP else Key.VOLUME_DOWN)
            }

            override fun onStateChanged(state: VolumeDialogController.State) {
                val ss = state.states.get(state.activeStream) ?: return
                if (state.activeStream == lastStream && lastLevel >= 0) {
                    if (ss.level > lastLevel) pendingDir = 1
                    else if (ss.level < lastLevel) pendingDir = -1
                }
                lastStream = state.activeStream
                lastLevel = ss.level
                levelMin = ss.levelMin
            }

            override fun onDismissRequested(reason: Int) {}

            override fun onLayoutDirectionChanged(layoutDirection: Int) {}

            override fun onConfigurationChanged() {}

            override fun onShowVibrateHint() {}

            override fun onShowSilentHint() {}

            override fun onScreenOff() {}

            override fun onShowSafetyWarning(flags: Int) {}

            override fun onAccessibilityModeChanged(showA11yStream: Boolean?) {}

            override fun onCaptionComponentStateChanged(
                isComponentEnabled: Boolean?,
                fromTooltip: Boolean?,
            ) {}

            override fun onCaptionEnabledStateChanged(
                isEnabled: Boolean?,
                checkBeforeSwitch: Boolean?,
            ) {}

            override fun onShowCsdWarning(csdWarning: Int, durationMs: Int) {}

            override fun onVolumeChangedFromKey() {}
        }

    fun start() {
        volumeDialogController.addCallback(volumeCallbacks, mainHandler)
        scope.launch {
            powerInteractor.detailedWakefulnessEvents.collect { w ->
                val waking =
                    w.internalWakefulnessState == WakefulnessState.STARTING_TO_WAKE &&
                        w.lastWakeReason == WakeSleepReason.POWER_BUTTON
                val sleeping =
                    w.internalWakefulnessState == WakefulnessState.STARTING_TO_SLEEP &&
                        w.lastSleepReason == WakeSleepReason.POWER_BUTTON
                if (waking || sleeping) play(Key.POWER)
            }
        }
    }

    private enum class Key(val id: String) {
        POWER("power"),
        VOLUME_UP("vol_up"),
        VOLUME_DOWN("vol_down"),
    }

    private fun play(key: Key) {
        val variant = LoxyPrefs.getString(context, LoxyKeys.BUTTON_ANIM, DEFAULT)
        if (variant == KeyPainter.OFF) return
        val runKey = LoxyFxOverlay.KEY_BUTTON + "_" + key.id
        (overlay.piece(runKey) as? KeyRun)?.let { running ->
            // a held or repeated key: its springs carry on from where they are
            if (running.kind == variant) return running.press()
        }
        val dp = overlay.density
        val (w, h) = overlay.screenSize()
        val rotation =
            try {
                context.display?.rotation
            } catch (e: UnsupportedOperationException) {
                null
            } ?: Surface.ROTATION_0
        val rotated = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        val naturalH = if (rotated) w else h
        val powerY =
            try {
                context.resources.getDimensionPixelSize(
                    R.dimen.physical_power_button_center_screen_location_y
                ).toFloat()
            } catch (e: android.content.res.Resources.NotFoundException) {
                0f
            }.takeIf { it > 0f } ?: (naturalH * 0.28f)
        // Item 52: the effect comes out at the key's real place — the user's calibration (Loxy UI > Hareket > Tuş
        // konumları), else the device's ro.loxy.key_pos, else the Pixel layout (volume rocker under the power key).
        val pixel =
            when (key) {
                Key.POWER -> powerY / naturalH
                Key.VOLUME_UP -> powerY / naturalH + 0.11f
                Key.VOLUME_DOWN -> powerY / naturalH + 0.19f
            }
        val ny =
            LoxyKeys.keyPos(
                    context.contentResolver,
                    key.id,
                    android.os.SystemProperties.get(LoxyKeys.KEY_POS_PROP, ""),
                    pixel,
                )
                .coerceIn(0.05f, 0.95f)
        // Natural right edge (nx = 1) mapped into the current rotation, plus the inward normal.
        val (ox, oy) = map(1f, ny, rotation, w, h)
        val (ix, iy) = map(0.98f, ny, rotation, w, h)
        val len = max(1f, hypot(ix - ox, iy - oy))
        val run =
            KeyRun(runKey, variant, ox, oy, (ix - ox) / len, (iy - oy) / len, KeyPainter.half(key == Key.POWER) * dp, dp, w, h, motion(variant))
        run.press()
        overlay.play(run)
    }

    /** The speed and the bounce of Loxy UI > Hareket, for the springs of a key. */
    private fun motion(kind: String): KeyMotion {
        val speed = LoxyPrefs.getInt(context, LoxyKeys.MOTION_SPEED, LoxySprings.MOTION_SPEED_DEFAULT) / 100f
        val bounce = LoxyPrefs.getInt(context, LoxyKeys.MOTION_BOUNCE, 50)
        return KeyMotion(kind, speed, (bounce - 50) / 250f)
    }

    /** One key's effect in the overlay; the drawing and its springs are [KeyPainter]'s, the lens is the system's glass. */
    private inner class KeyRun(
        override val key: String,
        val kind: String,
        private val x: Float,
        private val y: Float,
        private val inX: Float,
        private val inY: Float,
        private val half: Float,
        private val dp: Float,
        private val w: Int,
        private val h: Int,
        private val motion: KeyMotion,
    ) : FxPiece {
        private val turn = Math.toDegrees(atan2(inY, inX).toDouble()).toFloat()
        private val box = RectF()
        private var now = 0f
        private var lens: View? = null

        fun press() = motion.press(now)

        override fun step(dt: Float): Boolean {
            now += dt
            place()
            return motion.over(now)
        }

        override fun draw(canvas: Canvas, view: LoxyFxView) {
            if (kind == KeyPainter.GLASS) return
            // +y of the key's space points to (-inY, inX) on the screen
            val down = if (inX != 0f) (if (inX > 0f) h - y else y) else (if (inY > 0f) x else w - x)
            val all = if (inX != 0f) h.toFloat() else w.toFloat()
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(turn)
            painter.draw(canvas, kind, dp, half, motion, now, all - down, down, if (inX != 0f) w.toFloat() else h.toFloat())
            canvas.restore()
        }

        override fun attach(root: ViewGroup) {
            if (kind != KeyPainter.GLASS) return
            KeyPainter.lens(1f, dp, half, box)
            val side = inX != 0f
            val across = box.width().roundToInt()
            val along = box.height().roundToInt()
            val v = View(root.context)
            if (!LoxyMaterial.dress(v, "dugme", across / 2f, null, 0)) {
                // buttons are not glass in Loxy UI: the same body, matte
                v.background = GradientDrawable().apply { // parca: ortak kart rengi + setLoxyEdge
                    cornerRadius = across / 2f
                    setColor(LoxyDesign.card(context))
                }
                v.setLoxyEdge(true)
            }
            root.addView(v, FrameLayout.LayoutParams(if (side) across else along, if (side) along else across))
            lens = v
            place()
        }

        override fun detach(root: ViewGroup) {
            lens?.let { root.removeView(it) }
            lens = null
        }

        private fun place() {
            val v = lens ?: return
            KeyPainter.lens(motion.out(now), dp, half, box)
            val cx = x + inX * box.centerX()
            val cy = y + inY * box.centerX()
            v.translationX = cx - v.layoutParams.width / 2f
            v.translationY = cy - v.layoutParams.height / 2f
        }
    }

    private fun map(nx: Float, ny: Float, rotation: Int, w: Int, h: Int): Pair<Float, Float> =
        when (rotation) {
            Surface.ROTATION_90 -> (ny * w) to ((1f - nx) * h)
            Surface.ROTATION_180 -> ((1f - nx) * w) to ((1f - ny) * h)
            Surface.ROTATION_270 -> ((1f - ny) * w) to (nx * h)
            else -> (nx * w) to (ny * h)
        }

    companion object {
        const val DEFAULT = KeyPainter.GLOW
    }
}
