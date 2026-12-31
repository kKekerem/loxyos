/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxySpringValue
import com.loxy.parca.ParcaAnahtar
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaKaydirici
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSembol
import com.loxy.parca.ParcaYazi

/** [there]: the view has its place on its page. */
fun View.present(there: Boolean) {
    if (isVisible != there) isVisible = there
}

/** What a line of a tile's page says; the line is touched only when that changes. */
data class LoxyLine(
    val title: String,
    val more: String? = null,
    /** A symbol of [ParcaSembol] in the disc in front of the title; -1 = no disc, or [picture]. */
    val symbol: Int = -1,
    /** [ParcaSembol.WIFI] and [ParcaSembol.SINYAL]: how many of their four parts are lit; -1 = no level. */
    val level: Int = -1,
    /** The connection is being made: the parts of [symbol] light up in turn. */
    val searching: Boolean = false,
    /** A drawing the thing brings itself (a mode); it is tinted like a symbol. */
    val picture: Drawable? = null,
    /** A colour pair of [LoxyColors]: what the disc and the second line wear while the thing is in use. */
    val color: IntArray = LoxyColors.BLUE,
    val on: Boolean = false,
    /** Small quiet signs at the end (a lock). */
    val signs: List<Int> = emptyList(),
    /** null = the line keeps the end it has (a switch, a button of its own). */
    val end: ParcaSatir.Aksesuar? = null,
    val enabled: Boolean = true,
)

/**
 * The switch at the end of a line. [turned] hears what the user does, never what the system reports. While the system
 * is still at what the user asked for, its old state does not pull the switch back under their finger.
 */
class LoxyLineSwitch(private val line: ParcaSatir) {
    var turned: (Boolean) -> Unit = {}
    /** The system did not do what was asked for in time. */
    var given: () -> Unit = {}

    private val knob: ParcaAnahtar = line.aksesuar(ParcaSatir.Aksesuar.ANAHTAR).anahtar()
    private var telling = false
    private var real = false
    private var wanted: Boolean? = null
    private val settle = Runnable {
        refuse()
        given()
    }

    init {
        knob.setDinleyici { _, on ->
            if (!telling) {
                want(on)
                turned(on)
            }
        }
    }

    /** What the system says. */
    var on: Boolean
        get() = knob.isChecked
        set(value) {
            real = value
            if (wanted == value) forget()
            if (wanted == null) put(value)
        }

    var there: Boolean
        get() = knob.isVisible
        set(value) {
            knob.visibility = if (value) View.VISIBLE else View.INVISIBLE
        }

    var enabled: Boolean
        get() = knob.isEnabled
        set(value) {
            knob.isEnabled = value
            line.isEnabled = value
        }

    /** Something else than the switch turned it; the system will say so in a moment. */
    fun expect(value: Boolean) {
        want(value)
        put(value)
    }

    /** What was asked for does not happen: back to what is real, once the touch that asked is over. */
    fun refuse() {
        forget()
        line.post { if (wanted == null) put(real) }
    }

    private fun want(value: Boolean) {
        forget()
        wanted = value
        line.postDelayed(settle, PATIENCE_MS)
    }

    private fun forget() {
        wanted = null
        line.removeCallbacks(settle)
    }

    private fun put(value: Boolean) {
        if (knob.isChecked == value) return
        telling = true
        knob.setChecked(value, line.isAttachedToWindow && line.isLaidOut)
        telling = false
    }

    private companion object {
        /** How long the system may take (a radio starts) before the switch shows its real state again. */
        const val PATIENCE_MS = 4000L
    }
}

/**
 * How loud a device is that the sound goes to. While a finger is on it, and for a moment after (the device still
 * reports the steps the finger went through), it does not follow the system.
 */
class LoxyLoudness(context: Context) : ParcaKaydirici(context) {
    var turned: (Int) -> Unit = {}
    /** The finger has left it. */
    var released: () -> Unit = {}

    private var touched = false
    private var held = false
    private var most = 0
    private var real = 0
    private var asked = 0
    private val settles = Runnable {
        if (!touched) {
            held = false
            asked = real
            setDeger(real.toFloat(), true)
        }
    }

    init {
        setUcSemboller(ParcaSembol.HOPARLOR_0, ParcaSembol.HOPARLOR_3)
        setVurgu(LoxyColors.pick(LoxyColors.PINK, resources.configuration.isNightModeActive))
        setDinleyici(
            object : Dinleyici {
                override fun degisti(k: ParcaKaydirici, deger: Float, kullanici: Boolean) {
                    if (!kullanici) return
                    hold()
                    val step = Math.round(deger)
                    if (step == asked) return
                    asked = step
                    turned(step)
                }

                override fun basladi(k: ParcaKaydirici) {
                    touched = true
                }

                override fun bitti(k: ParcaKaydirici) {
                    touched = false
                    hold()
                    released()
                }
            }
        )
    }

    private fun hold() {
        held = true
        removeCallbacks(settles)
        postDelayed(settles, SETTLES_MS)
    }

    /** What the system says. */
    fun show(now: Int, most: Int) {
        real = now
        if (most != this.most) {
            this.most = most
            setAralik(0f, most.toFloat())
        }
        if (held || touched) return
        asked = now
        setDeger(now.toFloat(), isAttachedToWindow && isLaidOut)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(settles)
        held = false
        touched = false
        super.onDetachedFromWindow()
    }

    private companion object {
        const val SETTLES_MS = 500L
    }
}

/**
 * 384.9: what a tile of the panel opens (the internet, Bluetooth, the modes, the screens to cast to): headings with
 * their switch, lines and buttons, all of them the Loxy parts, on the ONE glass platter of its host, so nothing here
 * is glass itself. What comes fades in on a spring, and what has to make room for it glides there.
 */
open class LoxyTilePage(context: Context) : LinearLayout(context) {
    private val motions = HashMap<View, Motion>()
    private var lively = false
    private var laidWidth = 0

    val dark: Boolean
        get() = resources.configuration.isNightModeActive

    init {
        orientation = VERTICAL
        setPadding(0, 0, 0, dp(16f))
    }

    protected fun dp(v: Float) = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics))

    /** The first content is in place; from here on changes are seen as movements. */
    fun ready() {
        if (!lively) post { lively = true }
    }

    // ------------------------------------------------------------------ what a page is made of

    /** The name of a group. Its switch: [LoxyLineSwitch]. */
    protected fun heading(name: String): ParcaSatir = line().bas(true).baslik(name)

    protected fun line(): ParcaSatir = row().also { addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }

    /** A line that a list puts in its place. */
    protected fun row(): ParcaSatir = ParcaSatir(context).ferah(true).camda(true)

    /** How loud the thing in the line above is; its ends stand under the ends of that line. */
    protected fun loudness(): LoxyLoudness =
        LoxyLoudness(context).also {
            it.layoutParams =
                LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    marginStart = dp(11f)
                    marginEnd = dp(16f)
                    bottomMargin = dp(4f)
                }
        }

    /** A few quiet words where a list would stand. */
    protected fun note(): TextView {
        val text = TextView(context)
        ParcaYazi.uygula(text, ParcaYazi.Stil.ALT_BASLIK)
        text.setTextColor(LoxyColors.ramp(dark).labelSecondary)
        text.setLinkTextColor(LoxyDesign.accent(context))
        text.setPaddingRelative(dp(LoxyDesign.ROW_SIDE), dp(2f), dp(LoxyDesign.ROW_SIDE), dp(12f))
        addView(text, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        text.isVisible = false
        return text
    }

    /** Why nothing happened, for as long as it takes to read. [at]: its place on the page. */
    protected inner class Answer(at: Int = childCount) {
        private val text = note()
        private val hush = Runnable { text.present(false) }

        init {
            text.gravity = Gravity.CENTER_HORIZONTAL
            if (at < childCount - 1) {
                val place = text.layoutParams
                removeView(text)
                addView(text, at, place)
            }
        }

        fun say(why: String) {
            text.text = why
            text.present(true)
            text.removeCallbacks(hush)
            text.postDelayed(hush, ANSWER_MS)
        }
    }

    protected fun button(text: String, symbol: Int, says: String = text): ParcaDugme =
        ParcaDugme(context)
            .tur(ParcaDugme.Tur.IKINCIL)
            .boy(ParcaDugme.Boy.BUYUK)
            .sembol(symbol)
            .yazi(text)
            .aciklama(says)
            .tamGenislik(true)
            .camda(true)

    /** Buttons beside each other; one that is not there leaves its room to the others. */
    protected fun buttons(vararg buttons: ParcaDugme): LinearLayout {
        val foot = LinearLayout(context)
        buttons.forEach { foot.addView(it, LayoutParams(0, WRAP_CONTENT, 1f)) }
        addView(
            foot,
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(8f)
                marginStart = dp(8f)
                marginEnd = dp(8f)
            },
        )
        return foot
    }

    // ------------------------------------------------------------------ what it shows

    fun ParcaSatir.say(line: LoxyLine) {
        val old = tag as? LoxyLine
        if (old == line) return
        tag = line
        baslik(line.title)
        alt(line.more?.takeIf { it.isNotBlank() })
        altRengi(if (line.on) LoxyColors.words(line.color, dark) else null)
        if (old == null || old.symbol != line.symbol || old.level != line.level || old.picture !== line.picture || old.color !== line.color || old.on != line.on) {
            // the same symbol stays: a network that gets stronger is not drawn anew
            val same = (daireSimgesi() as? ParcaSembol)?.takeIf { old?.symbol == line.symbol && it.id() == line.symbol }
            (same?.seviye(line.level / 4f) ?: disc(line))?.let { daire(it, line.color, line.on) }
        }
        if ((old?.searching ?: false) != line.searching) (daireSimgesi() as? ParcaSembol)?.arar(line.searching, this)
        if (old?.signs != line.signs) isaretler(*line.signs.toIntArray())
        if (line.end != null && old?.end != line.end) aksesuar(line.end)
        if (isEnabled != line.enabled) {
            isEnabled = line.enabled
            motion(this).light()
        }
    }

    private fun disc(line: LoxyLine): Drawable? =
        when {
            line.symbol >= 0 -> {
                val symbol = ParcaSembol.of(line.symbol, ParcaSembol.Agirlik.YARI_KALIN).optik()
                if (line.level >= 0) symbol.seviye(line.level / 4f) else symbol
            }
            // the picture may be on show elsewhere in another colour
            else -> line.picture?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it.mutate() }
        }

    /** One view of a [Stack]: [make] builds it when it comes, [dress] says what it shows now. */
    protected class Piece<V : View>(val name: String, val make: () -> V, private val dress: (V) -> Unit) {
        @Suppress("UNCHECKED_CAST") internal fun put(view: View) = dress(view as V)
    }

    /**
     * What stands under [head] and changes. A thing keeps its view as long as it is there, so it moves to its new place
     * instead of another one being drawn there.
     */
    protected inner class Stack(private val head: View) {
        private val views = LinkedHashMap<String, View>()

        fun show(pieces: List<Piece<*>>) {
            val now = pieces.distinctBy { it.name }
            val names = now.mapTo(HashSet()) { it.name }
            views.keys.filter { it !in names }.forEach { gone -> removeView(views.remove(gone)) }
            var at = indexOfChild(head) + 1
            now.forEach { piece ->
                var view = views[piece.name]
                if (view == null) {
                    view = piece.make()
                    views[piece.name] = view
                    addView(view, at, view.layoutParams ?: LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                } else if (indexOfChild(view) != at) {
                    val place = view.layoutParams
                    removeView(view)
                    addView(view, at, place)
                }
                piece.put(view)
                at++
            }
        }
    }

    /** A [Stack] of nothing but lines. */
    protected inner class Lines(head: View) {
        private val stack = Stack(head)

        fun <T> show(things: List<T>, key: (T) -> String, dress: (T, ParcaSatir) -> Unit) =
            stack.show(things.map { thing -> Piece(key(thing), ::row) { dress(thing, it) } })
    }

    // ------------------------------------------------------------------ how it moves

    private inner class Motion(private val view: View) {
        var top = NOWHERE
        private val slide = LoxySpringValue(0f, MOVE) { v, _, _ -> view.translationY = v }
        private val sight = LoxySpringValue(1f, MOVE) { _, _, _ -> light() }

        fun light() {
            view.alpha = sight.value().coerceIn(0f, 1f) * if (view.isEnabled) 1f else DIM
        }

        fun comes() {
            sight.snapTo(0f)
            sight.animateTo(1f)
        }

        fun glides(from: Int) {
            slide.snapTo(slide.value() + from)
            slide.animateTo(0f)
        }
    }

    private fun motion(view: View) = motions.getOrPut(view) { Motion(view) }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val moving = lively && laidWidth == r - l && isShown
        laidWidth = r - l
        motions.keys.retainAll { it.parent === this }
        children.forEach { child ->
            val m = motion(child)
            if (!child.isVisible) {
                m.top = NOWHERE
            } else {
                if (moving && m.top == NOWHERE) m.comes()
                if (moving && m.top != NOWHERE && m.top != child.top) m.glides(m.top - child.top)
                m.top = child.top
            }
        }
    }

    private companion object {
        const val NOWHERE = Int.MIN_VALUE
        /** What cannot be used now. */
        const val DIM = 0.4f
        const val ANSWER_MS = 4000L
        /** As the glass around the page grows ([com.android.systemui.loxy.ui.LoxySettle.size]). */
        val MOVE = floatArrayOf(380f, 1f)
    }
}

/**
 * A tile's page in a window of its own (the panel is not there to hold it): the same head as in the panel, a round
 * button at each side of the title, and the page scrolls under it.
 */
class LoxyTileSheet(
    context: Context,
    page: LoxyTilePage,
    close: () -> Unit,
    settings: ((View) -> Unit)?,
) : LinearLayout(context) {
    private val name = TextView(context)

    var title: CharSequence
        get() = name.text
        set(value) {
            name.text = value
        }

    init {
        orientation = VERTICAL
        val density = resources.displayMetrics.density
        fun dp(v: Float) = Math.round(v * density)
        ParcaYazi.uygula(name, ParcaYazi.Stil.GOVDE_KALIN)
        name.setTextColor(LoxyColors.ramp(page.dark).labelPrimary)
        name.gravity = Gravity.CENTER
        name.isAccessibilityHeading = true
        val head = FrameLayout(context)
        fun round(symbol: Int, says: Int, side: Int, tap: (View) -> Unit) {
            val button =
                ParcaDugme(context)
                    .tur(ParcaDugme.Tur.DAIRE)
                    .boy(ParcaDugme.Boy.ORTA)
                    .sembol(symbol)
                    .aciklama(context.getString(says))
                    .camda(true)
            button.setOnClickListener(tap)
            head.addView(button, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, side or Gravity.CENTER_VERTICAL))
        }
        head.addView(name, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        round(ParcaSembol.KAPAT, com.android.internal.R.string.close_button_text, Gravity.START) { close() }
        if (settings != null) round(ParcaSembol.AYARLAR, com.android.systemui.res.R.string.accessibility_quick_settings_settings, Gravity.END, settings)
        addView(
            head,
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(12f)
                marginStart = dp(8f)
                marginEnd = dp(8f)
                bottomMargin = dp(2f)
            },
        )
        val scroll = NestedScrollView(context)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(page, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // as high as the page wants, less when the screen has less
        addView(scroll, LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
    }
}
