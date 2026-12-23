/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.wm.shell.back

import android.content.Context
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.view.SurfaceControl
import android.window.BackEvent
import android.window.BackEvent.EDGE_LEFT
import android.window.BackEvent.EDGE_RIGHT
import android.window.BackMotionEvent
import com.android.internal.dynamicanimation.animation.FloatValueHolder
import com.android.internal.dynamicanimation.animation.SpringAnimation
import com.android.internal.dynamicanimation.animation.SpringForce
import com.android.internal.jank.Cuj
import com.android.wm.shell.RootTaskDisplayAreaOrganizer
import com.android.wm.shell.bubbles.BubbleController
import com.android.wm.shell.loxy.LoxyPages
import com.android.wm.shell.shared.animation.Interpolators
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.loxy.drawing.window.BackPlan
import com.loxy.drawing.window.PageFrame
import com.loxy.drawing.window.PagePlan
import com.loxy.drawing.window.WindowFrame
import java.util.Optional
import javax.inject.Inject
import kotlin.math.abs

/**
 * Going back from one page to the one before it. Loxy (339): the page moves under the finger the way chosen in Settings
 * ("Geri hareketi"), the same as an app on its way home, and leaves with the finger's own speed on one spring.
 */
open class DefaultCrossActivityBackAnimation(
    private val context: Context,
    background: BackAnimationBackground,
    rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
    handler: Handler,
    bubbleController: Optional<BubbleController>,
    transaction: SurfaceControl.Transaction,
    cuj: Int = Cuj.CUJ_PREDICTIVE_BACK_CROSS_ACTIVITY,
) :
    CrossActivityBackAnimation(
        context,
        background,
        rootTaskDisplayAreaOrganizer,
        transaction,
        handler,
        bubbleController,
        cuj,
    ) {

    @Inject
    constructor(
        context: Context,
        background: BackAnimationBackground,
        rootTaskDisplayAreaOrganizer: RootTaskDisplayAreaOrganizer,
        @ShellMainThread handler: Handler,
        bubbleController: Optional<BubbleController>,
    ) : this(
        context,
        background,
        rootTaskDisplayAreaOrganizer,
        handler,
        bubbleController,
        SurfaceControl.Transaction(),
    )

    override val allowEnteringYShift = false

    private var plan = BackPlan(null, LoxyPages.tuning(context))
    private var pages = PagePlan(null)
    private val frame = WindowFrame()
    private val under = PageFrame()
    private val screen = RectF()
    private val touch = PointF()

    /** 1 = the finger goes to the right, -1 = to the left, 0 = the back button. */
    private var side = 0
    /** How much of the page still lies over the one before it. */
    private var share = 1f
    private var speed = 0f
    private var lastX = 0f
    private var lastAt = 0L

    // on its way out: from where it was let go to where it is gone
    private val held = RectF()
    private val gone = RectF()
    private var heldShare = 1f
    private var way = 1
    private val leaving = FloatValueHolder(0f)
    private var spring: SpringAnimation? = null

    override fun preparePreCommitClosingRectMovement(swipeEdge: Int) {
        startClosingRect.set(backAnimRect)
        targetClosingRect.set(backAnimRect)
    }

    override fun preparePreCommitEnteringRectMovement() {
        startEnteringRect.set(backAnimRect)
        targetEnteringRect.set(backAnimRect)
    }

    /** Not used: the way out is a spring. */
    override fun getPostCommitAnimationDuration() = 0L

    override fun startBackAnimation(backMotionEvent: BackMotionEvent) {
        stopLeaving()
        super.startBackAnimation(backMotionEvent)
        val tuning = LoxyPages.tuning(context)
        pages = LoxyPages.plan(context)
        plan = BackPlan(pages.style, tuning)
        screen.set(backAnimRect)
        currentClosingRect.set(screen)
        side =
            when (backMotionEvent.swipeEdge) {
                EDGE_LEFT -> 1
                EDGE_RIGHT -> -1
                else -> 0
            }
        touch.set(backMotionEvent.touchX, backMotionEvent.touchY)
        share = 1f
        speed = 0f
        lastAt = 0L
    }

    override fun onGestureProgress(backEvent: BackEvent) {
        if (closingTarget == null || enteringTarget == null || screen.isEmpty) return
        val reach = backEvent.progress
        val eased = Interpolators.BACK_GESTURE.getInterpolation(reach)
        gestureProgress = eased
        val dx = if (side == 0) 0f else backEvent.touchX - touch.x
        val dy = if (side == 0) 0f else backEvent.touchY - touch.y
        plan.at(eased, reach, side, dx, dy, screen, cornerRadius, density(), frame)
        currentClosingRect.set(frame.window)
        share = pages.share(eased, reach, side)
        show(1f)
        background.customizeStatusBarAppearance(currentClosingRect.top.toInt())
        measure(currentClosingRect.centerX(), backEvent.frameTimeMillis)
    }

    private fun measure(x: Float, now: Long) {
        if (lastAt != 0L && now > lastAt) {
            speed = (speed + ((x - lastX) * 1000f / (now - lastAt)).coerceIn(-TOP_SPEED, TOP_SPEED)) / 2f
        }
        if (now > lastAt) {
            lastX = x
            lastAt = now
        }
    }

    override fun onGestureCommitted(velocity: Float) {
        val closing = closingTarget?.leash
        val entering = enteringTarget?.leash
        if (closing == null || entering == null || !closing.isValid || !entering.isValid || screen.isEmpty) {
            finishAnimation()
            return
        }
        held.set(currentClosingRect)
        heldShare = share
        way = if (side != 0) side else LoxyPages.way(context)
        pages.gone(held, screen, way, MARGIN * density(), gone)
        val room = gone.centerX() - held.centerX()
        val start = if (abs(room) > 1f) (speed / room).coerceIn(0f, FASTEST) else 0f
        leaving.value = 0f
        val curve = PagePlan.curve(LoxyPages.tuning(context))
        spring =
            SpringAnimation(leaving, REACH)
                .setSpring(SpringForce(REACH).setStiffness(curve.stiffness).setDampingRatio(curve.damping))
                .setMinimumVisibleChange(1f)
                .setStartValue(0f)
                .setStartVelocity(start * REACH)
                .also { s ->
                    s.addUpdateListener { _, value, _ -> leave(value / REACH) }
                    s.addEndListener { _, canceled, _, _ ->
                        if (!canceled) {
                            leave(1f)
                            spring = null
                            finishAnimation()
                        }
                    }
                    s.start()
                }
    }

    /** @param e 0 = as the finger left it, 1 = the page is gone */
    private fun leave(e: Float) {
        val on = e.coerceIn(0f, 1f)
        currentClosingRect.setInterpolatedRectF(held, gone, on)
        share = heldShare * (1f - on)
        show(pages.leaving(on))
        if (on > 1f - BackAnimationConstants.UPDATE_SYSUI_FLAGS_THRESHOLD) background.resetStatusBarCustomization()
    }

    private fun show(alpha: Float) {
        val w = screen.width()
        pages.under(share, if (side != 0) side else way, w, under)
        currentEnteringRect.set(screen)
        currentEnteringRect.scaleCentered(under.scale)
        currentEnteringRect.offset(under.x, under.y)
        applyTransform(enteringTarget?.leash, currentEnteringRect, 1f)
        applyTransform(closingTarget?.leash, currentClosingRect, alpha)
        scrimLayer?.let { if (it.isValid) transaction.setAlpha(it, under.dim) }
        applyTransaction()
    }

    override fun finishAnimation() {
        stopLeaving()
        background.resetStatusBarCustomization()
        screen.setEmpty()
        super.finishAnimation()
    }

    private fun stopLeaving() {
        val s = spring ?: return
        spring = null
        s.cancel()
    }

    private fun density() = context.resources.displayMetrics.density

    private companion object {
        /** The spring's own unit: a thousandth of the way. */
        const val REACH = 1000f
        const val TOP_SPEED = 6000f
        const val FASTEST = 16f
        const val MARGIN = 8f
    }
}
