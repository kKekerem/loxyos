/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.WallpaperManager
import android.app.settings.SettingsEnums
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.android.settings.R
import com.android.settings.core.InstrumentedFragment
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyHaptics
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySpringValue
import com.loxy.common.LoxySprings
import com.loxy.drawing.volume.VolumePainter
import com.loxy.drawing.volume.VolumePlan
import com.loxy.parca.ParcaAyarKutulari
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaMiniTelefon
import com.loxy.parca.ParcaSembol
import com.loxy.parca.SistemCam
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Where the volume panel stands ([LoxyKeys.VOLUME_X], [LoxyKeys.VOLUME_Y]): this phone in small, with the panel on it in
 * the glass it has. It is dragged to its place; when it is let go the real panel shows itself there.
 */
class LoxyVolumePositionFragment : InstrumentedFragment() {
    private var stage: Stage? = null

    override fun getMetricsCategory(): Int = SettingsEnums.PAGE_UNKNOWN

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, saved: Bundle?): View {
        val c = inflater.context
        val column = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, LoxyDesign.dpi(c, 8f), 0, LoxyDesign.dpi(c, 28f))
        }
        val s = Stage(c).also { stage = it }
        column.addView(s, LinearLayout.LayoutParams(-2, -2))
        column.addView(LoxyEditorUi.body(c, c.getString(R.string.loxy_volume_place_hint)))
        val back = ParcaDugme(c).tur(ParcaDugme.Tur.IKINCIL).boy(ParcaDugme.Boy.ORTA)
            .koyu(LoxyDesign.theme(c) != LoxyDesign.THEME_LIGHT).yazi(c.getString(R.string.loxy_volume_place_back))
        back.setOnClickListener { s.back() }
        column.addView(back, LinearLayout.LayoutParams(-2, -2).apply { topMargin = LoxyDesign.dpi(c, 12f) })
        return ScrollView(c).apply { addView(column) }
    }

    override fun onResume() {
        super.onResume()
        stage?.read()
    }

    override fun onDestroyView() {
        stage = null
        super.onDestroyView()
    }

    /** The small phone and the panel on it. */
    private class Stage(context: Context) : FrameLayout(context) {
        private val dark = LoxyDesign.theme(context) != LoxyDesign.THEME_LIGHT
        private val phone = ParcaMiniTelefon(context).koyu(dark).en(WIDTH).saat(false)
        private val panel = Panel(context, dark)
        private val screen = RectF()
        private var x = RIGHT
        private var y = MIDDLE
        private var grabX = 0f
        private var grabY = 0f
        private var held = false
        // springs from where it is let go to where the real panel can stand
        private val springX = LoxySpringValue(0f, LoxySprings.BASELINE) { v, _, _ -> panel.translationX = v }
        private val springY = LoxySpringValue(0f, LoxySprings.BASELINE) { v, _, _ -> panel.translationY = v }

        init {
            addView(phone, LayoutParams(-2, -2))
            addView(panel, LayoutParams(0, 0))
            contentDescription = context.getString(R.string.lxs_lx_volume_drag_t)
            phone.uygulamalar(ParcaAyarKutulari.simgeler(context, 20))
            LoxyPickSource.wallpaper(context, WallpaperManager.FLAG_SYSTEM) { phone.duvar(it) }
        }

        fun read() {
            val r = context.contentResolver
            val left = LoxyKeys.getString(r, LoxyKeys.VOLUME_POSITION, "right") == "left"
            x = LoxyKeys.getString(r, LoxyKeys.VOLUME_X, "").toFloatOrNull()?.coerceIn(0f, 1f) ?: if (left) 1f - RIGHT else RIGHT
            y = LoxyKeys.getString(r, LoxyKeys.VOLUME_Y, "").toFloatOrNull()?.coerceIn(HIGHEST, LOWEST) ?: MIDDLE
            val a = context.getSystemService(AudioManager::class.java)
            val most = a?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
            if (a != null && most > 0) panel.level = a.getStreamVolume(AudioManager.STREAM_MUSIC) / most.toFloat()
            place(false)
        }

        /** Back to the edge of the keys, in the middle. */
        fun back() {
            x = RIGHT
            y = MIDDLE
            val r = context.contentResolver
            Settings.Secure.putString(r, LoxyKeys.VOLUME_X, "")
            Settings.Secure.putString(r, LoxyKeys.VOLUME_Y, "")
            Settings.Secure.putString(r, LoxyKeys.VOLUME_POSITION, "right")
            place(true)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            phone.ekran(screen)
            screen.offset(phone.left.toFloat(), phone.top.toFloat())
            val u = screen.width() / 393f
            panel.unit = u
            panel.layout(0, 0, (VolumePlan.WIDTH * u).roundToInt(), (VolumePlan.HEIGHT * u).roundToInt())
            if (!held) place(false)
        }

        private fun room(): RectF = RectF(screen).apply {
            val gap = 14f * screen.width() / 393f
            right -= gap + panel.width
            left += gap
            bottom -= panel.height
        }

        private fun place(moves: Boolean) {
            if (panel.width == 0) return
            val r = room()
            val to = floatArrayOf(r.left + r.width() * x, r.top + r.height() * y)
            if (moves) {
                springX.animateTo(to[0])
                springY.animateTo(to[1])
            } else {
                springX.snapTo(to[0])
                springY.snapTo(to[1])
                panel.translationX = to[0]
                panel.translationY = to[1]
            }
        }

        override fun onInterceptTouchEvent(e: MotionEvent) = true

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // the panel itself is taken hold of; the rest of the picture scrolls the page
                    val slack = LoxyDesign.dp(context, 24f)
                    val px = panel.translationX
                    val py = panel.translationY
                    if (e.x < px - slack || e.x > px + panel.width + slack || e.y < py - slack || e.y > py + panel.height + slack) return false
                    parent.requestDisallowInterceptTouchEvent(true)
                    held = true
                    springX.stop()
                    springY.stop()
                    grabX = e.x - px
                    grabY = e.y - py
                    LoxyHaptics.tick(this)
                }
                MotionEvent.ACTION_MOVE -> if (held) follow(e)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held) {
                    held = false
                    store()
                    place(true)
                    if (e.actionMasked == MotionEvent.ACTION_UP) LoxyRealTests.showVolumePanel(context)
                }
            }
            return true
        }

        private fun follow(e: MotionEvent) {
            val r = room()
            val tx = (e.x - grabX).coerceIn(r.left, r.right)
            val ty = (e.y - grabY).coerceIn(r.top, r.bottom)
            springX.snapTo(tx)
            springY.snapTo(ty)
            panel.translationX = tx
            panel.translationY = ty
            x = ((tx - r.left) / r.width()).coerceIn(0f, 1f)
            y = ((ty - r.top) / r.height()).coerceIn(HIGHEST, LOWEST)
        }

        private fun store() {
            val r = context.contentResolver
            Settings.Secure.putString(r, LoxyKeys.VOLUME_X, String.format(Locale.US, "%.3f", x))
            Settings.Secure.putString(r, LoxyKeys.VOLUME_Y, String.format(Locale.US, "%.3f", y))
            Settings.Secure.putString(r, LoxyKeys.VOLUME_POSITION, if (x < 0.5f) "left" else "right")
        }
    }

    /** The panel as the system draws it, in the glass it has ("ses_paneli"), with the volume of now. */
    private class Panel(context: Context, dark: Boolean) : View(context), VolumePainter.Picture {
        var unit = 1f
        var level = 0f
            set(value) {
                field = value
                invalidate()
            }
        private val painter = VolumePainter(this).apply { light = !dark }
        private val speaker = arrayOf(ParcaSembol.HOPARLOR_0, ParcaSembol.HOPARLOR_1, ParcaSembol.HOPARLOR_3)
            .map { ParcaSembol.of(it, ParcaSembol.Agirlik.YARI_KALIN) }
        private val r = RectF()

        init {
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, v.width / 2f)
            }
            SistemCam.yer(this, "ses_paneli")
        }

        override fun onDraw(c: Canvas) {
            r.set(0f, 0f, width.toFloat(), height.toFloat())
            // without the system's glass it stands on a plain body
            if (!SistemCam.camMi(this)) painter.body(c, r, width / 2f, LoxyDesign.card(context), unit)
            painter.level(c, r, unit, level, 0, 1f, 1f)
        }

        override fun draw(c: Canvas, stream: Int, step: Int, r: RectF, color: Int) {
            speaker[step.coerceIn(0, 2)].let {
                it.setTint(color)
                it.setBounds(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
                it.draw(c)
            }
        }
    }

    private companion object {
        const val WIDTH = 196f
        const val RIGHT = 1f
        const val MIDDLE = 0.45f
        // as far as SystemUI's own panel goes
        const val HIGHEST = 0.12f
        const val LOWEST = 0.88f
    }
}
