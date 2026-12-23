/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.WallpaperManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import com.android.settings.R
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyIconColors
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.ColorPainter
import com.loxy.drawing.pick.PickIcon
import com.loxy.drawing.pick.PickKit
import com.loxy.drawing.pick.PickOption
import com.loxy.drawing.pick.PickPainter
import com.loxy.drawing.pick.PickScene
import com.loxy.drawing.pick.PickScenes
import java.util.Date
import kotlin.math.abs
import kotlin.math.max

/**
 * Item 307: a choice that is about looks is made on a page of its own, on pictures that move, not in a list of names.
 * The page is the setting's own page with everything else taken away: the choice on top, the settings of the chosen
 * thing below ([PickScenes.related]).
 */
object LoxyPicks {
    @JvmStatic fun has(key: String?): Boolean = key != null && PickScenes.has(key)

    /** Whether the row [p] is chosen on a page of its own. */
    @JvmStatic
    fun opens(p: Preference): Boolean = if (p is ListPreference) has(p.key) else p is LoxyColorRolePreference && ColorPainter.has(p.key)

    /** Turns the inflated page into the page of the choice [key]; false when the page has no such choice. */
    @JvmStatic
    fun apply(screen: PreferenceScreen, key: String): Boolean {
        screen.findPreference<Preference>(key)?.let { if (it is LoxyColorRolePreference) return color(screen, it) }
        val list = screen.findPreference<ListPreference>(key) ?: return false
        keepOnly(screen, setOf(key) + PickScenes.related(key))
        list.isVisible = false
        val pick = LoxyPickPreference(screen.context, list)
        pick.order = -1
        screen.addPreference(pick)
        screen.title = list.title
        return true
    }

    private fun color(screen: PreferenceScreen, role: LoxyColorRolePreference): Boolean {
        keepOnly(screen, setOf(role.key))
        role.isVisible = false
        val pick = LoxyColorPickPreference(screen.context, role)
        pick.order = -1
        screen.addPreference(pick)
        screen.title = role.title
        return true
    }

    /** The parts of a chosen thing (the lock clock's size, colour...) show on its own page only. */
    @JvmStatic
    fun hideParts(screen: PreferenceScreen) {
        for (part in PickScenes.LOCK_CLOCK_PARTS) screen.findPreference<Preference>(PickScenes.LOCK_CLOCK + part)?.isVisible = false
    }

    private fun keepOnly(group: PreferenceGroup, keys: Set<String>) {
        for (i in group.preferenceCount - 1 downTo 0) {
            val p = group.getPreference(i)
            if (p is PreferenceGroup && p.key !in keys) {
                keepOnly(p, keys)
                if (p.preferenceCount == 0) group.removePreference(p)
            } else if (p.key !in keys) {
                group.removePreference(p)
            }
        }
    }
}

/** The choice itself: writes through the [list] it stands for, so that nothing about storing changes. */
class LoxyPickPreference(context: Context, private val list: ListPreference) : Preference(context) {
    private var view: LoxyPickView? = null

    init {
        key = "loxy_pick"
        layoutResource = R.layout.loxy_pick
        isPersistent = false
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holder.isDividerAllowedAbove = false
        holder.isDividerAllowedBelow = false
        val v = holder.findViewById(R.id.loxy_pick) as? LoxyPickView ?: return
        view = v
        v.show(list.key, list.entries, list.entryValues, list.value ?: "") { value ->
            if (list.callChangeListener(value)) list.value = value
        }
    }

    /** Another setting of the page, or the choice itself, was changed elsewhere: the drawings follow. */
    fun refresh() {
        view?.follow(list.value ?: "")
        view?.refresh()
    }
}

/** Shows a [PickPainter] and gives it touches, frames and names for TalkBack. */
class LoxyPickView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val source = LoxyPickSource(this)
    private var painter: PickPainter? = null
    private var key = ""
    private var onChosen: (String) -> Unit = {}
    private var last = 0L
    private var down = -1
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val seen = Rect()
    private val touch = Names()

    init {
        ViewCompat.setAccessibilityDelegate(this, touch)
    }

    fun show(key: String, names: Array<CharSequence>, values: Array<CharSequence>, chosen: String, onChosen: (String) -> Unit) {
        this.onChosen = onChosen
        refresh()
        if (painter != null && this.key == key) return follow(chosen)
        this.key = key
        val scene = PickScenes.of(key) ?: return
        source.lock = scene.lock
        painter = PickPainter(source.kit, scene, values.indices.map { PickOption(values[it].toString(), PickScenes.name(key, values[it].toString(), names[it].toString())) }, chosen)
        requestLayout()
    }

    fun follow(value: String) {
        painter?.follow(value)
        invalidate()
    }

    fun refresh() = source.refresh()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        source.attach()
    }

    override fun onDetachedFromWindow() {
        source.detach()
        last = 0L
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, painter?.layout(w.toFloat())?.toInt() ?: 0)
    }

    override fun onDraw(c: Canvas) {
        val p = painter ?: return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else (now - last) / 1000f
        last = now
        val moving = p.step(dt)
        p.draw(c, if (getLocalVisibleRect(seen)) seen else null)
        // frames only while someone can see them
        if (moving && isShown && hasWindowFocus()) postInvalidateOnAnimation() else last = 0L
    }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has) refresh()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = painter ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = p.hit(e.x, e.y)
                downX = e.x
                downY = e.y
                p.press(down)
                invalidate()
            }
            MotionEvent.ACTION_MOVE ->
                if (down >= 0 && (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) release()
            MotionEvent.ACTION_UP -> {
                val i = down
                release()
                if (i >= 0) choose(i)
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun release() {
        down = -1
        painter?.press(-1)
        invalidate()
    }

    private fun choose(i: Int) {
        val p = painter ?: return
        if (i == p.selected) return
        performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        p.select(i)
        onChosen(p.options[i].value)
        touch.invalidateRoot()
        invalidate()
    }

    override fun dispatchHoverEvent(e: MotionEvent) = touch.dispatchHoverEvent(e) || super.dispatchHoverEvent(e)

    private inner class Names : ExploreByTouchHelper(this) {
        override fun getVirtualViewAt(x: Float, y: Float): Int = painter?.hit(x, y)?.takeIf { it >= 0 } ?: INVALID_ID

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            painter?.options?.indices?.let { ids.addAll(it) }
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val p = painter ?: return
            val b = Rect()
            p.bounds(id).roundOut(b)
            node.setBoundsInParent(b)
            node.contentDescription = p.options[id].label
            node.className = "android.widget.RadioButton"
            node.isCheckable = true
            node.isChecked = id == p.selected
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, args: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            choose(id)
            return true
        }
    }
}

/** What the shared drawings need from the phone: settings, wallpaper, icons, time and charge, for one scene in [view]. */
internal class LoxyPickSource(private val view: View) {
    private val context = view.context
    val kit = PickKit(context.resources.displayMetrics.density)

    /** Values that were chosen but are not stored yet. */
    var staged: Map<String, Any?> = emptyMap()

    /** A value that changes under the finger: only what shows it is drawn again. */
    fun stage(values: Map<String, Any?>) {
        staged = values
        iconLooks.clear()
        kit.forget()
        readLock()
        view.invalidate()
    }

    /** True for a scene of the lock screen: over that one's wallpaper. */
    var lock = false
        set(on) {
            field = on
            if (attached) loadWallpaper()
            readLock()
        }
    private var attached = false
    private val iconsReady = Runnable { loadIcons() }
    private val iconsListener = LoxyIconAssets.Listener { view.post(iconsReady) }
    private val iconRenderer = LoxyIconRenderer(context)
    private val iconLooks = HashMap<String, LoxyIconRenderer.Params>()
    private var iconList: List<LoxyIconAssets.Icon> = emptyList()
    private val iconScreen = android.graphics.RectF()

    init {
        kit.values = { read(it) }
        kit.colors = { LoxyIconColors.resolve(context, it, true) }
        kit.fonts = { font(it) }
        kit.iconPainter = { c, r, i, key, value -> drawIcon(c, r, i, key, value) }
    }

    fun attach() {
        if (attached) return
        attached = true
        loadWallpaper()
        LoxyIconAssets.ensure(context, iconsListener)
        loadIcons()
    }

    fun detach() {
        attached = false
        LoxyIconAssets.remove(iconsListener)
    }

    fun refresh() {
        val c = context
        val m = c.resources.displayMetrics
        kit.screenWidth = m.widthPixels / m.density
        kit.screenHeight = m.heightPixels / m.density
        kit.camera(c.display?.cutout)
        kit.theme = LoxyDesign.theme(c)
        kit.accent = LoxyDesign.accent(c)
        kit.card = if (kit.theme == LoxyDesign.THEME_LIGHT) LoxyDesign.card(c) else 0xFF161618.toInt()
        kit.ink = LoxyDesign.textPrimary(c)
        kit.ink2 = LoxyDesign.textSecondary(c)
        kit.time = DateFormat.getTimeFormat(c).format(Date())
        c.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }?.let { kit.level = it }
        iconLooks.clear()
        kit.forget()
        readLock()
        view.invalidate()
    }

    fun read(key: String): String? {
        when (val v = staged[key]) {
            null -> Unit
            is Boolean -> return if (v) "1" else "0"
            else -> return v.toString()
        }
        val r = context.contentResolver
        return if (key.startsWith("status_bar_")) Settings.System.getString(r, key) else Settings.Secure.getString(r, key)
    }

    /** The body typeface an overlay package of loxy_v_font sets, read from the package itself; without one, Roboto. */
    private fun font(pkg: String): Typeface? {
        if (pkg.isEmpty() || pkg == "default") return Typeface.create("roboto", Typeface.NORMAL)
        return try {
            val r = context.packageManager.getResourcesForApplication(pkg)
            val id = r.getIdentifier("config_bodyFontFamily", "string", pkg)
            if (id != 0) Typeface.create(r.getString(id), Typeface.NORMAL) else null
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun loadWallpaper() {
        val of = if (lock) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
        wallpaper(context, of) {
            if (lock == (of == WallpaperManager.FLAG_LOCK)) {
                kit.wallpaper = it
                view.invalidate()
            }
        }
    }

    private fun readLock() {
        if (!lock) return
        kit.lock = LoxyLockClockPick.document(context.contentResolver)
        kit.hours24 = DateFormat.is24HourFormat(context)
        // the colours the lock screen's clock theme uses
        kit.wallInkDark = context.getColor(android.R.color.system_accent1_100)
        kit.wallInkLight = context.getColor(android.R.color.system_accent2_600)
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id != 0) kit.barsTop = context.resources.getDimension(id) / kit.density
    }

    /** Item 307: the icon as the home screen draws it with [key] set to [value]. */
    private fun drawIcon(c: Canvas, r: android.graphics.RectF, i: Int, key: String?, value: String?) {
        val icon = iconList.getOrNull(i) ?: return
        val look = iconLooks.getOrPut("$key=$value") {
            LoxyIconRenderer.read(context, if (key == null) staged else staged + (key to value))
        }
        // the piece of the wallpaper behind a small picture is not the screen's: the glass modes take the middle of it
        iconScreen.set(r.centerX() - 4f * r.width(), r.centerY() - 8f * r.width(), r.centerX() + 4f * r.width(), r.centerY() + 8f * r.width())
        iconRenderer.draw(c, r, icon, look, iconScreen, 0f, 0f)
    }

    private fun loadIcons() {
        iconList = LoxyIconAssets.icons().filter { it.flat != null }
        kit.icons = iconList.map { PickIcon(it.label ?: "", it.flat, it.color) }
        view.invalidate()
    }

    private companion object {
        private class Wall(val id: Int, val bitmap: Bitmap)

        private val walls = java.util.concurrent.ConcurrentHashMap<Int, Wall>()

        /** The wallpaper [of] a screen (FLAG_SYSTEM, FLAG_LOCK) as wide as the screen, kept until it changes. */
        fun wallpaper(c: Context, of: Int, ready: (Bitmap) -> Unit) {
            val app = c.applicationContext
            val main = Handler(Looper.getMainLooper())
            walls[of]?.let { ready(it.bitmap) }
            Thread({
                val wm = WallpaperManager.getInstance(app)
                // the lock screen without a wallpaper of its own shows the home screen's
                val which = if (of == WallpaperManager.FLAG_LOCK && wm.getWallpaperId(of) < 0) WallpaperManager.FLAG_SYSTEM else of
                val id = wm.getWallpaperId(which)
                if (walls[of]?.id == id) return@Thread
                val d = runCatching { wm.getDrawable(which) }.getOrNull() ?: return@Thread
                val w = max(1, app.resources.displayMetrics.widthPixels)
                val h = max(1, w * max(1, d.intrinsicHeight) / max(1, d.intrinsicWidth))
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, w, h)
                d.draw(Canvas(b))
                b.setHasMipMap(true)
                main.post {
                    walls[of] = Wall(id, b)
                    ready(b)
                }
            }, "LoxyPickWallpaper").start()
        }
    }
}

/**
 * The picture at the top of a page of Loxy UI: the same scenes the choices are made on, with what is set now, so that the
 * page, the choice and the phone show one thing (item 317).
 */
class LoxyPickHero(private val view: View) {
    private class Part(val key: String, val scene: PickScene, val source: LoxyPickSource)

    private var page = ""
    private var parts: List<Part> = emptyList()
    private var attached = false
    private var since = SystemClock.uptimeMillis()
    private val r = android.graphics.RectF()

    /** False when [page] has a picture of its own kind. */
    fun show(page: String): Boolean {
        if (page != this.page) {
            parts.forEach { it.source.detach() }
            this.page = page
            parts = (PAGES[page] ?: emptyList()).mapNotNull { key ->
                PickScenes.of(key)?.let { scene -> Part(key, scene, LoxyPickSource(view).also { it.lock = scene.lock }) }
            }
            if (attached) parts.forEach { it.source.attach() }
        }
        return parts.isNotEmpty()
    }

    fun attach() {
        attached = true
        parts.forEach { it.source.attach() }
    }

    fun detach() {
        attached = false
        parts.forEach { it.source.detach() }
    }

    fun refresh(staged: Map<String, Any?>) = parts.forEach {
        it.source.staged = staged
        it.source.refresh()
    }

    /** From the beginning (the page's "Test"). */
    fun restart() {
        since = SystemClock.uptimeMillis()
        view.invalidate()
    }

    fun draw(c: Canvas, w: Float, h: Float) {
        val t = (SystemClock.uptimeMillis() - since) / 1000f
        val wide = w / parts.size
        for ((i, part) in parts.withIndex()) {
            val k = part.source.kit
            k.frame()
            r.set(i * wide, 0f, (i + 1) * wide, h)
            part.scene.cell(c, r, part.source.read(part.key) ?: PickScenes.first(part.key), t % part.scene.cycle, k)
            k.hold(c)
        }
    }

    companion object {
        /** Whether the page [page] has a picture. */
        @JvmStatic fun has(page: String?): Boolean = page in PAGES

        private val PAGES = mapOf(
            "loxy_ui_main" to listOf(LoxyKeys.THEME_MODE, PickScenes.LOCK_CLOCK, LoxyKeys.HOME_GRID),
            "loxy_cat_look" to listOf(LoxyKeys.THEME_MODE, "loxy_cam_yer_bildirim"),
            "loxy_page_appearance" to listOf(LoxyKeys.THEME_MODE),
            "loxy_page_materials" to listOf("loxy_cam_yer_dock", "loxy_cam_yer_bildirim"),
            "loxy_page_display" to listOf("loxy_v_font"),
            "loxy_cat_screens" to listOf(LoxyKeys.HOME_GRID, LoxyKeys.ICON_MODE),
            "loxy_page_icons" to listOf(LoxyKeys.ICON_MODE, "loxy_icon_anim"),
            "loxy_page_navigation" to listOf("loxy_back_anim", "loxy_recents_style"),
            "loxy_page_keyboard" to listOf(LoxyKeys.KB_ANIM),
            "loxy_page_motion" to listOf(LoxyKeys.MOTION_APP_OPEN, LoxyKeys.SCREEN_OFF_ANIM),
            "loxy_cat_motion" to listOf(LoxyKeys.MOTION_APP_OPEN, LoxyKeys.SCREEN_OFF_ANIM),
            "loxy_page_wallpaper" to listOf(LoxyKeys.WALL_EFFECT),
            "loxy_page_boot" to listOf("loxy_power_anim"),
            "loxy_page_home" to listOf(LoxyKeys.HOME_GRID, LoxyKeys.DRAWER_LAYOUT),
            "loxy_page_notifications" to listOf("loxy_notif_anim", "loxy_edge_style"),
            "loxy_cat_panels" to listOf("loxy_notif_anim", LoxyKeys.ISLAND_MODE),
            "loxy_page_island" to listOf(LoxyKeys.ISLAND_MODE),
            "loxy_page_volume_power" to listOf(LoxyKeys.VOLUME_POSITION, LoxyKeys.POWER_MENU_STYLE),
            "loxy_cat_system" to listOf(LoxyKeys.VOLUME_POSITION, LoxyKeys.POWER_MENU_STYLE),
        )
    }
}
