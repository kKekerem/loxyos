/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.animation.ValueAnimator
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.loxy.common.LoxySpringValue

/**
 * Rows that come, go and make room on a page of Loxy UI do all of it at once and on springs (Madde 24): what comes rises a
 * little into its place, what goes fades where it is, the others slide. RecyclerView's own animator does these three one
 * after the other, each for a fixed time.
 */
class LoxyRowSprings : SimpleItemAnimator() {
    private enum class Kind { ADD, REMOVE, MOVE }

    private inner class Run(val row: RecyclerView.ViewHolder, val kind: Kind, val from: Float) {
        val view: View = row.itemView
        private val way = LoxySpringValue(0f, if (kind == Kind.REMOVE) LEAVE else COME) { v, _, done ->
            place(v)
            if (done) finish()
        }

        fun place(v: Float) {
            val q = v.coerceIn(0f, 1f)
            when (kind) {
                Kind.ADD -> {
                    view.alpha = q
                    view.translationY = (1f - v) * RISE * view.resources.displayMetrics.density
                }
                Kind.REMOVE -> view.alpha = 1f - q
                Kind.MOVE -> view.translationY = (1f - v) * from
            }
        }

        fun start() {
            tell(false)
            way.animateTo(1f)
        }

        fun stop() = way.stop()

        fun finish() {
            stop()
            waiting.remove(this)
            running.remove(this)
            view.alpha = 1f
            view.translationY = 0f
            tell(true)
            if (!isRunning()) dispatchAnimationsFinished()
        }

        private fun tell(end: Boolean) = when (kind) {
            Kind.ADD -> if (end) dispatchAddFinished(row) else dispatchAddStarting(row)
            Kind.REMOVE -> if (end) dispatchRemoveFinished(row) else dispatchRemoveStarting(row)
            Kind.MOVE -> if (end) dispatchMoveFinished(row) else dispatchMoveStarting(row)
        }
    }

    private val waiting = ArrayList<Run>()
    private val running = ArrayList<Run>()

    init {
        // a row whose text changed stays the same row
        supportsChangeAnimations = false
    }

    private fun add(row: RecyclerView.ViewHolder, kind: Kind, from: Float = 0f): Boolean {
        val run = Run(row, kind, from)
        run.place(0f)
        waiting += run
        return true
    }

    override fun animateAdd(row: RecyclerView.ViewHolder): Boolean {
        endAnimation(row)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            dispatchAddFinished(row)
            return false
        }
        return add(row, Kind.ADD)
    }

    override fun animateRemove(row: RecyclerView.ViewHolder): Boolean {
        endAnimation(row)
        if (!ValueAnimator.areAnimatorsEnabled()) {
            dispatchRemoveFinished(row)
            return false
        }
        return add(row, Kind.REMOVE)
    }

    override fun animateMove(row: RecyclerView.ViewHolder, fromX: Int, fromY: Int, toX: Int, toY: Int): Boolean {
        // still on its way from an earlier change: on from where it is
        val from = fromY + row.itemView.translationY - toY
        endAnimation(row)
        if (from == 0f || !ValueAnimator.areAnimatorsEnabled()) {
            dispatchMoveFinished(row)
            return false
        }
        return add(row, Kind.MOVE, from)
    }

    override fun animateChange(
        old: RecyclerView.ViewHolder, new: RecyclerView.ViewHolder?, fromLeft: Int, fromTop: Int, toLeft: Int, toTop: Int,
    ): Boolean {
        if (old === new) return animateMove(old, fromLeft, fromTop, toLeft, toTop)
        dispatchChangeFinished(old, true)
        if (new != null) dispatchChangeFinished(new, false)
        return false
    }

    override fun runPendingAnimations() {
        val now = ArrayList(waiting)
        waiting.clear()
        running += now
        now.forEach { it.start() }
    }

    override fun endAnimation(row: RecyclerView.ViewHolder) {
        for (run in (waiting + running).filter { it.row === row }) run.finish()
    }

    override fun endAnimations() {
        for (run in waiting + running) run.finish()
    }

    override fun isRunning(): Boolean = waiting.isNotEmpty() || running.isNotEmpty()

    private companion object {
        val COME = floatArrayOf(420f, 0.9f)
        val LEAVE = floatArrayOf(700f, 1f)

        /** How far below its place a new row starts (dp). */
        const val RISE = 14f
    }
}
