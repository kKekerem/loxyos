/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.fx

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.hardware.biometrics.BiometricSourceType
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.android.internal.loxy.LoxyMaterial
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.keyguard.KeyguardUpdateMonitorCallback
import com.android.systemui.biometrics.AuthController
import com.android.systemui.biometrics.data.repository.FacePropertyRepository
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.loxy.LoxyTheme
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySprings
import com.loxy.drawing.finger.FingerMotion
import com.loxy.drawing.finger.FingerPainter
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fingerprint ([LoxyKeys.FP_ANIM]) and face ([LoxyKeys.FACE_ANIM]) unlock styles and which of them
 * keep the stock AOSP unlock ripple (AuthRippleView / AuthRippleScrim).
 */
object LoxyBioStyles {
    // -------- face ids (values of loxy_face_anim)
    const val FACE_RING_SWEEP = "ring_sweep" // default
    const val FACE_SCAN_LINE = "scan_line"
    const val FACE_GLOW_PULSE = "glow_pulse"
    const val FACE_PARTICLES = "particles"
    const val FACE_LOCK_MORPH = "lock_morph"
    const val FACE_IRIS = "iris"
    const val FACE_ISLAND_CHECK = "island_check"
    const val FACE_AOSP = "aosp" // stock ripple from the camera

    const val OFF = "off"

    /** The setting's kind of [FingerPainter]; unset, the one that suits where the sensor is ([behind] the screen's back). */
    @JvmStatic
    fun fingerprint(behind: Boolean): String = FingerPainter.kind(LoxyPrefs.getString(LoxyKeys.FP_ANIM, ""), behind)

    @JvmStatic fun face(): String = LoxyPrefs.getString(LoxyKeys.FACE_ANIM, FACE_RING_SWEEP)

    /** Whether the stock AOSP unlock ripple plays for this biometric. */
    @JvmStatic
    fun stockRipple(isFace: Boolean): Boolean =
        if (isFace) face() == FACE_AOSP else fingerprint(false) == FingerPainter.ANDROID
}

/**
 * Plays the Loxy fingerprint and face unlock effects in the [LoxyFxOverlay], independent of the
 * keyguard implementation (legacy views or the scene container), from [KeyguardUpdateMonitor]:
 * - fingerprint (item 317.13b, [FingerPainter]): on a successful keyguard authentication, at the
 *   sensor (UDFPS centre, the side sensor's configured position, or the point of the screen in
 *   front of a sensor on the back);
 * - face: a scanning loop while face authentication runs, then the success phase, at the front
 *   camera (FacePropertyRepository, else the top cutout).
 */
@SysUISingleton
class LoxyBiometricFx
@Inject
constructor(
    private val context: Context,
    private val overlay: LoxyFxOverlay,
    private val authController: AuthController,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
    private val keyguardStateController: KeyguardStateController,
    private val facePropertyRepository: FacePropertyRepository,
) {
    private val callback =
        object : KeyguardUpdateMonitorCallback() {
            override fun onBiometricAuthenticated(
                userId: Int,
                biometricSourceType: BiometricSourceType,
                isStrongBiometric: Boolean,
            ) {
                when (biometricSourceType) {
                    BiometricSourceType.FINGERPRINT -> onFingerprintSuccess()
                    BiometricSourceType.FACE -> onFaceSuccess()
                    else -> {}
                }
            }

            override fun onBiometricRunningStateChanged(
                running: Boolean,
                biometricSourceType: BiometricSourceType,
            ) {
                if (biometricSourceType == BiometricSourceType.FACE) onFaceRunning(running)
            }

            override fun onBiometricAuthFailed(biometricSourceType: BiometricSourceType) {
                if (biometricSourceType == BiometricSourceType.FACE) {
                    overlay.find(LoxyFxOverlay.KEY_FACE)?.scanning = false
                }
            }
        }

    fun start() {
        keyguardUpdateMonitor.registerCallback(callback)
    }

    private fun allowed(type: BiometricSourceType): Boolean =
        keyguardStateController.isShowing &&
            keyguardUpdateMonitor.isUnlockingWithBiometricAllowed(type)

    // ---------------------------------------------------------------- fingerprint
    private val fingers = FingerPainter()

    private fun onFingerprintSuccess() {
        val at = authController.fingerprintSensorLocation?.takeIf { authController.isUdfpsSupported || authController.isSfpsSupported }
        val kind = LoxyBioStyles.fingerprint(behind = at == null)
        if (kind == FingerPainter.OFF || kind == FingerPainter.ANDROID) return
        if (!allowed(BiometricSourceType.FINGERPRINT)) return
        val (w, h) = overlay.screenSize()
        val x: Float
        val y: Float
        if (at != null) {
            x = at.x.toFloat().coerceIn(0f, w.toFloat())
            y = at.y.toFloat().coerceIn(0f, h.toFloat())
        } else {
            // a sensor on the back: the point of the screen in front of it (the device's own overlay says where)
            x = w * context.resources.getFloat(R.dimen.loxy_rear_fingerprint_location_normalized_x)
            y = h * context.resources.getFloat(R.dimen.loxy_rear_fingerprint_location_normalized_y)
        }
        val speed = LoxyPrefs.getInt(context, LoxyKeys.MOTION_SPEED, LoxySprings.MOTION_SPEED_DEFAULT) / 100f
        val bounce = (LoxyPrefs.getInt(context, LoxyKeys.MOTION_BOUNCE, 50) - 50) / 250f
        overlay.play(FingerRun(FingerMotion(kind, speed, bounce), x, y, LoxyTheme.accent(context)))
    }

    /** One known finger in the overlay: the drawing is [FingerPainter]'s, the lens is the system's glass. */
    private inner class FingerRun(
        private val motion: FingerMotion,
        private val x: Float,
        private val y: Float,
        private val tint: Int,
    ) : FxPiece {
        override val key = LoxyFxOverlay.KEY_FINGERPRINT
        private val box = RectF()
        private var now = 0f
        private var lens: View? = null

        override fun step(dt: Float): Boolean {
            now += dt
            place()
            return motion.over(now)
        }

        override fun draw(canvas: Canvas, view: LoxyFxView) =
            fingers.draw(canvas, motion, now, x, y, view.width.toFloat(), view.height.toFloat(), overlay.density, tint)

        override fun attach(root: ViewGroup) {
            if (motion.kind != FingerPainter.GLASS) return
            val half = FingerPainter.LENS * overlay.density
            val side = (2f * half).roundToInt()
            val v = View(root.context)
            // buttons are not glass in Loxy UI: then only the rings play
            if (!LoxyMaterial.dress(v, "dugme", half, null, 0)) return
            root.addView(v, FrameLayout.LayoutParams(side, side))
            lens = v
            place()
        }

        override fun detach(root: ViewGroup) {
            lens?.let { root.removeView(it) }
            lens = null
        }

        private fun place() {
            val v = lens ?: return
            FingerPainter.lens(motion, now, x, y, overlay.density, box)
            val size = box.width() / v.layoutParams.width
            v.visibility = if (size > 0.02f) View.VISIBLE else View.INVISIBLE
            v.scaleX = size
            v.scaleY = size
            v.translationX = x - v.layoutParams.width / 2f
            v.translationY = y - v.layoutParams.height / 2f
        }
    }

    // ---------------------------------------------------------------- face
    private fun faceVariant(): String? =
        LoxyBioStyles.face().takeUnless { it == LoxyBioStyles.OFF || it == LoxyBioStyles.FACE_AOSP }

    private fun onFaceRunning(running: Boolean) {
        val existing = overlay.find(LoxyFxOverlay.KEY_FACE)
        if (!running) {
            existing?.scanning = false
            return
        }
        if (!keyguardStateController.isShowing) return
        if (existing != null && !existing.cancelled) {
            existing.scanning = true
            return
        }
        startFace(scanning = true, success = false)
    }

    private fun onFaceSuccess() {
        val existing = overlay.find(LoxyFxOverlay.KEY_FACE)
        if (existing != null) {
            existing.success = true
            existing.scanning = false
            return
        }
        if (!allowed(BiometricSourceType.FACE)) return
        startFace(scanning = false, success = true)
    }

    private fun startFace(scanning: Boolean, success: Boolean) {
        val variant = faceVariant() ?: return
        val dp = overlay.density
        val (w, h) = overlay.screenSize()
        val cut = overlay.cameraCutout()
        val sensor = facePropertyRepository.sensorLocation.value
        val ox = sensor?.x?.toFloat() ?: cut?.exactCenterX() ?: (w / 2f)
        val oy = sensor?.y?.toFloat() ?: cut?.exactCenterY() ?: (18f * dp)
        val size = cut?.let { min(it.width(), it.height()) / 2f }?.takeIf { it > 0f } ?: (11f * dp)
        val accent = LoxyTheme.accent(context)
        val source =
            when (variant) {
                LoxyBioStyles.FACE_SCAN_LINE -> LoxyFxShaders.FACE_SCAN_LINE
                LoxyBioStyles.FACE_GLOW_PULSE -> LoxyFxShaders.FACE_GLOW_PULSE
                LoxyBioStyles.FACE_PARTICLES -> LoxyFxShaders.FACE_PARTICLES
                LoxyBioStyles.FACE_LOCK_MORPH -> LoxyFxShaders.FACE_LOCK_MORPH
                LoxyBioStyles.FACE_IRIS -> LoxyFxShaders.FACE_IRIS
                LoxyBioStyles.FACE_ISLAND_CHECK -> LoxyFxShaders.FACE_ISLAND_CHECK
                else -> LoxyFxShaders.FACE_RING_SWEEP
            }
        // Face effects live in the top part of the screen.
        val bottom =
            when (variant) {
                LoxyBioStyles.FACE_GLOW_PULSE -> oy + 420f * dp
                LoxyBioStyles.FACE_PARTICLES -> oy + 340f * dp
                LoxyBioStyles.FACE_SCAN_LINE -> oy + 200f * dp
                else -> oy + 160f * dp
            }
        val spec = Spec(source, 0f, GREEN, k = 240f, z = 0.78f)
        val run =
            build(LoxyFxOverlay.KEY_FACE, variant, spec, ox, oy, size, w, h, accent, FACE_SCRIPT)
                ?: return
        run.bounds.set(0f, 0f, w.toFloat(), min(h.toFloat(), max(bottom, 0f)))
        run.aux.apply { stiffness = 1.2f; damping = 1f } // scan phase: about 0.75 cycles per second
        run.scanning = scanning
        run.success = success
        overlay.play(run)
    }

    // ---------------------------------------------------------------- helpers
    private class Spec(
        val source: String,
        /** Bounds half size in multiples of the reference size, 0 = full screen. */
        val extent: Float,
        val color2: Int,
        val k: Float,
        val z: Float,
    )

    private fun build(
        key: String,
        variant: String,
        spec: Spec,
        ox: Float,
        oy: Float,
        size: Float,
        w: Int,
        h: Int,
        accent: Int,
        script: (FxRun) -> Boolean,
    ): FxRun? {
        val shader = LoxyFxOverlay.shader(spec.source) ?: return null
        val bounds =
            if (spec.extent <= 0f) {
                RectF(0f, 0f, w.toFloat(), h.toFloat())
            } else {
                val e = spec.extent * size
                RectF(
                    max(0f, ox - e),
                    max(0f, oy - e),
                    min(w.toFloat(), ox + e),
                    min(h.toFloat(), oy + e),
                )
            }
        val run = FxRun(key, variant, shader, bounds, ox, oy, size, accent, spec.color2, script)
        run.p.stiffness = spec.k
        run.p.damping = spec.z
        run.tune(context)
        return run
    }

    companion object {
        private val GREEN
            get() = LoxyColors.pick(LoxyColors.GREEN, true)

        /**
         * Face: while [FxRun.scanning] the scan level rises and `aux` chases an ever increasing
         * target (a spring driven phase, no clock); [FxRun.success] plays the success spring; an
         * ended scan without success fades out.
         */
        private val FACE_SCRIPT: (FxRun) -> Boolean = { r ->
            if (r.scanning && !r.success && !r.cancelled) {
                r.scan.target = 1f
                r.fade.target = 1f
                if (r.aux.value > r.aux.target - 0.5f) r.aux.target += 1f
                if (r.phase == 20) r.phase = 0 // a new attempt started while fading
            } else {
                r.scan.target = 0f
            }
            if (r.success && r.phase != 10 && r.phase != 11) {
                r.phase = 10
                r.fade.target = 1f
                r.p.target = 1f
            }
            if (r.phase == 10 && r.p.value > 0.95f) {
                r.fade.stiffness = 150f
                r.fade.damping = 1f
                r.fade.target = 0f
                r.phase = 11
            }
            if (!r.success && (!r.scanning || r.cancelled) && r.phase < 10) {
                r.fade.stiffness = 180f
                r.fade.damping = 1f
                r.fade.target = 0f
                r.phase = 20
            }
            (r.phase == 11 || r.phase == 20) && r.fade.value < 0.01f && r.fade.target == 0f
        }
    }
}
