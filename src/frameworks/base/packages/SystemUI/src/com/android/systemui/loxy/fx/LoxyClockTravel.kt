/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.fx

import android.animation.ValueAnimator
import android.app.WindowConfiguration
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextPaint
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.FrameLayout
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.domain.interactor.KeyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.Edge
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.loxy.lockscreen.LoxyWake
import com.android.systemui.loxy.statusbar.LoxyClockPositioner
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.statusbar.policy.Clock
import com.loxy.common.LoxyClockPlaces
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySprings
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Item 404.6 ([LoxyKeys.UNLOCK_CLOCK]): while the phone unlocks, the lock screen's clock does not vanish. It moves to the
 * clock of the next screen, like ColorOS's: to the clock on the home screen when there is one, else into the status bar.
 *
 * What moves is a copy in the effects' window, made of the very outlines the clock shows ([LoxyClockPlaces]). It starts as
 * the same glass and gives it up while it shrinks; its numerals flow from the lock screen's arrangement into the other
 * one's and take that clock's letters just before they arrive. One spring carries all of it and follows the keyguard's own
 * transition, so a finger that lets go early gets the clock back.
 */
@SysUISingleton
class LoxyClockTravel
@Inject
constructor(
    private val context: Context,
    private val transitionInteractor: KeyguardTransitionInteractor,
    private val overlay: LoxyFxOverlay,
    @Application private val scope: CoroutineScope,
    @Background private val workers: CoroutineDispatcher,
) {
    private var flight: Flight? = null

    fun start() {
        scope.launch { merge(toGone(KeyguardState.LOCKSCREEN), toGone(KeyguardState.AOD)).collect { onStep(it) } }
    }

    private fun toGone(from: KeyguardState) =
        transitionInteractor.transition(
            edge = Edge.create(from = from, to = Scenes.Gone),
            edgeWithoutSceneContainer = Edge.create(from = from, to = KeyguardState.GONE),
        )

    private fun onStep(step: TransitionStep) {
        when (step.transitionState) {
            TransitionState.STARTED -> depart()
            TransitionState.RUNNING -> flight?.follow(step.value)
            TransitionState.FINISHED -> flight?.gone()
            TransitionState.CANCELED -> flight?.back()
        }
    }

    private fun depart() {
        flight?.over = true
        flight = null
        if (!LoxyPrefs.getBool(context, LoxyKeys.UNLOCK_CLOCK, true) || !ValueAnimator.areAnimatorsEnabled()) return
        val look = LoxyClockPlaces.Look()
        val source = LoxyClockPlaces.find(look) ?: return
        val f = Flight(source, look)
        flight = f
        overlay.play(f)
        scope.launch {
            val below = withContext(workers) { below() }
            if (flight === f) f.aim(goal(below, f))
        }
    }

    /** What the lock screen uncovers. */
    private class Below(val home: Boolean, val bar: Boolean)

    private fun below(): Below =
        try {
            val task = ActivityManagerWrapper.getInstance().runningTask
            Below(
                home = task == null || task.topActivityType == WindowConfiguration.ACTIVITY_TYPE_HOME,
                bar = task == null || task.requestedVisibleTypes and WindowInsets.Type.statusBars() != 0,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "what lies under the lock screen is not known", e)
            Below(home = false, bar = false)
        }

    private fun goal(below: Below, f: Flight): Goal? {
        if (below.home) {
            val home = LoxyClockPlaces.HomeClock.read(LoxyPrefs.getString(context, LoxyKeys.HOME_CLOCK_AT, ""))
            if (home != null) return HomeGoal(home, f)
        }
        val clock = LoxyClockPositioner.seat ?: return null
        return if (below.bar && BarGoal.seated(clock)) BarGoal(clock) else null
    }

    // ------------------------------------------------------------------ where it goes

    /** One character of the clock it moves to. */
    private class Mark(
        val char: Char,
        /** Its outline around the clock's own origin; null: the numerals keep their shapes. */
        val shape: Path?,
        /** Its middle, from that origin. */
        val x: Float,
        val y: Float,
    )

    private abstract class Goal {
        val marks = ArrayList<Mark>()
        /** Height of its figures (px). */
        var figure = 1f

        /** The clock's origin on the screen now. */
        abstract fun at(out: PointF)

        /** The colour its letters have now; 0: the numerals keep their own. */
        abstract fun ink(): Int

        /** It draws nothing until the numerals are there. */
        open fun hold(on: Boolean) {}

        /** It stands where the numerals arrived: their copy may go. */
        open fun shows() = true
    }

    /** The clock of the status bar. */
    private class BarGoal(private val clock: Clock) : Goal() {
        private val x: Float
        private val y: Float
        private val spot = IntArray(2)

        init {
            val paint = TextPaint(clock.paint)
            val text = clock.text.toString()
            val zero = Rect()
            paint.getTextBounds("0", 0, 1, zero)
            figure = max(1f, zero.height().toFloat())
            x = clock.compoundPaddingLeft + (clock.layout?.getLineLeft(0) ?: 0f)
            y = clock.baseline.toFloat()
            val widths = FloatArray(text.length)
            paint.getTextWidths(text, widths)
            var at = 0f
            val box = RectF()
            for (i in text.indices) {
                if (!text[i].isWhitespace()) {
                    val shape = Path()
                    paint.getTextPath(text, i, i + 1, at, 0f, shape)
                    shape.computeBounds(box, true)
                    marks.add(Mark(text[i], shape, box.centerX(), zero.exactCenterY()))
                }
                at += widths[i]
            }
        }

        override fun at(out: PointF) {
            clock.getLocationOnScreen(spot)
            out.set(spot[0] + x, spot[1] + y)
        }

        override fun ink() = clock.currentTextColor

        override fun hold(on: Boolean) = clock.setLoxyAwaits(on)

        override fun shows() = clock.isShown && clock.alpha > 0.99f

        companion object {
            fun seated(c: Clock) =
                c.isAttachedToWindow && c.visibility != View.GONE && c.width > 0 && !c.text.isNullOrEmpty()
        }
    }

    /** A clock on the home screen: what is known is where its numerals stand, or its dial. */
    private class HomeGoal(home: LoxyClockPlaces.HomeClock, f: Flight) : Goal() {
        init {
            val time = f.time()
            if (home.picture) {
                val dial = home.rows[0]
                figure = max(1f, min(dial.height() * 0.3f, dial.width() * 0.55f / max(1f, f.wide(time))))
                row(f, time, dial.centerX(), dial.centerY(), 0f)
            } else {
                figure = max(1f, home.rows[0].height())
                val hours = time.substringBefore(':')
                val minutes = time.substringAfter(':')
                if (home.rows.size > 1) {
                    row(f, hours, home.rows[0].centerX(), home.rows[0].centerY(), home.rows[0].width())
                    row(f, minutes, home.rows[1].centerX(), home.rows[1].centerY(), home.rows[1].width())
                } else {
                    row(f, time, home.rows[0].centerX(), home.rows[0].centerY(), home.rows[0].width())
                }
            }
        }

        /** [text] in one line around ([x], [y]), [room] wide (0: as wide as it is). */
        private fun row(f: Flight, text: String, x: Float, y: Float, room: Float) {
            val wide = f.wide(text) * figure
            val stretch = if (room > 0f && wide > 0f) room / wide else 1f
            var at = x - wide * stretch / 2f
            for (c in text) {
                val w = f.wide(c.toString()) * figure * stretch
                marks.add(Mark(c, null, at + w / 2f, y))
                at += w
            }
        }

        override fun at(out: PointF) = out.set(0f, 0f)

        override fun ink() = 0
    }

    // ------------------------------------------------------------------ the copy on its way

    /** One character that moves, comes or goes. */
    private class Numeral(
        val char: Char,
        val shape: Path?,
        /** Middle on the lock screen; of one that only comes: where it would stand. */
        val x: Float,
        val y: Float,
        /** Its width in heights of a figure. */
        val wide: Float,
    ) {
        var mark: Mark? = null
    }

    private inner class Flight(
        private val source: LoxyClockPlaces.Source,
        private val look: LoxyClockPlaces.Look,
    ) : FxPiece {
        override val key = KEY

        /** Something else took over: it ends with the next frame. */
        var over = false

        private val numerals = ArrayList<Numeral>()
        /** Characters the lock screen's clock did not have. */
        private val coming = ArrayList<Mark>()
        private val spring: FxSpring
        private val box = RectF()
        private var cx = 0f
        private var cy = 0f

        private var goal: Goal? = null
        private var aimed = false
        private val origin = PointF()
        /** Middle of the marks that numerals go to, from the goal's origin. */
        private var gx = 0f
        private var gy = 0f

        private var waited = 0f
        private var lifted = false
        private var finished = false
        private var returning = false
        private var frames = 0
        private var idle = 0f

        private var lens: View? = null
        private val whole = Path()
        private var pieces: Array<Path>? = null
        private val rest = FloatArray(6)
        private var glass = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            val speed = LoxyPrefs.getInt(context, LoxyKeys.MOTION_SPEED, LoxySprings.MOTION_SPEED_DEFAULT) / 100f
            val bounce = (LoxyPrefs.getInt(context, LoxyKeys.MOTION_BOUNCE, 50) - 50) / 250f
            spring = FxSpring(0f, STIFFNESS * speed * speed, (DAMPING - bounce).coerceIn(0.6f, 1.1f))
            val one = RectF()
            for (i in look.shapes.indices) {
                val shape = look.shapes[i]
                shape.computeBounds(one, true)
                if (one.isEmpty) continue
                if (numerals.isEmpty()) box.set(one) else box.union(one)
                whole.addPath(shape)
                numerals.add(Numeral(look.text[i], shape, one.centerX(), look.lines[i], one.width() / look.figure))
            }
            cx = box.centerX()
            cy = box.centerY()
            glass = look.glass && look.kind > 0
        }

        /** "12:35", the seconds left out. */
        fun time(): String {
            val digits = numerals.filter { it.char.isDigit() }
            val seconds = numerals.count { it.char == ':' } > 1
            val n = if (seconds) digits.size - 2 else digits.size
            val s = StringBuilder()
            for (i in 0 until n) {
                if (i == n - 2) s.append(':')
                s.append(digits[i].char)
            }
            return s.toString()
        }

        /** How wide [text] is in these numerals, in heights of a figure, the air between them included. */
        fun wide(text: String): Float {
            var w = 0f
            for (c in text) w += (numerals.firstOrNull { it.char == c }?.wide ?: if (c == ':') 0.18f else 0.6f) + AIR
            return w
        }

        fun aim(to: Goal?) {
            aimed = true
            goal = to ?: return
            // the minutes' last figure is the last of both: the pairs are made from there
            val from = numerals.filter { it.char.isDigit() }
            val shown = if (numerals.count { it.char == ':' } > 1) from.dropLast(2) else from
            val marks = to.marks
            var group = 0
            val there = ArrayList<Mark>()
            for (i in marks.indices) {
                if (marks[i].char.isDigit()) {
                    if (group < 2) there.add(marks[i])
                } else if (there.isNotEmpty()) {
                    group++
                }
            }
            var i = shown.size - 1
            var j = there.size - 1
            while (i >= 0 && j >= 0) shown[i--].mark = there[j--]
            val colon = marks.firstOrNull { it.char == ':' }
            if (colon != null) numerals.firstOrNull { it.char == ':' }?.mark = colon
            val taken = numerals.mapNotNull { it.mark }
            for (m in marks) if (m !in taken && m.shape != null) coming.add(m)
            if (taken.isEmpty()) {
                goal = null
                return
            }
            gx = (taken.minOf { it.x } + taken.maxOf { it.x }) / 2f
            gy = (taken.minOf { it.y } + taken.maxOf { it.y }) / 2f
        }

        fun follow(value: Float) {
            // the lock screen has left at a third of the keyguard's way; the clock is on its own way then
            if (!returning) spring.target = (value / 0.35f).coerceIn(0f, 1f)
        }

        fun gone() {
            finished = true
            spring.target = 1f
            // the lock screen is not seen any more: its clock may be whole again for the next time
            source.setAway(false)
        }

        fun back() {
            returning = true
            spring.target = 0f
        }

        override fun step(dt: Float): Boolean {
            if (over || (finished && LoxyWake.asleep)) return true
            waited += dt
            if (!lifted) {
                if (returning) return true
                if (aimed && goal == null) return true
                if (!aimed) return waited > LONGEST_WAIT
                if (glass && !ready() && waited < GLASS_WAIT) return false
                lift()
            }
            spring.step(dt)
            place()
            if (!spring.settled(0.004f)) {
                frames = 0
                return false
            }
            if (spring.target <= 0f && returning) {
                // the clock itself is drawn first, then the copy goes
                if (frames++ == 0) {
                    goal?.hold(false)
                    source.setAway(false)
                }
                return frames > 2
            }
            if (spring.target >= 1f && finished) {
                val g = goal ?: return true
                if (frames == 0) g.hold(false)
                idle += dt
                if (g.shows() || idle > 0.7f) frames++
                return frames > 2
            }
            return false
        }

        private fun ready(): Boolean {
            val v = lens ?: return false
            val p = pieces ?: return false
            return v.setLoxyGlassPieces(p, rest)
        }

        private fun lift() {
            lifted = true
            // the lock screen has begun to move by now: the copy starts from where its clock stands this moment
            val now = LoxyClockPlaces.Look()
            if (source.look(now) && now.shapes.size == look.shapes.size && now.shapes.isNotEmpty()) {
                val b = RectF()
                val a = RectF()
                now.shapes[0].computeBounds(b, true)
                look.shapes[0].computeBounds(a, true)
                dx = b.left - a.left
                dy = b.top - a.top
            }
            if (glass && !ready()) glass = false
            lens?.visibility = if (glass) View.VISIBLE else View.INVISIBLE
            source.setAway(true)
            goal?.hold(true)
        }

        private var dx = 0f
        private var dy = 0f

        override fun attach(root: ViewGroup) {
            if (!glass) return
            val pad = (look.figure * 0.12f + 4f * overlay.density).roundToInt()
            val left = box.left.roundToInt() - pad
            val top = box.top.roundToInt() - pad
            val w = box.width().roundToInt() + 2 * pad
            val h = box.height().roundToInt() + 2 * pad
            val shape = Path(whole)
            shape.offset(-left.toFloat(), -top.toFloat())
            val v = View(root.context)
            v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            v.outlineProvider =
                object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) = outline.setPath(shape)
                }
            v.setLoxyGlassKind(look.kind)
            v.setLoxyGlassGround(look.ground)
            if (look.tint != 0) v.setLoxyGlassTint(look.tint)
            v.pivotX = cx - left
            v.pivotY = cy - top
            v.translationX = left.toFloat()
            v.translationY = top.toFloat()
            root.addView(v, FrameLayout.LayoutParams(w, h))
            pieces = arrayOf(shape)
            rest[0] = v.pivotX
            rest[1] = v.pivotY
            rest[4] = 1f
            rest[5] = 1f
            lens = v
            lensX = left.toFloat()
            lensY = top.toFloat()
            // until it has its picture the clock below is seen, not a half-made copy; not 0, or its layer is not made
            v.alpha = 0.01f
        }

        private var lensX = 0f
        private var lensY = 0f

        override fun detach(root: ViewGroup) {
            lens?.let {
                it.setLoxyGlassPieces(null, null)
                root.removeView(it)
            }
            lens = null
            goal?.hold(false)
            source.setAway(false)
            if (flight === this) flight = null
        }

        /** Middle and size of the whole clock at this moment. */
        private var mx = 0f
        private var my = 0f
        private var size = 1f

        private fun place() {
            val g = goal ?: return
            val p = spring.value
            g.at(origin)
            mx = mix(cx + dx, origin.x + gx, p)
            my = mix(cy + dy, origin.y + gy, p)
            size = max(0.5f, mix(look.figure, g.figure, p))
            val v = lens ?: return
            val seen = if (glass) 1f - smooth(p / GLASS_GONE) else 0f
            v.alpha = seen * look.alpha
            v.visibility = if (seen > 0.004f) View.VISIBLE else View.INVISIBLE
            val k = size / look.figure
            v.scaleX = k
            v.scaleY = k
            v.translationX = lensX + mx - cx
            v.translationY = lensY + my - cy
        }

        override fun draw(canvas: Canvas, view: LoxyFxView) {
            if (!lifted) return
            val g = goal ?: return
            val p = spring.value
            // as long as it is glass the whole clock moves as one body; then the numerals find their places
            val flow = smooth((p - GLASS_GONE) / 0.6f)
            // with nothing to make glass of, the matt numerals take the clock's place at once
            val matt = if (glass) smooth(p / 0.24f) else if (look.plain) 1f else smooth(p / 0.2f)
            val letters = if (g.marks.any { it.shape != null }) smooth((p - 0.55f) / 0.35f) else 0f
            val leave = if (g.ink() == 0) 1f - smooth((p - 0.7f) / 0.26f) else 1f
            val ink = if (g.ink() == 0) look.ink else blend(look.ink, g.ink(), smooth(p))
            for (n in numerals) {
                val shape = n.shape ?: continue
                val m = n.mark
                val ax = (n.x - cx) / look.figure
                val ay = (n.y - cy) / look.figure
                val x = mx + size * (if (m == null) ax else mix(ax, (m.x - gx) / g.figure, flow))
                val y = my + size * (if (m == null) ay else mix(ay, (m.y - gy) / g.figure, flow))
                val part = if (m == null) 1f - smooth((p - GLASS_GONE) / 0.3f) else 1f
                // the lock screen's shape stands until the letter over it is whole: no dip in between
                val old = if (m?.shape == null) 1f else 1f - smooth((letters - 0.4f) / 0.6f)
                letter(canvas, shape, n.x, n.y, look.figure, x, y, faded(ink, matt * part * old * leave))
                if (m?.shape != null && letters > 0f) {
                    letter(canvas, m.shape, m.x, m.y, g.figure, x, y, faded(ink, matt * smooth(letters / 0.6f)))
                }
            }
            val come = smooth((p - 0.6f) / 0.35f)
            if (come > 0f) {
                for (m in coming) {
                    val shape = m.shape ?: continue
                    val x = mx + size * (m.x - gx) / g.figure
                    val y = my + size * (m.y - gy) / g.figure
                    letter(canvas, shape, m.x, m.y, g.figure, x, y, faded(ink, matt * come))
                }
            }
        }

        /** [shape], whose middle is ([sx], [sy]) at [figure] high, with its middle at ([x], [y]) in the size of now. */
        private fun letter(c: Canvas, shape: Path, sx: Float, sy: Float, figure: Float, x: Float, y: Float, ink: Int) {
            if (Color.alpha(ink) == 0) return
            paint.color = ink
            val k = size / figure
            c.save()
            c.translate(x, y)
            c.scale(k, k)
            c.translate(-sx, -sy)
            c.drawPath(shape, paint)
            c.restore()
        }
    }

    private companion object {
        const val TAG = "LoxyClockTravel"
        const val KEY = "clock"

        const val STIFFNESS = 230f
        const val DAMPING = 0.88f
        /** From here on the way it is matt numerals only. */
        const val GLASS_GONE = 0.3f
        /** Air between two numerals, in heights of a figure. */
        const val AIR = 0.1f
        /** Seconds the clock may stand still for the glass of its copy. */
        const val GLASS_WAIT = 0.08f
        const val LONGEST_WAIT = 0.25f

        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

        fun smooth(t: Float): Float {
            val x = t.coerceIn(0f, 1f)
            return x * x * (3f - 2f * x)
        }

        fun faded(color: Int, share: Float) =
            (color and 0xFFFFFF) or ((Color.alpha(color) * share.coerceIn(0f, 1f)).roundToInt() shl 24)

        fun blend(a: Int, b: Int, t: Float) =
            Color.argb(
                mix(Color.alpha(a).toFloat(), Color.alpha(b).toFloat(), t).roundToInt(),
                mix(Color.red(a).toFloat(), Color.red(b).toFloat(), t).roundToInt(),
                mix(Color.green(a).toFloat(), Color.green(b).toFloat(), t).roundToInt(),
                mix(Color.blue(a).toFloat(), Color.blue(b).toFloat(), t).roundToInt(),
            )
    }
}
