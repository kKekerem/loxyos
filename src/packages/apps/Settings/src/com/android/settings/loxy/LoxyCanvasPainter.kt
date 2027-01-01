/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.text.format.DateFormat
import android.util.Log
import android.view.WindowManager
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyClockFace
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyEdge
import com.loxy.common.LoxyLedFrames
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxySquircle
import com.loxy.drawing.LoxyBatteryStyle
import com.loxy.drawing.LoxyCanvasBattery
import com.loxy.drawing.lock.LockParts
import com.loxy.drawing.lock.LockPiece
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the phone and its 6 x 12 canvas sit in the editor (px). The canvas is the screen
 * between the status bar and the navigation bar, as on the lock screen (LoxyClockView).
 */
internal class CanvasGeometry(val phone: RectF, val area: Rect, val scale: Float) {
    val cellW: Float get() = area.width() / LoxyCanvasLayout.COLS.toFloat()
    val cellH: Float get() = area.height() / LoxyCanvasLayout.ROWS.toFloat()

    companion object {
        fun compute(
            width: Float,
            height: Float,
            screen: IntArray,
            statusTop: Int,
            navBottom: Int,
            fill: Float,
        ): CanvasGeometry {
            val sw = screen[0].toFloat()
            val sh = screen[1].toFloat()
            val s = max(0.01f, min(width * fill / sw, height * fill / sh))
            val pw = sw * s
            val ph = sh * s
            val left = (width - pw) / 2f
            val top = (height - ph) / 2f
            val area = Rect(
                left.roundToInt(),
                (top + statusTop * s).roundToInt(),
                (left + pw).roundToInt(),
                (top + (sh - navBottom) * s).roundToInt(),
            )
            return CanvasGeometry(RectF(left, top, left + pw, top + ph), area, s)
        }
    }

    /**
     * Android's button of [slot] at the bottom of the lock screen: 48 dp, 16 dp from the side, 32 dp from the bottom of
     * the screen (SystemUI keyguard_affordance_*). [density] is the phone's.
     */
    fun button(slot: String, density: Float, rtl: Boolean, out: RectF): RectF {
        val u = density * scale
        val left = (slot == LoxyLockButtons.START) != rtl
        val x = if (left) phone.left + 16f * u else phone.right - 64f * u
        out.set(x, phone.bottom - 80f * u, x + 48f * u, phone.bottom - 32f * u)
        return out
    }
}

/** What a finger is doing right now; drawn, never stored. */
internal class DisplayState {
    var dragId: String? = null
    /** Move offset of [dragId] in cells. */
    var moveDx = 0f
    var moveDy = 0f
    /** Resize candidate of [dragId]: col, row, w, h. */
    var resize: IntArray? = null
    /** Target cells of the drag: col, row, w, h. */
    var ghost: IntArray? = null
    var ghostOk = true
    var cropId: String? = null
    /** Crop of [cropId] being shown: left, top, right, bottom in LEDs. */
    var cropRect: IntArray? = null
    /** Spring back offsets (cells) at progress 1. */
    var settle: Map<String, FloatArray> = emptyMap()
    var settleProgress = 0f
    /** Grid points without a moving element (an element dragged in from the catalog). */
    var grid = false
    /** The moving element is over the trash: no ghost. */
    var overTrash = false

    fun clear() {
        grid = false
        overTrash = false
        dragId = null
        moveDx = 0f
        moveDy = 0f
        resize = null
        ghost = null
        ghostOk = true
        cropId = null
        cropRect = null
        settle = emptyMap()
        settleProgress = 0f
    }
}

/** The two bottom buttons as they are drawn now: their pictures by slot, the selected one, the writing direction. */
internal class ButtonLook(val icons: Map<String, Drawable>, val selected: String?, val rtl: Boolean)

/** What the editor shows of a widget element: the provider's icon (null = not resolved). */
internal class WidgetLook(val icon: Drawable?, val label: String)

internal const val FACE_GLASS = "LOXY_GLASS"

internal const val EDGE_LEFT = 1
internal const val EDGE_TOP = 2
internal const val EDGE_RIGHT = 4
internal const val EDGE_BOTTOM = 8

internal fun clampI(v: Int, lo: Int, hi: Int): Int = max(lo, min(hi, v))

internal fun ledCols(e: LoxyCanvasLayout.Element): Int =
    e.props.optInt("cols", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)

internal fun ledRows(e: LoxyCanvasLayout.Element): Int =
    e.props.optInt("rows", 10).coerceIn(LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE)

/** The crop of an LED element, clamped as LoxyCanvasRenderer clamps it; full when none. */
internal fun currentCrop(e: LoxyCanvasLayout.Element): IntArray {
    val cols = ledCols(e)
    val rows = ledRows(e)
    val c = e.crop
    if (c == null || c.size != 4) return intArrayOf(0, 0, cols, rows)
    val l = clampI(c[0], 0, cols - 1)
    val t = clampI(c[1], 0, rows - 1)
    return intArrayOf(l, t, clampI(c[2], l + 1, cols), clampI(c[3], t + 1, rows))
}

/** The whole (uncropped) matrix inside [r]: {left, top, pitch}. */
internal fun ledGrid(e: LoxyCanvasLayout.Element, r: RectF): FloatArray {
    val cols = ledCols(e)
    val rows = ledRows(e)
    val pitch = min(r.width() / cols, r.height() / rows)
    return floatArrayOf(r.centerX() - pitch * cols / 2f, r.centerY() - pitch * rows / 2f, pitch)
}

internal fun cropFrame(e: LoxyCanvasLayout.Element, r: RectF, crop: IntArray, out: RectF): RectF {
    val g = ledGrid(e, r)
    out.set(g[0] + crop[0] * g[2], g[1] + crop[1] * g[2], g[0] + crop[2] * g[2],
        g[1] + crop[3] * g[2])
    return out
}

/** Cells a small piece that is read, not looked at, is wide. */
internal const val PIECE_WIDE = 3

/** What the catalog offers: a type, or one of the small pieces ("piece:battery"). */
internal fun pieceKind(what: String) = LoxyCanvasLayout.PIECE + ":" + what

internal fun kindType(kind: String) = kind.substringBefore(':')

/** What a small piece of [kind] says; null for every other type. */
internal fun kindWhat(kind: String): String? =
    if (kindType(kind) == LoxyCanvasLayout.PIECE) kind.substringAfter(':', LockPiece.BATTERY) else null

/** Cells a new element of [kind] takes (as LoxyCanvasLayout.add sizes it). */
internal fun defaultCells(kind: String): IntArray {
    kindWhat(kind)?.let { return intArrayOf(if (LockPiece.wide(it)) PIECE_WIDE else 1, 1) }
    val type = kindType(kind)
    if (type == LoxyCanvasLayout.CLOCK) return intArrayOf(LoxyCanvasLayout.COLS, 2)
    if (type == LoxyCanvasLayout.TEXT || type == LoxyCanvasLayout.DATE) return intArrayOf(4, 1)
    if (type == LoxyCanvasLayout.LED) return intArrayOf(LoxyCanvasLayout.COLS, 3)
    val t = LoxyCanvasLayout.TYPES[type] ?: return intArrayOf(1, 1)
    return intArrayOf(t.minW, t.minH)
}

/**
 * A one-element document for the catalog's live sample of [type] (§5), the element id "e1"
 * on the lock canvas; null for types the catalog does not offer.
 */
internal fun sampleLayout(kind: String): LoxyCanvasLayout? {
    val type = kindType(kind)
    val props = JSONObject()
    val size: IntArray
    when (type) {
        LoxyCanvasLayout.CLOCK -> {
            size = intArrayOf(4, 2)
            props.put("face", FACE_GLASS).put("weight", 600)
        }
        LoxyCanvasLayout.DATE -> size = intArrayOf(4, 1)
        LoxyCanvasLayout.LED -> {
            size = intArrayOf(4, 2)
            props.put(LoxyCanvasLayout.FACE, LoxyCanvasLayout.CAPSULE)
        }
        LoxyCanvasLayout.PIECE -> {
            size = defaultCells(kind)
            props.put(LoxyCanvasLayout.WHAT, kindWhat(kind))
        }
        LoxyCanvasLayout.NOTIFICATIONS -> size = intArrayOf(6, 3)
        LoxyCanvasLayout.SHORTCUT -> {
            size = intArrayOf(1, 1)
            props.put("action", "flashlight")
        }
        LoxyCanvasLayout.WIDGET -> size = intArrayOf(2, 2)
        LoxyCanvasLayout.TEXT -> {
            size = intArrayOf(3, 1)
            props.put("text", "Yazı").put("weight", 600)
        }
        LoxyCanvasLayout.BATTERY -> size = intArrayOf(2, 1)
        else -> return null
    }
    val element = JSONObject()
        .put("id", "e1").put("type", type).put("col", 0).put("row", 0)
        .put("w", size[0]).put("h", size[1]).put("props", props)
    val doc = JSONObject()
        .put("version", LoxyCanvasLayout.VERSION)
        .put(LoxyCanvasLayout.LOCK, JSONObject().put("elements", JSONArray().put(element)))
    return LoxyCanvasLayout.parse(doc.toString())
}

internal fun realScreenSize(context: Context): IntArray {
    var w = 0
    var h = 0
    try {
        val b = context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
        if (b != null) {
            w = b.width()
            h = b.height()
        }
    } catch (e: RuntimeException) {
        // the display metrics below
    }
    if (w <= 0 || h <= 0) {
        w = context.resources.displayMetrics.widthPixels
        h = context.resources.displayMetrics.heightPixels
    }
    return intArrayOf(max(1, min(w, h)), max(1, max(w, h)))
}

/**
 * The lock screen wallpaper (or a live wallpaper's thumbnail), centre-cropped to the screen as
 * the lock screen shows it; null when there is none.
 */
internal fun loadLockWallpaper(context: Context): Bitmap? {
    val d: Drawable = try {
        val wm = WallpaperManager.getInstance(context)
        val which = if (wm.getWallpaperId(WallpaperManager.FLAG_LOCK) > 0) {
            WallpaperManager.FLAG_LOCK
        } else {
            WallpaperManager.FLAG_SYSTEM
        }
        val live = wm.getWallpaperInfo(which)
        val pic = if (live != null) live.loadThumbnail(context.packageManager) else wm.getDrawable(which)
        pic ?: return null
    } catch (e: RuntimeException) {
        Log.w("LoxyCanvasEditor", "Lock wallpaper unavailable", e)
        return null
    }
    val screen = realScreenSize(context)
    val s = min(1f, 1080f / screen[0])
    val w = max(1, (screen[0] * s).roundToInt())
    val h = max(1, (screen[1] * s).roundToInt())
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val iw = max(1, d.intrinsicWidth)
    val ih = max(1, d.intrinsicHeight)
    val k = max(w / iw.toFloat(), h / ih.toFloat())
    val dw = (iw * k).roundToInt()
    val dh = (ih * k).roundToInt()
    val left = (w - dw) / 2
    val top = (h - dh) / 2
    d.setBounds(left, top, left + dw, top + dh)
    d.draw(c)
    return out
}

/**
 * Draws the editor's phone: frame, wallpaper, safe areas, then the elements with
 * [LoxyCanvasRenderer] (the lock screen's own drawing code, §9.2) and the editor marks on top.
 */
internal class CanvasPainter(context: Context) {
    private val appContext = context.applicationContext
    private val density = context.resources.displayMetrics.density

    /** Item 120: the display's notch (cutout) in screen pixels; null without one. */
    private val notchPath: Path? =
        runCatching { context.display?.cutout?.cutoutPath }.getOrNull()
    private val renderer = LoxyCanvasRenderer()
    /** The small pieces and the live matrix (item 399), as the lock screen draws them. */
    val parts = LockParts()
    private val state = LoxyCanvasRenderer.State().also { it.parts = parts }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wallPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val path = Path()
    private val mark = Path()
    private val rect = RectF()
    private val frame = RectF()
    private val matrix = Matrix()
    private val dash = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    private var shader: BitmapShader? = null
    private var shaderBitmap: Bitmap? = null
    private val saved = ArrayList<Saved>()
    private val clockFace = LoxyClockFace()
    private val clockEnv = LoxyClockFace.Env()
    private val screen = realScreenSize(context)
    var accent: Int = LoxyDesign.ACCENT_DEFAULT
    /** The wallpaper scaled down and Kawase-blurred, for the glass clock. */
    var blurredWallpaper: Bitmap? = null
    /** The wallpaper (centre-cropped to the screen) the glass body bends (item 117). */
    var sharpWallpaper: Bitmap? = null
    /** The wallpaper supports dark text (WallpaperColors): dark veil and ink. */
    var lightWallpaper = false
    /** The picture on the catalog's sample of a shortcut. */
    var sampleIcon: Drawable? = null
    private val buttonRect = RectF()
    private val bed = RectF()

    private class Saved(
        val e: LoxyCanvasLayout.Element,
        val col: Int,
        val row: Int,
        val w: Int,
        val h: Int,
        val nx: Float,
        val ny: Float,
        val crop: IntArray?,
    )

    init {
        stroke.style = Paint.Style.STROKE
        state.shortcutDensity = density
        // the phone's own battery, in the style of its status bar
        state.batteryArt = LoxyCanvasBattery().also {
            it.style = LoxyKeys.getString(context.contentResolver, LoxyKeys.SB_BATTERY_STYLE, LoxyBatteryStyle.PILL)
        }
        val b = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (b != null) {
            val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val whole = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            state.batteryPct = if (level >= 0 && whole > 0) level * 100 / whole else -1
            state.plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val mv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            val ua = appContext.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
            state.watts = if (state.plugged && mv > 0 && ua != Int.MIN_VALUE) {
                kotlin.math.abs(ua) / 1e6f * mv / 1000f
            } else {
                -1f
            }
        }
        parts.facts.battery = state.batteryPct
        parts.facts.charging = state.plugged
        parts.facts.hours24 = android.text.format.DateFormat.is24HourFormat(context)
    }

    /** What LoxyServices read from the phone. */
    fun know(b: android.os.Bundle) {
        parts.facts.take(b)
        parts.facts.now = System.currentTimeMillis()
    }

    /** Where a piece lies on glass: its edge line and the little the glass tints (the real one needs the lock screen). */
    private fun drawPieceBed(c: Canvas, e: LoxyCanvasLayout.Element, cells: RectF, unit: Float) {
        parts.body(e, cells, unit, bed)
        val r = min(bed.width(), bed.height()) / 2f
        val see = e.alpha.coerceIn(0.1f, 1f)
        fill.color = if (lightWallpaper) 0x1AFFFFFF else 0x12FFFFFF
        fill.alpha = (fill.alpha * see).roundToInt()
        LoxySquircle.draw(c, bed, r, fill)
        LoxyEdge.draw(c, bed, r, if (lightWallpaper) Color.WHITE else LoxyColors.INK, see, unit)
    }

    /** Android's two bottom buttons; one that does nothing yet is a dashed circle, only while editing. */
    private fun drawButtons(c: Canvas, g: CanvasGeometry, look: ButtonLook, preview: Boolean) {
        for (slot in LoxyLockButtons.SLOTS) {
            val r = g.button(slot, density, look.rtl, buttonRect)
            val icon = look.icons[slot]
            if (icon != null) {
                renderer.button(c, r.centerX(), r.centerY(), r.width(), icon, density)
            } else if (!preview) {
                stroke.setPathEffect(dash)
                stroke.strokeWidth = 1.5f * density
                stroke.color = 0x99FFFFFF.toInt()
                c.drawCircle(r.centerX(), r.centerY(), r.width() / 2f - stroke.strokeWidth / 2f, stroke)
                stroke.setPathEffect(null)
                val arm = r.width() * 0.16f
                c.drawLine(r.centerX() - arm, r.centerY(), r.centerX() + arm, r.centerY(), stroke)
                c.drawLine(r.centerX(), r.centerY() - arm, r.centerX(), r.centerY() + arm, stroke)
            }
            if (!preview && look.selected == slot) {
                stroke.strokeWidth = 2f * density
                stroke.color = accent
                c.drawCircle(r.centerX(), r.centerY(), r.width() / 2f + 4f * density, stroke)
            }
        }
    }

    fun draw(
        c: Canvas,
        layout: LoxyCanvasLayout,
        canvasName: String,
        g: CanvasGeometry,
        wallpaper: Bitmap?,
        aodWallpaper: Boolean,
        preview: Boolean,
        d: DisplayState,
        selectedId: String?,
        now: Long,
        ledTimeMs: Long,
        icons: Map<String, Drawable>,
        widgets: Map<String, WidgetLook>,
        buttons: ButtonLook,
    ) {
        val aod = LoxyCanvasLayout.AOD == canvasName
        val radius = if (preview) 0f else g.phone.width() * 0.11f
        if (!preview) {
            // Thin squircle frame around the screen (§4).
            val bezel = max(2f, g.phone.width() * 0.016f)
            rect.set(g.phone.left - bezel, g.phone.top - bezel, g.phone.right + bezel,
                g.phone.bottom + bezel)
            path.reset()
            LoxySquircle.addRect(path, rect, radius + bezel, LoxySquircle.N_ICON)
            fill.color = LoxyColors.RAISED_DARK
            c.drawPath(path, fill)
        }
        path.reset()
        LoxySquircle.addRect(path, g.phone, radius, LoxySquircle.N_ICON)
        fill.color = Color.BLACK
        c.drawPath(path, fill)
        if (wallpaper != null && (!aod || aodWallpaper)) {
            val sh = shaderFor(wallpaper)
            matrix.setScale(g.phone.width() / wallpaper.width, g.phone.height() / wallpaper.height)
            matrix.postTranslate(g.phone.left, g.phone.top)
            sh.setLocalMatrix(matrix)
            wallPaint.setShader(sh)
            c.drawPath(path, wallPaint)
            if (aod) {
                // AOD: the dimmed wallpaper.
                fill.color = Color.argb((255 * com.loxy.common.LoxyAodLook.WALLPAPER_DIM).toInt(), 0, 0, 0)
                c.drawPath(path, fill)
            }
        }
        val save = c.save()
        c.clipRect(g.phone)
        val list = layout.canvas(canvasName)
        apply(list, d)
        try {
            if (!preview) drawSafeAreas(c, g, aod, layout, canvasName, d)
            if (!preview && !d.overTrash && (d.grid || (d.dragId != null && d.cropId == null))) {
                drawGrid(c, g)
            }
            if (!preview && !d.overTrash) d.ghost?.let { drawGhost(c, g, it, d.ghostOk) }
            // Widget backgrounds go under the drawn elements (SystemUI hosts the widget itself).
            for (e in list) {
                if (!aod && parts.draws(e) && parts.glass(e)) {
                    LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                    drawPieceBed(c, e, rect, density * g.scale)
                }
                if (e.type == LoxyCanvasLayout.WIDGET &&
                    e.props.optString("background", "glass") != "none") {
                    LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                    rect.inset(2f * density * g.scale, 2f * density * g.scale)
                    mark.reset()
                    LoxySquircle.addRect(mark, rect, LoxyDesign.RADIUS_L * density * g.scale,
                        LoxySquircle.N_CARD)
                    fill.color = 0x33FFFFFF
                    fill.alpha = (0x33 * e.alpha.coerceIn(0.1f, 1f)).roundToInt()
                    c.drawPath(mark, fill)
                }
            }
            state.now = now
            state.ledTimeMs = ledTimeMs
            state.editor = !preview
            state.density = density * g.scale
            state.doze = if (aod) 1f else 0f
            state.shortcutIcons = icons
            parts.ink = if (lightWallpaper) 0xDE000000.toInt() else Color.WHITE
            // a matrix that is being pulled larger has other lights: they are there at once
            parts.facts.now = now
            parts.prepare(layout, canvasName, android.os.SystemClock.uptimeMillis())
            renderer.draw(c, layout, canvasName, g.area, state)
            for (e in list) {
                when (e.type) {
                    LoxyCanvasLayout.CLOCK -> {
                        LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                        drawClock(c, e, rect, aod, now, g.phone.left, g.phone.top, g.scale)
                    }
                    LoxyCanvasLayout.WIDGET -> {
                        val icon = widgets[e.id]?.icon
                        if (icon != null) {
                            LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                            // The provider's icon above the renderer's "Widget" label.
                            val side = min(rect.width(), rect.height()) * 0.34f
                            val cx = rect.centerX()
                            val bottom = rect.centerY() - 2f * density * g.scale
                            icon.setBounds((cx - side / 2f).roundToInt(), (bottom - side).roundToInt(),
                                (cx + side / 2f).roundToInt(), bottom.roundToInt())
                            icon.alpha = (255 * e.alpha.coerceIn(0.1f, 1f)).roundToInt()
                            icon.draw(c)
                            icon.alpha = 255
                        }
                    }
                }
            }
            if (!aod) drawButtons(c, g, buttons, preview)
            if (!preview) {
                val cropId = d.cropId
                if (selectedId != null && selectedId != cropId) {
                    layout.find(canvasName, selectedId)?.let { drawSelection(c, it, g, canvasName) }
                }
                if (cropId != null) {
                    layout.find(canvasName, cropId)?.let { drawCrop(c, it, g, canvasName, d) }
                }
            }
        } finally {
            restore()
            c.restoreToCount(save)
        }
    }

    /**
     * A catalog sample (§5 "canlı küçük önizleme"): element [id] of [layout]'s lock canvas
     * drawn into [box] with the lock screen's own renderer.
     */
    fun drawSample(c: Canvas, layout: LoxyCanvasLayout, id: String, box: RectF, now: Long,
            ledTimeMs: Long) {
        val e = layout.find(LoxyCanvasLayout.LOCK, id) ?: return
        // An area whose cells put the element exactly on the box.
        val area = Rect(
            box.left.roundToInt(),
            box.top.roundToInt(),
            (box.left + box.width() * LoxyCanvasLayout.COLS / max(1, e.w)).roundToInt(),
            (box.top + box.height() * LoxyCanvasLayout.ROWS / max(1, e.h)).roundToInt(),
        )
        val save = c.save()
        c.clipRect(box)
        val scale = box.width() / max(1f, realWidthPx / LoxyCanvasLayout.COLS.toFloat() * e.w)
        state.now = now
        state.ledTimeMs = ledTimeMs
        state.editor = true
        state.density = density * max(0.5f, scale)
        state.doze = 0f
        state.shortcutIcons = sampleIcon?.let { mapOf(id to it) } ?: emptyMap()
        parts.facts.now = now
        parts.prepare(layout, LoxyCanvasLayout.LOCK, android.os.SystemClock.uptimeMillis(), true)
        renderer.draw(c, layout, LoxyCanvasLayout.LOCK, area, state)
        if (e.type == LoxyCanvasLayout.CLOCK) {
            LoxyCanvasRenderer.cellRect(e, area, LoxyCanvasLayout.LOCK, rect)
            drawClock(c, e, rect, false, now, rect.left, rect.top, scale)
        }
        c.restoreToCount(save)
    }

    private val realWidthPx = screen[0].toFloat()

    private fun shaderFor(b: Bitmap): BitmapShader {
        val s = shader
        if (s != null && shaderBitmap === b) return s
        val n = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader = n
        shaderBitmap = b
        return n
    }

    /** Shows the moving / springing elements where the finger has them, then puts them back. */
    private fun apply(list: List<LoxyCanvasLayout.Element>, d: DisplayState) {
        saved.clear()
        for (e in list) {
            val settle = d.settle[e.id]
            val dragged = e.id == d.dragId
            val cropping = e.id == d.cropId
            if (!dragged && settle == null && !cropping) continue
            saved.add(Saved(e, e.col, e.row, e.w, e.h, e.nudgeX, e.nudgeY, e.crop))
            if (dragged) {
                val r = d.resize
                if (r != null) {
                    e.col = r[0]
                    e.row = r[1]
                    e.w = r[2]
                    e.h = r[3]
                }
                e.nudgeX += d.moveDx
                e.nudgeY += d.moveDy
            }
            if (settle != null) {
                e.nudgeX += settle[0] * d.settleProgress
                e.nudgeY += settle[1] * d.settleProgress
            }
            // Crop mode shows the whole matrix; the frame marks what stays.
            if (cropping) e.crop = null
        }
    }

    private fun restore() {
        for (s in saved) {
            s.e.col = s.col
            s.e.row = s.row
            s.e.w = s.w
            s.e.h = s.h
            s.e.nudgeX = s.nx
            s.e.nudgeY = s.ny
            s.e.crop = s.crop
        }
        saved.clear()
    }

    /** Status bar and the last row (Android's buttons and hints): no element goes there (§2). */
    private fun drawSafeAreas(
        c: Canvas,
        g: CanvasGeometry,
        aod: Boolean,
        layout: LoxyCanvasLayout,
        canvasName: String,
        d: DisplayState,
    ) {
        var hitTop = false
        var hitBottom = false
        val id = d.dragId
        val bottomLimit = g.area.top + g.cellH * LoxyCanvasLayout.USABLE_ROWS
        if (id != null) {
            layout.find(canvasName, id)?.let { e ->
                LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
                // Item 120: cellRect keeps every element under the canvas top; a drag that
                // wants to go higher (into the notch strip) turns the strip red.
                hitTop = e.row + e.nudgeY < -0.01f || rect.top < g.area.top - 1f
                hitBottom = rect.bottom > bottomLimit + 1f
            }
        }
        fill.color = if (hitTop) 0x59FF453A else 0x59000000
        c.drawRect(g.phone.left, g.phone.top, g.phone.right, g.area.top.toFloat(), fill)
        // Item 120: the phone's own notch: nothing of the lock screen goes there.
        notchPath?.let { p ->
            c.save()
            c.translate(g.phone.left, g.phone.top)
            c.scale(g.scale, g.scale)
            fill.color = Color.BLACK
            c.drawPath(p, fill)
            c.restore()
        }
        fill.color = if (hitBottom) 0x59FF453A else 0x59000000
        c.drawRect(g.phone.left, bottomLimit, g.phone.right, g.phone.bottom, fill)
    }

    /** Grid points, only while dragging (§4). */
    private fun drawGrid(c: Canvas, g: CanvasGeometry) {
        fill.color = 0x8CFFFFFF.toInt()
        val r = 1.6f * density
        for (row in 0..LoxyCanvasLayout.USABLE_ROWS) {
            for (col in 0..LoxyCanvasLayout.COLS) {
                c.drawCircle(g.area.left + col * g.cellW, g.area.top + row * g.cellH, r, fill)
            }
        }
    }

    /** The cells the element will take (§5 "hayalet kutu"); red when nothing can make room. */
    private fun drawGhost(c: Canvas, g: CanvasGeometry, cells: IntArray, ok: Boolean) {
        rect.set(
            g.area.left + cells[0] * g.cellW,
            g.area.top + cells[1] * g.cellH,
            g.area.left + (cells[0] + cells[2]) * g.cellW,
            g.area.top + (cells[1] + cells[3]) * g.cellH,
        )
        rect.inset(2f * density, 2f * density)
        mark.reset()
        LoxySquircle.addRect(mark, rect, 14f * density, LoxySquircle.N_CARD)
        fill.color = if (ok) 0x26FFFFFF else 0x40FF453A
        c.drawPath(mark, fill)
        stroke.setPathEffect(dash)
        stroke.strokeWidth = 1.5f * density
        stroke.color = if (ok) 0xB3FFFFFF.toInt() else 0xE6FF453A.toInt()
        c.drawPath(mark, stroke)
        stroke.setPathEffect(null)
    }

    /** Squircle frame with handles at the corners and edge middles (§5). */
    private fun drawSelection(
        c: Canvas,
        e: LoxyCanvasLayout.Element,
        g: CanvasGeometry,
        canvasName: String,
    ) {
        LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
        rect.inset(-3f * density, -3f * density)
        mark.reset()
        LoxySquircle.addRect(mark, rect, 16f * density, LoxySquircle.N_CARD)
        stroke.setPathEffect(null)
        stroke.strokeWidth = 2f * density
        stroke.color = accent
        c.drawPath(mark, stroke)
        val corner = 5f * density
        val long = 9f * density
        val short = 3f * density
        handle(c, rect.left, rect.top, corner, corner)
        handle(c, rect.right, rect.top, corner, corner)
        handle(c, rect.left, rect.bottom, corner, corner)
        handle(c, rect.right, rect.bottom, corner, corner)
        handle(c, rect.centerX(), rect.top, long, short)
        handle(c, rect.centerX(), rect.bottom, long, short)
        handle(c, rect.left, rect.centerY(), short, long)
        handle(c, rect.right, rect.centerY(), short, long)
    }

    private fun handle(c: Canvas, cx: Float, cy: Float, hw: Float, hh: Float) {
        frame.set(cx - hw, cy - hh, cx + hw, cy + hh)
        mark.reset()
        LoxySquircle.addRect(mark, frame, min(hw, hh), LoxySquircle.N_ICON)
        fill.color = Color.WHITE
        c.drawPath(mark, fill)
        stroke.strokeWidth = 1.5f * density
        stroke.color = accent
        c.drawPath(mark, stroke)
    }

    /** LED crop mode (§5): the whole matrix, dimmed outside the frame that stays visible. */
    private fun drawCrop(
        c: Canvas,
        e: LoxyCanvasLayout.Element,
        g: CanvasGeometry,
        canvasName: String,
        d: DisplayState,
    ) {
        val crop = d.cropRect ?: currentCrop(e)
        LoxyCanvasRenderer.cellRect(e, g.area, canvasName, rect)
        val grid = ledGrid(e, rect)
        val m = RectF(grid[0], grid[1], grid[0] + grid[2] * ledCols(e),
            grid[1] + grid[2] * ledRows(e))
        cropFrame(e, rect, crop, frame)
        fill.color = 0xA6000000.toInt()
        c.drawRect(m.left, m.top, m.right, frame.top, fill)
        c.drawRect(m.left, frame.bottom, m.right, m.bottom, fill)
        c.drawRect(m.left, frame.top, frame.left, frame.bottom, fill)
        c.drawRect(frame.right, frame.top, m.right, frame.bottom, fill)
        val f = RectF(frame)
        mark.reset()
        LoxySquircle.addRect(mark, f, 4f * density, LoxySquircle.N_CARD)
        stroke.setPathEffect(null)
        stroke.strokeWidth = 2f * density
        stroke.color = accent
        c.drawPath(mark, stroke)
        val long = 9f * density
        val short = 3f * density
        handle(c, f.centerX(), f.top, long, short)
        handle(c, f.centerX(), f.bottom, long, short)
        handle(c, f.left, f.centerY(), short, long)
        handle(c, f.right, f.centerY(), short, long)
    }

    /**
     * The clock with LoxyClockFace, the lock screen's own drawer (LOXY_SAAT_TASARIMI.md). It
     * draws in screen pixels: the canvas is moved and scaled so ([left], [top]) is the screen's
     * origin at [scale], which makes the glass sample the blurred wallpaper where the clock
     * really is (Env.screenX / screenY = 0 on that canvas).
     */
    private fun drawClock(c: Canvas, e: LoxyCanvasLayout.Element, r: RectF, aod: Boolean,
            now: Long, left: Float, top: Float, scale: Float) {
        val s = max(0.01f, scale)
        val style = LoxyClockFace.Style.fromProps(e.props)
        clockEnv.density = density
        clockEnv.doze = if (aod) 1f else 0f
        // the AOD look chosen for it (317.13): what is arranged here is what the phone shows asleep
        clockEnv.aodLook = com.loxy.common.LoxyAodLook.of(
            android.provider.Settings.Secure.getString(appContext.contentResolver, LoxyKeys.AOD_STYLE), false)
        clockEnv.system24 = DateFormat.is24HourFormat(appContext)
        clockEnv.sharpWallpaper = sharpWallpaper
        clockEnv.lightWallpaper = lightWallpaper
        // the colours the lock screen's clock theme uses (ThemeConfig.getDefaultColor)
        clockEnv.ink = appContext.getColor(
            if (lightWallpaper) android.R.color.system_accent2_600 else android.R.color.system_accent1_100
        )
        clockEnv.screenW = screen[0]
        clockEnv.screenH = screen[1]
        clockEnv.screenX = 0f
        clockEnv.screenY = 0f
        // props.tz: the face reads the default zone, so show that zone's wall time.
        val tz = e.props.optString("tz", "")
        val shown = if (tz.isEmpty()) now else {
            now + TimeZone.getTimeZone(tz).getOffset(now) - TimeZone.getDefault().getOffset(now)
        }
        val alpha = e.alpha.coerceIn(0.1f, 1f) * (if (aod) 0.85f else 1f)
        val pad = 24f * density * s
        val save = if (alpha < 0.999f) {
            c.saveLayerAlpha(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad,
                (alpha * 255f).roundToInt())
        } else {
            c.save()
        }
        c.translate(left, top)
        c.scale(s, s)
        frame.set((r.left - left) / s, (r.top - top) / s, (r.right - left) / s,
            (r.bottom - top) / s)
        clockFace.draw(c, frame, shown, style, clockEnv, e.align ?: "center")
        c.restoreToCount(save)
    }
}
