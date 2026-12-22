/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.ContentResolver
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasStore
import com.loxy.common.LoxyClockFace
import com.loxy.common.LoxyNumerals
import com.loxy.drawing.pick.PickScenes
import kotlin.math.roundToInt

/**
 * The lock screen's clock as settings ("loxy_v_lock_clock" = its design, "..._size", "..._cam" and so on, item 313).
 * They are the props of the clock in the lock screen's document: the editor and these rows change the same thing.
 */
object LoxyLockClockPick {
    private const val KEY = PickScenes.LOCK_CLOCK

    /** Drags change the picture on every step; the document is stored when they pause. */
    private const val STORE_AFTER_MS = 120L

    private val writer by lazy { Handler(HandlerThread("LoxyLockClock").apply { start() }.looper) }
    private var doc: LoxyCanvasLayout? = null

    @JvmStatic fun owns(key: String?): Boolean = key != null && key.startsWith(KEY)

    /** Read the document again: another screen may have changed it. */
    @JvmStatic
    fun forget() {
        doc = null
    }

    @JvmStatic
    fun document(cr: ContentResolver): LoxyCanvasLayout = doc ?: LoxyCanvasStore.read(cr).also { doc = it }

    private fun clock(l: LoxyCanvasLayout, canvas: String = LoxyCanvasLayout.LOCK) =
        l.canvas(canvas).firstOrNull { it.type == LoxyCanvasLayout.CLOCK }

    private fun style(cr: ContentResolver) = LoxyClockFace.Style.fromProps(clock(document(cr))?.props)

    @JvmStatic fun design(cr: ContentResolver): String = style(cr).design.id

    @JvmStatic
    fun getInt(cr: ContentResolver, key: String, def: Int): Int {
        val s = style(cr)
        return when (key.removePrefix(KEY)) {
            "_size" -> s.size
            "_weight" -> s.weight
            "_width" -> s.width
            "_tall" -> s.figureHeight
            "_light" -> (s.light * 100f).roundToInt()
            else -> def
        }
    }

    @JvmStatic
    fun getBoolean(cr: ContentResolver, key: String, def: Boolean): Boolean =
        when (key.removePrefix(KEY)) {
            "_cam" -> style(cr).glass
            "_seconds" -> style(cr).seconds
            "_depth" -> clock(document(cr))?.props?.optBoolean("depth", true) ?: true
            else -> def
        }

    @JvmStatic
    fun getString(cr: ContentResolver, key: String): String {
        val s = style(cr)
        return when (key) {
            KEY -> s.design.id
            KEY + "_color" -> if (s.color == 0) "" else String.format("#%06X", s.color and 0xFFFFFF)
            else -> ""
        }
    }

    /** Whether the row [key] changes anything for the design and material that are chosen. */
    @JvmStatic
    fun matters(cr: ContentResolver, key: String): Boolean =
        when (key.removePrefix(KEY)) {
            "_width", "_tall" -> style(cr).design.widens
            "_light" -> style(cr).glass
            else -> true
        }

    @JvmStatic
    fun put(cr: ContentResolver, key: String, value: Any?) {
        val l = document(cr)
        val lock = clock(l) ?: l.add(LoxyCanvasLayout.LOCK, LoxyCanvasLayout.CLOCK) ?: return
        // the always-on clock follows as long as it is the same design
        val aod = clock(l, LoxyCanvasLayout.AOD)
            ?.takeIf { LoxyClockFace.Style.fromProps(it.props).design === LoxyClockFace.Style.fromProps(lock.props).design }
        set(lock, key, value)
        aod?.let { set(it, key, value) }
        val json = l.toJson()
        writer.removeCallbacksAndMessages(null)
        writer.postDelayed({ LoxyCanvasStore.write(cr, LoxyCanvasLayout.parse(json)) }, STORE_AFTER_MS)
    }

    private fun set(e: LoxyCanvasLayout.Element, key: String, value: Any?) {
        val p = e.props
        // a document from before the designs gets its design written with the first change
        if (!p.has("design")) LoxyClockFace.Style.choose(p, LoxyClockFace.Style.fromProps(p).design)
        when (key.removePrefix(KEY)) {
            "" -> LoxyClockFace.Style.choose(p, LoxyNumerals.design(value as String))
            "_cam" -> p.put("cam", value)
            "_seconds" -> p.put("seconds", value)
            "_depth" -> p.put("depth", value)
            "_size" -> p.put("size", value)
            "_weight" -> p.put("weight", value)
            "_width" -> p.put("width", value)
            "_tall" -> p.put("figureHeight", value)
            "_light" -> p.put("light", (value as Int) / 100.0)
            "_color" -> p.put("color", color(value as? String))
        }
    }

    private fun color(v: String?): Int =
        if (v.isNullOrEmpty() || !v.startsWith("#")) 0 else runCatching { Color.parseColor(v) }.getOrDefault(0)
}
