/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.lockscreen

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.AmbientDisplayConfiguration
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Choreographer
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.loxy.loxyGlassOfPart
import com.loxy.common.LoxyAodLook
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyCanvasStore
import com.loxy.common.LoxyDays
import com.loxy.common.LoxyFacts
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySpringValue
import com.loxy.common.LoxySprings
import com.loxy.drawing.LoxyBatteryStyle
import com.loxy.drawing.LoxyCanvasBattery
import com.loxy.drawing.charge.ChargePainter
import com.loxy.drawing.lock.LockParts
import com.loxy.drawing.lock.LockPiece
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/**
 * The Loxy lock screen / AOD canvas (LOXY_KILIT_AOD_DUZENLEYICI.md §9.3): draws the elements of
 * the layout document that are not hosted views (date, LED matrix, text, battery, shortcuts)
 * at their grid cells, the lock canvas while the screen is on and the AOD canvas while dozing.
 * The same [LoxyCanvasRenderer] draws the editor's preview.
 */
@Composable
fun LoxyCanvasLayer(modifier: Modifier = Modifier, covered: () -> Boolean = { false }) {
    val aside = rememberLoxyChargeEffect()
    val host = remember { arrayOfNulls<LoxyCanvasHost>(1) }
    val light = LoxyCanvasSource.let { it.start(LocalContext.current); it.lightWallpaper }
    AndroidView(
        factory = { ctx -> LoxyCanvasHost(ctx).also { host[0] = it } },
        // the glass under the pieces lies outside Compose: it is told how much of the lock screen is there
        modifier = modifier.fillMaxSize().loxyGlassOfPart { host[0]?.bed },
        // Item 121g: read here, not in the caller's composition. The update block runs again
        // by itself when the state it read changes; the lock screen around it does not
        // recompose when the PIN pad comes or goes.
        update = {
            it.canvas.setCovered(covered())
            it.canvas.setAside(aside.value)
            it.canvas.setLightWallpaper(light)
        },
    )
}

/** Item 399: the view that writes, over the glass its pieces lie on. */
class LoxyCanvasHost(context: Context) : FrameLayout(context) {
    private val parts = LockParts()
    val bed = LoxyPieceBed(context, parts)
    val canvas = LoxyCanvasView(context, parts, bed)

    init {
        addView(bed, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(canvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
}

@SuppressLint("ViewConstructor")
class LoxyCanvasView(context: Context, private val parts: LockParts, private val bed: LoxyPieceBed) : View(context) {
    private val renderer = LoxyCanvasRenderer()
    /** The battery element is the battery the user chose for the status bar. */
    private val batteryArt = LoxyCanvasBattery()
    private val state = LoxyCanvasRenderer.State().also {
        it.batteryArt = batteryArt
        it.parts = parts
    }
    private val main = Handler(Looper.getMainLooper())
    private val area = Rect()
    private var layout: LoxyCanvasLayout? = null
    private var aod = false
    /** Item 317.13: 0 = the lock canvas .. 1 = the AOD's; their elements travel between the two on a spring. */
    private val turn = LoxySpringValue(0f, floatArrayOf(260f, 1f)) { _, _, _ -> moved() }
    private var ledLoop = false
    /**
     * Loxy (item 121g): the PIN pad (bouncer) covers the lock screen. Its LED matrices pause
     * behind it: each LED frame redrew the whole lock screen window and SurfaceFlinger blurred it
     * again, 10-12 times a second while the PIN was typed. Item 301: nothing of it is drawn there either, as
     * nothing of Android's lock screen is.
     */
    private var covered = false
    /** 1 = there .. 0 = gone while the charging animation writes its level over the middle of the screen. */
    private var aside = false
    private val present = LoxySpringValue(1f, LoxySprings.BASELINE) { _, _, _ -> moved() }

    // Item 399: the pieces and the live matrix. Frames only while something of them moves ([LockParts.step]), then one
    // look at the moment something changes by itself ([LockParts.next]), else nothing until the phone tells something.
    private var partsRun = false
    private var partsLast = 0L
    private var seen = false
    /** What LoxyServices knows was taken over once: from then on what is new has just happened. */
    private var factsRead = false
    private val partsLater = Runnable { turnParts() }
    private val partsTick = Choreographer.FrameCallback { now -> partsFrame(now) }
    /** On the AOD the processor sleeps between two minutes: awake until what has begun is over, and never longer. */
    private val wake =
        context
            .getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SystemUI:LoxyMatrix")
            ?.apply { setReferenceCounted(false) }
    private val notices =
        LoxyLockNotices.Listener { n ->
            parts.facts.waiting = n
            told()
        }
    /** The way to the AOD and back begins with the phone falling asleep or waking, not when Android has said so to all. */
    private val sleep =
        LoxyWake.Listener {
            updateAod()
            turnParts()
            invalidate()
            updateLedLoop()
            updateChargeLoop()
        }
    private val factsObserver =
        object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = readFacts()
        }
    private var ledStart = 0L
    /**
     * AOD: the LED matrices play for [AOD_LED_MS] after the screen goes to AOD, then hold the
     * frame they reached (like an AOD GIF). Each animated frame recomposites the whole screen on
     * the GPU; a matrix looping at 4 frames/s all night cost battery (12 Nov measurement).
     */
    private var aodLedUntil = 0L
    /** The LED time held while the AOD animation is over; -1 = playing. */
    private var frozenLedTime = -1L

    // AOD charging (items 23, 317.8): the charging animation's battery with the measured power, still. It springs up
    // once; after that nothing moves, so the display stack is not woken for it.
    private var chargeShown = false
    private var lastWattsRead = 0L
    private var voltageMv = 0
    private val chargeTarget = RectF()
    private var ownBattery = false

    // Item 403.9: what today is called stands beside the date; days that follow the moon come from the phone's calendar
    private var dayNames = true
    private var holiday: String? = null
    private var holidayDay = 0L

    private fun dayName(now: Long): String? {
        if (!dayNames) return null
        return LoxyDays.name(now) ?: holiday?.takeIf { DateUtils.isToday(holidayDay) }
    }
    private val chargePainter = ChargePainter()
    private val chargeBorn =
        LoxySpringValue(0f, floatArrayOf(200f, 0.75f)) { _, _, _ -> invalidate() }

    /**
     * Finding 327: this phone has no doze brightness sensor, so Android never dimmed the wallpaper that stays on the AOD.
     * Whether it stays there, and is dimmed by this layer below everything else of the lock screen.
     */
    private var wallpaperStays = false
    private val observer =
        object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = reload()
        }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) battery(intent)
                turnParts()
                invalidate()
                updateLedLoop()
                updateChargeLoop()
            }
        }

    private val ledTick =
        Choreographer.FrameCallback {
            if (!ledLoop) return@FrameCallback
            if (aod && SystemClock.uptimeMillis() >= aodLedUntil) {
                frozenLedTime = SystemClock.uptimeMillis() - ledStart
                ledLoop = false
                invalidate()
                return@FrameCallback
            }
            invalidate()
            scheduleLed()
        }

    init {
        state.density = resources.displayMetrics.density
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        context.contentResolver.registerContentObserver(LoxyCanvasStore.URI, false, observer)
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(LoxyKeys.AOD_STYLE), false, observer)
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(LoxyKeys.SB_BATTERY_STYLE), false, observer)
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(LoxyKeys.MOMENTS), false, observer)
        val f =
            IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
            }
        context.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)?.let { battery(it) }
        context.contentResolver.registerContentObserver(LoxyFacts.URI, false, factsObserver)
        parts.facts.waiting = LoxyLockNotices.count
        LoxyLockNotices.add(notices)
        LoxyWake.add(sleep)
        updateAod()
        if (LoxyAodDirect.arriving()) {
            // item 404.7: from an app or the home screen, where there was no lock screen: it takes the AOD's shape while
            // it comes
            turn.snapTo(0f)
            turn.animateTo(1f)
        } else {
            turn.snapTo(if (aod) 1f else 0f)
        }
        reload()
        readFacts()
        updateChargeLoop()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        context.contentResolver.unregisterContentObserver(observer)
        context.contentResolver.unregisterContentObserver(factsObserver)
        LoxyLockNotices.remove(notices)
        LoxyWake.remove(sleep)
        stopParts()
        context.unregisterReceiver(receiver)
        ledLoop = false
        Choreographer.getInstance().removeFrameCallback(ledTick)
        chargeBorn.stop()
        turn.stop()
        present.stop()
    }

    private fun reload() {
        loader.execute {
            val l = LoxyCanvasStore.read(context.contentResolver)
            val stays =
                LoxyAodLook.onWallpaper(Settings.Secure.getString(context.contentResolver, LoxyKeys.AOD_STYLE))
            val battery = LoxyKeys.getString(context.contentResolver, LoxyKeys.SB_BATTERY_STYLE, LoxyBatteryStyle.PILL)
            val names = LoxyKeys.getInt(context.contentResolver, LoxyKeys.MOMENTS, 1) != 0
            main.post {
                dayNames = names
                layout = l
                batteryArt.style = battery
                wallpaperStays = stays
                moved()
                turnParts()
                updateLedLoop()
                updateChargeLoop()
            }
        }
    }

    private fun updateAod() {
        val now = LoxyWake.asleep
        if (now != aod || frozenLedTime >= 0 && !now) {
            // Entering AOD starts a new AOD play time; waking up plays freely again.
            frozenLedTime = -1L
            aodLedUntil = SystemClock.uptimeMillis() + AOD_LED_MS
        }
        if (now != aod) {
            // nobody watches a screen that was simply dark: the lock canvas is there at once then
            val watched = isShown && AmbientDisplayConfiguration(context).alwaysOnEnabled(context.userId)
            if (watched) turn.animateTo(if (now) 1f else 0f) else turn.snapTo(if (now) 1f else 0f)
            val at = SystemClock.uptimeMillis()
            if (now) parts.sleep(at) else parts.wake(at)
        }
        aod = now
    }

    private fun battery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        state.batteryPct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        state.plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val mv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        voltageMv = mv
        val ua =
            context
                .getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        state.watts =
            if (state.plugged && mv > 0 && ua != Int.MIN_VALUE) abs(ua) / 1e6f * mv / 1000f
            else -1f
        val f = parts.facts
        f.battery = state.batteryPct
        f.charging = state.plugged
        if (!state.plugged) f.fullIn = -1 else readFull()
        told()
    }

    // ------------------------------------------------------------------ the pieces and the matrix (item 399)

    /** What the phone knows, from LoxyServices; asked again whenever it says that something changed. */
    private fun readFacts() {
        loader.execute {
            val b = LoxyFacts.read(context.contentResolver)
            val day = DateFormat.is24HourFormat(context)
            main.post {
                parts.facts.take(b)
                holiday = b.getString(LoxyFacts.HOLIDAY)
                holidayDay = b.getLong(LoxyFacts.HOLIDAY_DAY)
                parts.facts.hours24 = day
                told()
                factsRead = true
            }
        }
    }

    /** When the battery is full, as the phone reckons it. */
    private fun readFull() {
        loader.execute {
            val ms = context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1L
            main.post { parts.facts.fullIn = if (ms > 0L && state.plugged) (ms / 60_000L).toInt() else -1 }
        }
    }

    /** Something of [LockParts.facts] is new. */
    private fun told() {
        parts.heard(SystemClock.uptimeMillis(), factsRead)
        turnParts()
        invalidate()
    }

    fun setLightWallpaper(light: Boolean) {
        val ink = if (light) 0xDE000000.toInt() else Color.WHITE
        if (ink == parts.ink) return
        parts.ink = ink
        invalidate()
    }

    /** Brings the pieces to this moment and lets them move there. */
    private fun turnParts() {
        main.removeCallbacks(partsLater)
        val l = layout ?: return
        if (!isAttachedToWindow || !seen || covered) return
        if (CANVASES.none { which -> l.canvas(which).any { parts.draws(it) } }) return
        val at = SystemClock.uptimeMillis()
        parts.facts.now = System.currentTimeMillis()
        val still = !ValueAnimator.areAnimatorsEnabled()
        // both: on the way from one to the other each of them is seen
        for (which in CANVASES) parts.prepare(l, which, at, still)
        val next = parts.next(l, if (aod) LoxyCanvasLayout.AOD else LoxyCanvasLayout.LOCK, at)
        if (next >= 0) main.postDelayed(partsLater, next)
        if (aod) wake?.acquire(AOD_MOVE_MS + next.coerceIn(0L, AOD_WAIT_MS))
        if (partsRun) return
        partsRun = true
        partsLast = 0L
        Choreographer.getInstance().postFrameCallback(partsTick)
    }

    private fun partsFrame(now: Long) {
        if (!partsRun) return
        val dt = if (partsLast == 0L) 1f / 60f else min(0.05f, (now - partsLast) / 1e9f)
        partsLast = now
        invalidate()
        if (parts.step(dt)) {
            Choreographer.getInstance().postFrameCallback(partsTick)
            return
        }
        partsRun = false
        // what comes next on the AOD by itself (the time after the weather) still needs the processor
        if (wake?.isHeld == true && !main.hasCallbacks(partsLater)) wake.release()
    }

    private fun stopParts() {
        partsRun = false
        main.removeCallbacks(partsLater)
        Choreographer.getInstance().removeFrameCallback(partsTick)
        if (wake?.isHeld == true) wake.release()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        seen = isVisible
        if (isVisible) turnParts() else stopParts()
    }

    /** The canvas, or what lies on it, is somewhere else than a moment ago: the glass goes along. */
    private fun moved() {
        layGlass()
        invalidate()
    }

    private fun layGlass() {
        measureArea()
        bed.place(layout, area, turn.value(), if (covered) 0f else present.value().coerceIn(0f, 1f))
    }

    private fun measureArea() {
        val insets = rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        // Item 120: the canvas starts below the notch, never in it.
        area.set(0, LoxyCanvasRenderer.canvasTop(this), width, height - (insets?.bottom ?: 0))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // a pane may have to be made: not in the middle of a layout
        if (changed) post { layGlass() }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        post { moved() }
        return super.onApplyWindowInsets(insets)
    }

    /**
     * Item 121g: pauses the LED matrices while the PIN pad covers the lock screen. They go on
     * from their own time when it shows again, as if they had kept playing.
     */
    fun setCovered(c: Boolean) {
        if (c == covered) return
        covered = c
        if (c) stopParts() else turnParts()
        moved()
        updateLedLoop(keepTime = true)
    }

    fun setAside(a: Boolean) {
        if (a == aside) return
        aside = a
        present.animateTo(if (a) 0f else 1f)
    }

    /** Whether [e] changes by itself: it has more than one frame, or an LED of it fails now and then (never on the AOD). */
    private fun moves(e: LoxyCanvasLayout.Element): Boolean =
        e.type == LoxyCanvasLayout.LED && !LoxyCanvasLayout.live(e) &&
            ((e.props.optJSONArray("frames")?.length() ?: 0) > 1 || !aod && LoxyCanvasRenderer.flickers(e))

    /** The LED matrices are redrawn only while one of the shown canvas [moves]. */
    private fun updateLedLoop(keepTime: Boolean = false) {
        val l = layout
        val canvas = if (aod) LoxyCanvasLayout.AOD else LoxyCanvasLayout.LOCK
        val want =
            isAttachedToWindow &&
                !covered &&
                l != null &&
                !(aod && frozenLedTime >= 0) &&
                l.canvas(canvas).any { moves(it) }
        if (want == ledLoop) return
        ledLoop = want
        if (want) {
            if (!keepTime || ledStart == 0L) {
                ledStart = SystemClock.uptimeMillis()
                if (aod) aodLedUntil = ledStart + AOD_LED_MS
            }
            scheduleLed()
        } else {
            Choreographer.getInstance().removeFrameCallback(ledTick)
        }
    }

    private fun scheduleLed() {
        // Loxy (item 121d): wake when a matrix shows its next frame (its own speed: at most 4
        // frames / s on the AOD (§8), 12 awake). A fixed 83 ms tick redrew the whole lock screen
        // ~10 times a second, and SurfaceFlinger composed it twice each time, while the default
        // 4 fps matrices changed 4 times. Once every "loop once" matrix shows its last frame,
        // nothing changes any more: no further tick.
        val delay = nextLedChangeMs() ?: return
        Choreographer.getInstance().postFrameCallbackDelayed(ledTick, delay)
    }

    /** Milliseconds until a LED matrix of the shown canvas looks different; null if none will. */
    private fun nextLedChangeMs(): Long? {
        val l = layout ?: return null
        val which = if (aod) LoxyCanvasLayout.AOD else LoxyCanvasLayout.LOCK
        val elapsed = SystemClock.uptimeMillis() - ledStart
        var next = Long.MAX_VALUE
        for (e in l.canvas(which)) {
            if (e.type != LoxyCanvasLayout.LED || LoxyCanvasLayout.live(e)) continue
            if (!aod && LoxyCanvasRenderer.flickers(e)) {
                next = min(next, LoxyCanvasRenderer.nextFlicker(e, elapsed) - elapsed)
            }
            val frames = e.props.optJSONArray("frames")?.length() ?: 0
            if (frames <= 1) continue
            // The same clamp and step as LoxyCanvasRenderer.drawLed.
            val fps = e.props.optInt("fps", 4).coerceIn(1, if (aod) 4 else 12).toLong()
            val step = elapsed * fps / 1000L
            if (LoxyCanvasRenderer.LOOP_ONCE == e.props.optString("loop", "") &&
                step >= frames - 1) {
                continue
            }
            // The first millisecond of the next step.
            val at = ((step + 1) * 1000L + fps - 1) / fps
            next = min(next, at - elapsed)
        }
        return if (next == Long.MAX_VALUE) null else next.coerceAtLeast(16L)
    }

    override fun onDraw(canvas: Canvas) {
        val dim = if (wallpaperStays) LoxyAodLook.WALLPAPER_DIM * turn.value() else 0f
        if (dim > 0.004f) canvas.drawColor(Color.argb((255 * min(1f, dim)).toInt(), 0, 0, 0))
        val l = layout ?: return
        measureArea()
        state.now = System.currentTimeMillis()
        state.day = dayName(state.now)
        state.dayInk = if (LoxyCanvasSource.lightWallpaper) 0xDE000000.toInt() else android.graphics.Color.WHITE
        state.doze = if (aod) 1f else 0f
        state.ledTimeMs =
            if (aod && frozenLedTime >= 0) frozenLedTime else SystemClock.uptimeMillis() - ledStart
        val a = present.value().coerceIn(0f, 1f)
        if (!covered && a > 0.004f) {
            val save = if (a < 0.996f) canvas.saveLayerAlpha(null, (255 * a).toInt()) else canvas.save()
            renderer.draw(canvas, l, area, state, turn.value())
            canvas.restoreToCount(save)
        }
        if (chargeShown) drawCharging(canvas, l)
    }

    // ------------------------------------------------------------------ AOD charging

    // Loxy 144: no AOD battery in "notch" mode (island only) or "off"
    private fun chargeAnimOn(): Boolean =
        (Settings.Secure.getString(context.contentResolver, CHARGE_ANIM_KEY) ?: "energy").let {
            it != "off" && it != "notch"
        }

    private fun updateChargeLoop() {
        val show = isAttachedToWindow && aod && state.plugged && layout != null && chargeAnimOn()
        if (show) readWatts()
        if (show == chargeShown) return
        chargeShown = show
        if (show) {
            chargeBorn.snapTo(0f)
            chargeBorn.animateTo(1f)
        }
        invalidate()
    }

    /**
     * The user's own AOD battery element shows the charge, or a battery of ours in the
     * largest free band of rows over the middle columns (never on top of an element).
     */
    private fun placeBattery(l: LoxyCanvasLayout) {
        val elements = l.canvas(LoxyCanvasLayout.AOD)
        val own =
            elements.firstOrNull {
                it.type == LoxyCanvasLayout.BATTERY ||
                    it.type == LoxyCanvasLayout.PIECE &&
                        it.props.optString(LoxyCanvasLayout.WHAT, "") == LockPiece.BATTERY
            }
        if (own != null) {
            LoxyCanvasRenderer.cellRect(own, area, LoxyCanvasLayout.AOD, chargeTarget)
            ownBattery = false
            return
        }
        ownBattery = true
        val rows = LoxyCanvasLayout.ROWS
        val busy = BooleanArray(rows)
        val midL = LoxyCanvasLayout.COLS / 2 - 1
        val midR = LoxyCanvasLayout.COLS / 2 + 1
        for (e in elements) {
            if (e.col + e.w <= midL || e.col >= midR) continue
            for (r in e.row until minOf(rows, e.row + e.h)) if (r >= 0) busy[r] = true
        }
        var bestStart = -1
        var bestLen = 0
        var r = 0
        while (r < rows) {
            if (busy[r]) {
                r++
                continue
            }
            val start = r
            while (r < rows && !busy[r]) r++
            // Prefer the lower band on a tie: the battery sits nearer the charging port.
            if (r - start >= bestLen) {
                bestLen = r - start
                bestStart = start
            }
        }
        val cellH = area.height() / rows.toFloat()
        if (bestLen == 0) {
            chargeTarget.set(area.left.toFloat(), area.exactCenterY() - cellH,
                area.right.toFloat(), area.exactCenterY() + cellH)
        } else {
            chargeTarget.set(area.left.toFloat(), area.top + bestStart * cellH,
                area.right.toFloat(), area.top + (bestStart + bestLen) * cellH)
        }
    }

    /** The power the charger gives; read again whenever the system reports the battery (never on a timer of ours). */
    private fun readWatts() {
        val now = SystemClock.uptimeMillis()
        if (voltageMv <= 0 || now - lastWattsRead < 1000L) return
        lastWattsRead = now
        val ua =
            context
                .getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        if (ua != Int.MIN_VALUE) state.watts = abs(ua) / 1e6f * voltageMv / 1000f
    }

    private fun drawCharging(c: Canvas, l: LoxyCanvasLayout) {
        placeBattery(l)
        if (!ownBattery || state.batteryPct < 0) return
        val d = state.density
        // A few pixels of drift each minute, so the battery does not burn in overnight.
        val minute = (System.currentTimeMillis() / 60_000L).toInt()
        val h = min(56f * d, chargeTarget.height() * 0.36f)
        chargePainter.still(
            c,
            chargeTarget.centerX() + ((minute * 7) % 9 - 4) * d,
            chargeTarget.centerY() - h * 0.25f + ((minute * 5) % 9 - 4) * d,
            h,
            state.batteryPct.coerceIn(0, 100),
            state.watts,
            chargeBorn.value(),
            0.85f,
        )
    }

    companion object {
        private val loader = Executors.newSingleThreadExecutor()
        private val CANVASES = arrayOf(LoxyCanvasLayout.LOCK, LoxyCanvasLayout.AOD)
        /** How long the LED matrices animate after the screen goes to AOD. */
        private const val AOD_LED_MS = 10_000L
        /** How long the lights of a matrix need at most to come to rest. */
        private const val AOD_MOVE_MS = 1_500L
        /** What comes by itself later than this waits for the next minute. */
        private const val AOD_WAIT_MS = 7_000L
        private const val CHARGE_ANIM_KEY = "loxy_charge_anim"
    }
}
