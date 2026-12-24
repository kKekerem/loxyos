/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.loxy.common.LoxyIconTones
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySquircle
import com.loxy.drawing.Springs
import com.loxy.drawing.icon.LiveIconPainter
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** loxy_icon_anim: the clock's hands move and the day rolls over, or both stand still. */
class LiveIconScene : PickScene() {
    override val stageHeight = 190f
    override val cycle = 6f

    private val painter = LiveIconPainter()
    private val now = Calendar.getInstance()
    private val r = RectF()
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) =
        k.clipped(c, r, k.dp(20f)) {
            k.wall(c, r)
            pair(c, r, k.dp(44f), k.dp(10f), value, t, k)
        }

    override fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) =
        k.clipped(c, r, k.dp(30f)) {
            k.wall(c, r)
            pair(c, r, k.dp(92f), k.dp(26f), to, t, k)
        }

    private fun pair(c: Canvas, s: RectF, size: Float, gap: Float, value: String, t: Float, k: PickKit) {
        val live = value == "1"
        painter.typeface = k.typeface(700)
        now.timeInMillis = System.currentTimeMillis()
        val y = s.centerY()
        r.set(s.centerX() - gap / 2f - size, y - size / 2f, s.centerX() - gap / 2f, y + size / 2f)
        var look = look(true, k)
        body(c, look, k)
        val minute = now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60f
        if (live) {
            painter.clock(c, r, look, now.get(Calendar.HOUR) + minute / 60f, minute,
                LiveIconPainter.second(now.timeInMillis % 60_000L))
        } else {
            painter.clock(c, r, look, 10f + 9f / 60f, 9f, -1f)
        }
        r.offset(size + gap, 0f)
        look = look(false, k)
        body(c, look, k)
        val day = now.get(Calendar.DAY_OF_MONTH)
        val name = SimpleDateFormat("EEE", Locale.getDefault()).format(now.time).uppercase(Locale.getDefault())
        if (live && t in 1.5f..4f) {
            now.add(Calendar.DAY_OF_MONTH, -1)
            painter.calendar(c, r, look, name, day, now.get(Calendar.DAY_OF_MONTH), Springs.at(t - 1.5f, 210f, 0.72f))
        } else {
            painter.calendar(c, r, look, name, day)
        }
    }

    private fun body(c: Canvas, look: LiveIconPainter.Look, k: PickKit) {
        plate.color = look.plate
        plate.shader = if (k.choice("loxy_icon_mode", "default") == "tones") LoxyIconTones.fall(look.plate, r.top, r.bottom)
            else null
        c.drawPath(k.outline(r, r.width() / 2f, LoxySquircle.N_ICON), plate)
    }

    /** The colours of the icon look that is chosen. */
    private fun look(clock: Boolean, k: PickKit): LiveIconPainter.Look {
        val dark = Color.luminance(k.card) < 0.4f
        return when (k.choice("loxy_icon_mode", "default")) {
            "tones" -> {
                val role = k.choice(LoxyKeys.ICON_COLOR_BG, "")
                val own = (if (role.isEmpty()) 0 else k.colors(role)).let { if (it == 0) k.accent else it }
                val ground = LoxyIconTones.plate(own, (k.choice(LoxyKeys.ICON_SHADE, "50").toFloatOrNull() ?: 50f) / 100f)
                val soft = LoxyIconTones.at(ground, 0.74f, LoxyIconTones.lightInk(ground))
                LiveIconPainter.Look(ground, LoxyIconTones.ink(ground), soft, LiveIconPainter.FLAT, soft)
            }
            "tinted", "pixel" -> LiveIconPainter.Look(PickKit.PLATE_DARK, k.accent, 0)
            "duo" -> LiveIconPainter.Look(k.accent, Color.WHITE, 0)
            "trio" -> LiveIconPainter.Look(PickKit.PLATE_DARK, Color.WHITE, k.accent, LiveIconPainter.FLAT, k.accent)
            else -> LiveIconPainter.own(clock, dark, k.accent)
        }
    }
}
