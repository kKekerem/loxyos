/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.notification

import android.graphics.Camera
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.Choreographer
import android.view.View
import android.view.ViewTreeObserver
import com.android.systemui.loxy.LoxyAppStyles
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.row.ActivatableNotificationView
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.android.systemui.statusbar.notification.row.ExpandableView
import com.loxy.common.LoxyKeys
import com.loxy.drawing.Springs
import com.loxy.drawing.notification.ArrivalPlan
import com.loxy.drawing.notification.DropPainter
import kotlin.math.min

/**
 * Brings a heads-up notification in and takes it away again (item 317.6). The real row does all of it: its card takes the
 * body [ArrivalPlan] gives it, in the system's glass from the first frame to the last, and what the notification says
 * grows with the card and never gets squeezed. Only the black skin between the camera and a falling drop is drawn over it.
 *
 * Android's own animation runs on underneath without drawing anything, so the life of the row is the one the stack knows;
 * the row's place is worked out just before drawing, after everything else that moves it.
 */
object LoxyArrival {
    private const val TAG = "LoxyArrival"
    private val running = HashMap<View, Run>() // main thread only

    /** The way [view] arrives: the app's own choice, else the one for all. */
    private fun styleFor(view: ExpandableView): String {
        val app = (view as? ExpandableNotificationRow)?.entryAdapter?.sbn?.packageName
        val own = LoxyAppStyles.forPackage(app)?.anim
        val all = LoxyPrefs.getString(LoxyKeys.NOTIF_ANIM, ArrivalPlan.CAMERA)
        val style = if (own.isNullOrEmpty()) all else own
        // the island shows all notifications or none: one app alone cannot use it
        return if (style == ArrivalPlan.ISLAND && all != ArrivalPlan.ISLAND) ArrivalPlan.CAMERA else style
    }

    /** True when the row is brought in here; it then has to stand at [finalY] already. */
    @JvmStatic
    fun arrive(view: ExpandableView, finalY: Float, height: Int): Boolean = start(view, finalY, height, false)

    /** Takes the row away over [ArrivalPlan.LEAVING] seconds; [cancel] has to follow when it is gone. */
    @JvmStatic
    fun leave(view: ExpandableView) {
        start(view, view.translationY, view.actualHeight, true)
    }

    /** Ends whatever moves [view]; it stands as the stack has put it. */
    @JvmStatic
    fun cancel(view: View) {
        running.remove(view)?.finish()
    }

    private fun start(view: ExpandableView, y: Float, height: Int, leaving: Boolean): Boolean {
        val before = running[view]
        val style = styleFor(view)
        val row = view as? ActivatableNotificationView
        if (row == null || !ArrivalPlan.moves(style)) {
            cancel(view)
            return false
        }
        return try {
            val run = Run.create(row, style, if (before != null) before.restY else y, height, leaving)
            if (run != null && leaving) run.from = before?.pose
            cancel(view)
            if (run == null) return false
            running[view] = run
            run.start()
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "$style failed, Android's animation runs", e)
            cancel(view)
            false
        }
    }

    private class Run(
        val row: ActivatableNotificationView,
        val root: View,
        val style: String,
        val leaving: Boolean,
        /** Where the row rests in its parent, and where the parent begins in the window. */
        val restY: Float,
        val hostY: Float,
        val place: ArrivalPlan.Place,
    ) : ViewTreeObserver.OnPreDrawListener {
        val pose = ArrivalPlan.Pose()
        /** What an arrival had reached when the row had to leave again. */
        var from: ArrivalPlan.Pose? = null
        private val matrix = Matrix()
        private val camera = Camera()
        private val skin = Skin(pose, place)
        private var skinShown = false
        private var clock = 0f
        private var last = 0L

        fun start() {
            root.viewTreeObserver.addOnPreDrawListener(this)
            apply()
            row.postInvalidateOnAnimation()
        }

        override fun onPreDraw(): Boolean {
            if (running[row] !== this) return true
            if (!row.isAttachedToWindow) {
                cancel(row)
                return true
            }
            // a late frame holds the motion up instead of skipping a part of it
            val now = Choreographer.getInstance().lastFrameTimeNanos
            clock += if (last == 0L) 1f / 60f else min(1f / 30f, (now - last) / 1e9f)
            last = now
            val over = clock > ArrivalPlan.seconds(style, leaving)
            if (over && !leaving || clock > PATIENCE) {
                cancel(row)
                return true
            }
            if (!over) apply()
            row.postInvalidateOnAnimation()
            return true
        }

        private fun apply() {
            if (leaving) ArrivalPlan.leave(pose, style, clock, place) else ArrivalPlan.arrive(pose, style, clock, place)
            from?.let { f ->
                val left = 1f - Springs.at(clock, 500f, 1f)
                pose.cx += (f.cx - place.cx) * left
                pose.cy += (f.cy - place.cy) * left
                pose.width += (f.width - place.width) * left
                pose.height += (f.height - place.height) * left
            }
            matrix.reset()
            if (pose.tilt != 0f) {
                val x = row.translationX + row.width / 2f
                camera.save()
                camera.setLocation(0f, 0f, DISTANCE)
                camera.rotateX(pose.tilt)
                camera.getMatrix(matrix)
                camera.restore()
                matrix.preTranslate(-x, -row.translationY)
                matrix.postTranslate(x, row.translationY)
            }
            matrix.postTranslate(pose.cx - place.cx, pose.cy - pose.height / 2f - hostY - row.translationY)
            row.animationMatrix = matrix
            row.setLoxyBody(pose.width, pose.height, pose.radius, pose.black, pose.alpha, pose.content, pose.slide)
            val hangs = DropPainter.hangs(pose)
            if (hangs != skinShown) {
                skinShown = hangs
                if (hangs) root.overlay.add(skin) else root.overlay.remove(skin)
            }
            if (hangs) skin.moved()
        }

        fun finish() {
            root.viewTreeObserver.removeOnPreDrawListener(this)
            if (skinShown) root.overlay.remove(skin)
            skinShown = false
            row.animationMatrix = null
            row.clearLoxyBody()
        }

        companion object {
            /** Seconds a row that left may still wait for the stack to take it. */
            const val PATIENCE = 1.5f
            /** Far enough that a card hanging back keeps nearly straight sides. */
            const val DISTANCE = -30f

            fun create(row: ActivatableNotificationView, style: String, restY: Float, height: Int, leaving: Boolean): Run? {
                val host = row.parent as? View ?: return null
                val root = row.rootView ?: return null
                if (root.width == 0 || row.width == 0 || height <= 0) return null
                val h = IntArray(2).also { host.getLocationInWindow(it) }
                val place = ArrivalPlan.Place()
                place.unit = root.resources.displayMetrics.density
                place.left = h[0] + row.left + row.translationX
                place.top = h[1] + restY
                place.width = row.width.toFloat()
                place.height = height.toFloat()
                place.radius =
                    LoxyNotifStyle.cornerRadius(root.resources, root.resources.getDimension(R.dimen.notification_corner_radius))
                place.edge = root.width.toFloat()
                val cut = root.rootWindowInsets?.displayCutout?.boundingRectTop
                if (cut != null && !cut.isEmpty) {
                    place.camX = cut.exactCenterX()
                    place.camY = cut.exactCenterY()
                    place.camR = min(cut.width(), cut.height()) / 2f
                } else {
                    place.camX = root.width / 2f
                }
                return Run(row, root, style, leaving, restY, h[1].toFloat(), place)
            }
        }
    }

    /** The black skin, over everything in the window. */
    private class Skin(private val pose: ArrivalPlan.Pose, private val place: ArrivalPlan.Place) : Drawable() {
        private val painter = DropPainter()

        fun moved() {
            val half = place.edge / 2f
            setBounds(
                (place.camX - half).toInt(), 0, (place.camX + half).toInt(),
                (maxOf(pose.cy + pose.height / 2f, place.camY + place.camR) + pose.neck).toInt() + 2,
            )
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) = painter.draw(canvas, pose, place)

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
