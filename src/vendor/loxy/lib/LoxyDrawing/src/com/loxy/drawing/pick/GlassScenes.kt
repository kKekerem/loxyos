/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyMaterial
import com.loxy.drawing.pick.PickKit.Companion.clamp
import kotlin.math.min

/**
 * Item 318: which glass a thing is made of, chosen on the thing itself. [thing] is the scene that shows it, with [value] as
 * its own option; whatever that scene draws at the place [key] it draws in the kind of the card.
 */
class GlassScene(private val key: String, private val thing: PickScene, private val value: String, private val when_: String = value) : PickScene() {
    override val columns = 2
    override val cellHeight = if (thing is PhoneScene) 178f else 118f
    override val stageHeight = thing.stageHeight
    override val cycle = thing.cycle
    override val still = thing.still
    override val lock = thing.lock
    override val live = thing.live

    override fun pose(value: String) = thing.pose(when_)

    override fun cell(c: Canvas, r: RectF, value: String, t: Float, k: PickKit) =
        made(k, value) { thing.cell(c, r, this.value, t, k) }

    /** The new glass comes over the old one: the thing itself stays where it is. */
    override fun stage(c: Canvas, r: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        val q = clamp(p)
        if (from == to || q >= 1f) return made(k, to) { thing.stage(c, r, value, value, 1f, t, k) }
        made(k, from) { thing.stage(c, r, value, value, 1f, t, k) }
        if (q <= 0.01f) return
        val n = c.saveLayerAlpha(r, (255 * q).toInt())
        made(k, to) { thing.stage(c, r, value, value, 1f, t, k) }
        c.restoreToCount(n)
    }

    private inline fun made(k: PickKit, kind: String, draw: () -> Unit) {
        val all = k.values
        k.values = { if (it == key) kind else all(it) }
        draw()
        k.values = all
    }

    companion object {
        const val PREFIX = LoxyMaterial.CAM_PREFIX + "yer_"

        /** The things that have a glass of their own to choose. */
        val PLACES: Map<String, () -> PickScene> = linkedMapOf(
            "kilit_dugme" to { of("kilit_dugme") },
            "medya_kontrol" to { of("medya_kontrol") },
            "tutamak" to { GlassScene(PREFIX + "tutamak", SliderScene(), "loxy") },
            "dock" to { GlassScene(PREFIX + "dock", HomeBottomScene(LoxyKeys.DOCK_STYLE), "float") },
            "klasor" to { of("klasor") },
            "sekme_cubugu" to { of("sekme_cubugu") },
            "arama" to { of("arama") },
            "dugme" to { of("dugme") },
            "ses_paneli" to { GlassScene(PREFIX + "ses_paneli", VolumeScene(), "right") },
            "denetim_merkezi" to { GlassScene(PREFIX + "denetim_merkezi", PanelScene(LoxyKeys.QS_TILE_SHAPE), "ios") },
            "widget" to { of("widget") },
            "bildirim" to { GlassScene(PREFIX + "bildirim", NotificationCardScene(), "pixel") },
            "menu" to { GlassScene(PREFIX + "menu", MenuScene(), "loxy") },
            "popover" to { of("popover") },
            "alt_sayfa" to { of("alt_sayfa") },
            "uyari" to { GlassScene(PREFIX + "uyari", AlertScene(), "loxy") },
            "klavye" to { GlassScene(PREFIX + "klavye", KeyboardGroundScene(), "theme") },
        )

        private fun of(place: String): PickScene = GlassScene(PREFIX + place, GlassThing(place), "")
    }
}

/** The things of glass no other choice shows: at their own size and place on the screen, over what lies under them there. */
internal class GlassThing(private val place: String) : ScreenScene(
    when (place) {
        "kilit_dugme", "sekme_cubugu", "alt_sayfa", "dugme" -> 1f
        "klasor" -> 0.5f
        else -> 0f
    },
) {
    override val stageHeight = if (place == "klasor") 392f else 300f
    override val lock = place == "kilit_dugme"
    private val r = RectF()
    private val at = RectF()

    override fun paint(c: Canvas, s: RectF, from: String, to: String, p: Float, t: Float, k: PickKit) {
        k.behind(c, s) {
            when (place) {
                "kilit_dugme", "klasor", "medya_kontrol", "widget" -> k.wall(it, s)
                else -> page(it, s, k, false)
            }
        }
        when (place) {
            "kilit_dugme" -> for (i in 0..1) {
                val x = if (i == 0) s.left + k.dp(62f) else s.right - k.dp(62f)
                round(c, x, s.bottom - k.dp(78f), 29f, arrayOf("ic_qs_flashlight", "ic_camera")[i], if (k.wallDark) Color.WHITE else Color.BLACK, k)
            }
            "medya_kontrol" -> media(c, s, k)
            "klasor" -> folder(c, s, k)
            "sekme_cubugu" -> tabs(c, s, k)
            "arama" -> {
                r.set(s.left + k.dp(16f), s.top + k.dp(108f), s.right - k.dp(16f), s.top + k.dp(160f))
                k.placed(c, r, r.height() / 2f, place)
                lens(c, r.left + k.dp(28f), r.centerY(), k)
                bar(c, r.left + k.dp(52f), r.centerY() - k.dp(4.5f), 116f, 9f, 0.45f, k)
            }
            "dugme" -> for (i in 0..1) {
                val w = (s.width() - k.dp(44f)) / 2f
                r.set(s.left + k.dp(16f) + i * (w + k.dp(12f)), s.bottom - k.dp(104f), 0f, s.bottom - k.dp(48f))
                r.right = r.left + w
                k.placed(c, r, r.height() / 2f, place, tint = if (i == 1) PickGlass.inside(k.accent) else 0)
                bar(c, r.centerX() - k.dp(34f), r.centerY() - k.dp(4.5f), 68f, 9f, 0.85f, k, if (i == 1) Color.WHITE else k.ink)
            }
            "widget" -> widget(c, s, k)
            "popover" -> {
                r.set(s.right - k.dp(16f + 268f), s.top + k.dp(100f), s.right - k.dp(16f), s.top + k.dp(100f + 176f))
                k.placed(c, r, k.dp(32f), place)
                bar(c, r.left + k.dp(24f), r.top + k.dp(28f), 128f, 12f, 0.85f, k)
                for (i in 0..2) bar(c, r.left + k.dp(24f), r.top + k.dp(56f + 17f * i), 220f - 46f * (i % 2), 8f, 0.42f, k)
                at.set(r.left + k.dp(20f), r.bottom - k.dp(58f), r.right - k.dp(20f), r.bottom - k.dp(18f))
                k.body(c, at, at.height() / 2f, LoxyDesign.withAlpha(k.accent, 0.92f))
                bar(c, at.centerX() - k.dp(30f), at.centerY() - k.dp(4f), 60f, 8f, 1f, k, Color.WHITE)
            }
            "alt_sayfa" -> sheet(c, s, k)
        }
    }

    private fun round(c: Canvas, x: Float, y: Float, radius: Float, name: String, ink: Int, k: PickKit) {
        val d = k.dp(radius)
        r.set(x - d, y - d, x + d, y + d)
        k.placed(c, r, d, place, n = 2f)
        picture(c, name, x, y, radius * 0.92f, ink, k)
    }

    private fun picture(c: Canvas, name: String, x: Float, y: Float, size: Float, ink: Int, k: PickKit) {
        val h = k.dp(size) / 2f
        at.set(x - h, y - h, x + h, y + h)
        k.system(c, name, at, ink)
    }

    /** The player on the lock screen: the cover is the wallpaper's own middle, the controls are the glass. */
    private fun media(c: Canvas, s: RectF, k: PickKit) {
        val ink = if (k.wallDark) Color.WHITE else Color.BLACK
        at.set(s.left + k.dp(24f), s.top + k.dp(56f), s.left + k.dp(88f), s.top + k.dp(120f))
        k.fill.color = Color.BLACK
        k.fill.shader = k.wallShader(at, 3f)
        c.drawPath(k.outline(at, k.dp(22f)), k.fill)
        k.fill.shader = null
        bar(c, at.right + k.dp(16f), at.top + k.dp(16f), 168f, 11f, 0.9f, k, ink)
        bar(c, at.right + k.dp(16f), at.top + k.dp(38f), 104f, 8f, 0.5f, k, ink)
        for (i in -1..1) {
            val d = k.dp(if (i == 0) 38f else 29f)
            val x = s.centerX() + i * k.dp(96f)
            val y = s.top + k.dp(182f)
            r.set(x - d, y - d, x + d, y + d)
            k.placed(c, r, d, place, n = 2f)
            k.fill.color = ink
            if (i == 0) {
                for (j in intArrayOf(-1, 1)) c.drawRoundRect(x + k.dp(j * 7f - 3.4f), y - k.dp(13f), x + k.dp(j * 7f + 3.4f), y + k.dp(13f), k.dp(3f), k.dp(3f), k.fill)
            } else {
                for (j in 0..1) triangle(c, x + i * k.dp(-6f + 11f * j), y, i * k.dp(6.5f), k.dp(8f), k)
            }
        }
    }

    private val path = android.graphics.Path()

    private fun triangle(c: Canvas, x: Float, y: Float, w: Float, h: Float, k: PickKit) {
        path.rewind()
        path.moveTo(x - w * 0.7f, y - h)
        path.lineTo(x + w * 0.7f, y)
        path.lineTo(x - w * 0.7f, y + h)
        path.close()
        k.line.color = k.fill.color
        k.line.strokeWidth = k.dp(3f)
        k.line.strokeJoin = Paint.Join.ROUND
        c.drawPath(path, k.fill)
        c.drawPath(path, k.line)
    }

    /** An open folder: nine of the user's own apps. */
    private fun folder(c: Canvas, s: RectF, k: PickKit) {
        val w = k.dp(364f)
        r.set(s.centerX() - w / 2f, s.centerY() - w / 2f, s.centerX() + w / 2f, s.centerY() + w / 2f)
        k.placed(c, r, k.dp(64f), place)
        val size = Home.iconSize(s, k)
        for (i in 0 until 9) {
            val x = r.left + w * (i % 3 * 2 + 1) / 6f + (1 - i % 3) * k.dp(9f)
            val y = r.top + w * (i / 3 * 2 + 1) / 6f + (1 - i / 3) * k.dp(7f) - k.dp(9f)
            Home.icon(c, x, y, size, i + 4, k)
            Home.label(c, x, y + size / 2f + k.dp(3f), w / 3f - k.dp(20f), i + 4, k, ink = k.ink)
        }
    }

    /** A tab bar over an app's page, the first tab chosen. */
    private fun tabs(c: Canvas, s: RectF, k: PickKit) {
        val h = k.dp(66f)
        r.set(s.left + k.dp(24f), s.bottom - k.dp(34f) - h, s.right - k.dp(24f), s.bottom - k.dp(34f))
        k.placed(c, r, h / 2f, place)
        val w = r.width() / 4f
        at.set(r.left + k.dp(5f), r.top + k.dp(5f), r.left + w + k.dp(4f), r.bottom - k.dp(5f))
        k.body(c, at, at.height() / 2f, LoxyDesign.withAlpha(k.ink, 0.13f), 2f)
        val y = r.centerY() - k.dp(7f)
        for (i in 0..3) {
            val x = r.left + w * (i + 0.5f)
            val ink = if (i == 0) k.accent else LoxyDesign.withAlpha(k.ink, 0.78f)
            picture(c, TABS[i], x, y, 25f, ink, k)
            bar(c, x - k.dp(15f), r.centerY() + k.dp(12f), 30f, 6f, if (i == 0) 1f else 0.5f, k, if (i == 0) k.accent else k.ink)
        }
    }

    /** The clock and the battery, the two things a widget can tell without anybody's data. */
    private fun widget(c: Canvas, s: RectF, k: PickKit) {
        Home.place(s, k, 4, at)
        val l = at.left
        val top = at.top
        Home.place(s, k, 9, at)
        r.set(l, top, at.right, top + at.right - l)
        for (i in 0..1) {
            if (i == 1) r.offset(s.right - l - r.right + s.left, 0f)
            k.placed(c, r, k.dp(44f), place)
            if (i == 0) {
                k.label(c, k.time, r.centerX(), r.centerY() + k.dp(17f), 46f, 560, k.ink, maxWidth = r.width() - k.dp(24f))
            } else {
                val d = min(r.width(), r.height()) * 0.34f
                k.line.strokeWidth = k.dp(12f)
                k.line.color = LoxyDesign.withAlpha(k.ink, 0.16f)
                c.drawCircle(r.centerX(), r.centerY(), d, k.line)
                k.line.color = 0xFF30D158.toInt()
                at.set(r.centerX() - d, r.centerY() - d, r.centerX() + d, r.centerY() + d)
                c.drawArc(at, -90f, 3.6f * k.level, false, k.line)
                k.label(c, k.level.toString(), r.centerX(), r.centerY() + k.dp(10f), 28f, 620, k.ink)
            }
        }
        val size = Home.iconSize(s, k)
        for (i in 0 until 4) Home.icon(c, s.left + s.width() * (i + 0.5f) / 4f, r.bottom + k.dp(30f) + size / 2f, size, i + 4, k)
    }

    private fun sheet(c: Canvas, s: RectF, k: PickKit) {
        r.set(s.left + k.dp(8f), s.bottom - k.dp(276f), s.right - k.dp(8f), s.bottom - k.dp(8f))
        k.placed(c, r, k.dp(44f), place)
        bar(c, r.centerX() - k.dp(19f), r.top + k.dp(9f), 38f, 5f, 0.3f, k)
        bar(c, r.left + k.dp(28f), r.top + k.dp(36f), 150f, 14f, 0.85f, k)
        for (i in 0..2) {
            val y = r.top + k.dp(88f + 58f * i)
            Home.icon(c, r.left + k.dp(50f), y, k.dp(42f), i + 8, k)
            bar(c, r.left + k.dp(86f), y - k.dp(12f), 128f + 34f * (i % 2), 10f, 0.72f, k)
            bar(c, r.left + k.dp(86f), y + k.dp(6f), 196f - 40f * (i % 2), 7f, 0.34f, k)
        }
    }

    private fun lens(c: Canvas, x: Float, y: Float, k: PickKit) {
        k.line.strokeWidth = k.dp(2.6f)
        k.line.color = LoxyDesign.withAlpha(k.ink, 0.75f)
        c.drawCircle(x, y - k.dp(1.5f), k.dp(7f), k.line)
        c.drawLine(x + k.dp(5.2f), y + k.dp(3.7f), x + k.dp(9.5f), y + k.dp(8f), k.line)
    }

    private fun bar(c: Canvas, x: Float, y: Float, w: Float, h: Float, a: Float, k: PickKit, ink: Int = k.ink) {
        k.fill.shader = null
        k.fill.color = LoxyDesign.withAlpha(ink, a)
        c.drawRoundRect(x, y, x + k.dp(w), y + k.dp(h), k.dp(h) / 2f, k.dp(h) / 2f, k.fill)
    }

    private companion object {
        val TABS = arrayOf("ic_audio_media", "ic_signal_location", "ic_qs_night_display_on", "ic_audio_alarm")
    }
}
