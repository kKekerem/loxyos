/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.volume

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.android.systemui.loxy.qs.LoxyLine
import com.android.systemui.loxy.qs.LoxyLineSwitch
import com.android.systemui.loxy.qs.LoxyTilePage
import com.android.systemui.loxy.qs.present
import com.android.systemui.res.R
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.SliderState
import com.android.systemui.volume.panel.component.volume.slider.ui.viewmodel.SliderViewModel
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.parca.ParcaSegment
import com.loxy.parca.ParcaSembol
import com.loxy.parca.ParcaSutunKaydirici
import com.loxy.parca.ParcaYazi

/** One sound of the phone: how loud it is and who turns it. */
class LoxyLevel(val model: SliderViewModel, val state: SliderState)

/** What a component of AOSP's volume panel gives to [LoxySoundPage]; how it looks is the page's business. */
sealed interface LoxySoundPart {
    class Levels(val levels: List<LoxyLevel>) : LoxySoundPart

    /** Where the sound goes ([microphone]: where it comes from). [open] null: there is nothing to choose. */
    class Device(val line: LoxyLine, val microphone: Boolean, val open: (() -> Unit)?) : LoxySoundPart

    /** A switch, or one of several [options]. */
    class Choice(
        val name: String,
        val chosen: Int,
        val options: List<String> = emptyList(),
        val enabled: Boolean = true,
        val pick: (Int) -> Unit,
    ) : LoxySoundPart {
        constructor(name: String, on: Boolean, enabled: Boolean = true, turn: (Boolean) -> Unit) :
            this(name, if (on) 1 else 0, enabled = enabled, pick = { turn(it == 1) })
    }
}

/**
 * 384.10: the sounds of the phone, opened from the volume keys' slider: the same upright levels in the same colour as
 * Settings > Sound, then where the sound goes, then what is done to it. A tap on a level silences it and brings it back.
 */
class LoxySoundPage(context: Context) : LoxyTilePage(context) {
    private val columns =
        LinearLayout(context).also {
            it.clipChildren = false
            addView(
                it,
                LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = dp(14f)
                    bottomMargin = dp(14f)
                    marginStart = dp(8f)
                    marginEnd = dp(8f)
                },
            )
        }
    private val answer = Answer()
    private val output = line()
    private val input = line()
    private val levels = HashMap<String, Column>()
    private var shown = emptyList<String>()
    private val choices = HashMap<String, Chooser>()

    init {
        clipChildren = false
        output.present(false)
        input.present(false)
    }

    fun show(parts: Map<String, LoxySoundPart>) {
        val devices = parts.values.filterIsInstance<LoxySoundPart.Device>()
        output.device(devices.firstOrNull { !it.microphone })
        input.device(devices.firstOrNull { it.microphone })
        show(parts.values.filterIsInstance<LoxySoundPart.Levels>().flatMap { it.levels })
        parts.forEach { (key, part) ->
            if (part is LoxySoundPart.Choice) {
                choices.getOrPut("$key/${part.options.isEmpty()}") { Chooser(part.options.isEmpty()) }.show(part)
            }
        }
        choices.forEach { (key, chooser) ->
            val part = parts[key.substringBefore('/')] as? LoxySoundPart.Choice
            chooser.present(part != null && part.options.isEmpty() == chooser.switches)
        }
        if (shown.isNotEmpty()) ready()
    }

    private fun com.loxy.parca.ParcaSatir.device(part: LoxySoundPart.Device?) {
        present(part != null)
        if (part == null) return
        say(part.line)
        val open = part.open
        setOnClickListener(if (open == null) null else View.OnClickListener { open() })
        isClickable = open != null
    }

    // ------------------------------------------------------------------ the levels

    private fun show(now: List<LoxyLevel>) {
        // a level that has not been read yet has no name
        val heard = now.filter { it.state !is SliderState.Empty }.distinctBy { it.state.label }
        val names = heard.map { it.state.label }
        heard.forEach { levels.getOrPut(it.state.label) { Column() }.show(it) }
        if (names == shown || names.isEmpty()) return
        shown = names
        columns.removeAllViews()
        // four stand as wide as in the panel; more of them share the room
        val wide = dp(minOf(COLUMN, ROOM / names.size - GAP))
        val high = dp(if (resources.configuration.screenHeightDp < LOW_SCREEN) COLUMN_LOW else COLUMN_HIGH)
        names.forEach { levels.getValue(it).stand(wide, high) }
        levels.keys.retainAll(names.toSet())
    }

    private inner class Column {
        private val level = ParcaSutunKaydirici(context).camda(dark).dolu(LoxyColors.pick(LoxyColors.PINK, dark))
        private val name = TextView(context)
        private val body = LinearLayout(context)
        private lateinit var now: LoxyLevel
        private var held = false
        private var tapSays: String? = null
        private val settles = Runnable {
            held = false
            dress()
        }

        init {
            ParcaYazi.uygula(name, ParcaYazi.Stil.ALT_BASLIK)
            name.typeface = ParcaYazi.yuz(500)
            name.setTextColor(LoxyColors.ramp(dark).labelPrimary)
            name.gravity = Gravity.CENTER
            name.maxLines = 1
            name.ellipsize = android.text.TextUtils.TruncateAt.END
            // the level says it already
            name.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            body.orientation = VERTICAL
            body.gravity = Gravity.CENTER_HORIZONTAL
            body.clipChildren = false
            level.dinleyici(
                object : ParcaSutunKaydirici.Dinleyici {
                    override fun degisti(k: ParcaSutunKaydirici, seviye: Float) {
                        held = true
                        k.removeCallbacks(settles)
                        val range = now.state.valueRange
                        now.model.onValueChanged(now.state, range.start + seviye * (range.endInclusive - range.start))
                    }

                    override fun bitti(k: ParcaSutunKaydirici, seviye: Float) {
                        now.model.onValueChangeFinished()
                        // the system still reports the steps the finger went through
                        k.postDelayed(settles, SETTLES_MS)
                    }

                    override fun kapaliyken(k: ParcaSutunKaydirici) {
                        now.state.disabledMessage?.let(answer::say)
                    }
                }
            )
        }

        fun stand(wide: Int, high: Int) {
            body.removeAllViews()
            body.addView(level, LinearLayout.LayoutParams(wide, high))
            body.addView(name, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12f) })
            columns.addView(body, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }

        fun show(level: LoxyLevel) {
            now = level
            dress()
        }

        private fun dress() {
            val state = now.state
            name.text = state.label
            body.alpha = if (state.isEnabled) 1f else DIM
            level.kullanilir(state.isEnabled)
            level.contentDescription = state.a11yContentDescription
            level.stateDescription = state.a11yStateDescription
            level.dokununca(
                if (state.isMutable && state.isEnabled) Runnable { now.model.toggleMuted(now.state) } else null
            )
            if (tapSays != state.a11yClickDescription) {
                tapSays = state.a11yClickDescription
                ViewCompat.replaceAccessibilityAction(level, AccessibilityActionCompat.ACTION_CLICK, tapSays, null)
            }
            if (held || level.tutuluyor()) return
            val signs = now.model.signs.clone()
            if (state.icon?.resId == R.drawable.ic_volume_ringer_vibrate) signs[0] = ParcaSembol.AKILLI_TELEFON
            level.semboller(*signs)
            val range = state.valueRange
            val length = range.endInclusive - range.start
            level.seviye(if (length > 0f) (state.value - range.start) / length else 0f)
        }
    }

    // ------------------------------------------------------------------ what is done to the sound

    private inner class Chooser(val switches: Boolean) {
        private val row = line()
        private val turn = if (switches) LoxyLineSwitch(row) else null
        private val bar =
            if (switches) null
            else
                ParcaSegment(context).also {
                    it.setKoyu(dark)
                    // the part keeps room around itself for its moving glass
                    val side = dp(LoxyDesign.ROW_SIDE - 15f)
                    addView(
                        it,
                        LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            marginStart = side
                            marginEnd = side
                            bottomMargin = dp(8f)
                        },
                    )
                }
        private var options = emptyList<String>()

        fun show(part: LoxySoundPart.Choice) {
            row.say(LoxyLine(part.name, enabled = part.enabled))
            turn?.let {
                it.turned = { on -> part.pick(if (on) 1 else 0) }
                it.enabled = part.enabled
                it.on = part.chosen == 1
            }
            bar?.let {
                if (options != part.options) {
                    options = part.options
                    it.setOgeler(*options.toTypedArray())
                }
                it.contentDescription = part.name
                it.isEnabled = part.enabled
                it.setSecili(part.chosen)
                it.setDinleyici { _, i, byUser -> if (byUser) part.pick(i) }
            }
        }

        fun present(there: Boolean) {
            row.present(there)
            bar?.present(there)
        }
    }

    private companion object {
        /** dp; the panel's own columns. */
        const val COLUMN = 78f
        const val COLUMN_HIGH = 216f
        /** A phone lying on its side. */
        const val COLUMN_LOW = 128f
        const val LOW_SCREEN = 500
        /** What the narrowest phone has for all of them, and what stays free between two. */
        const val ROOM = 330f
        const val GAP = 4f
        const val DIM = 0.4f
        const val SETTLES_MS = 300L
    }
}
