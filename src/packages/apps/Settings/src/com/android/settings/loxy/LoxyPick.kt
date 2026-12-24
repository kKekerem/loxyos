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
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.CheckedTextView
import android.widget.TextView
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import com.android.settings.R
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyIconColors
import com.loxy.common.LoxyKeys
import com.loxy.drawing.pick.PickColors
import com.loxy.drawing.pick.PickIcon
import com.loxy.drawing.pick.PickKit
import com.loxy.drawing.pick.PickScene
import com.loxy.drawing.pick.PickScenes
import com.loxy.drawing.pick.PickStage
import com.loxy.drawing.pick.ThemeScene
import com.loxy.parca.ParcaRenkNoktasi
import java.util.Date
import kotlin.math.max

/**
 * Items 307 and 340.3: a choice that is about looks is made on a page of its own: one picture that moves stays at the top,
 * the options are rows below it. The page is the setting's own page with everything else taken away but the settings of the
 * chosen thing ([PickScenes.related]), which come last.
 */
object LoxyPicks {
    @JvmStatic fun has(key: String?): Boolean = key != null && PickScenes.has(key)

    /** Whether the row [p] is chosen on a page of its own. */
    @JvmStatic
    fun opens(p: Preference): Boolean = if (p is ListPreference) has(p.key) else p is LoxyColorRolePreference && PickColors.has(p.key)

    /** Turns the inflated page into the page of the choice [key]; false when the page has no such choice. */
    @JvmStatic
    fun apply(screen: PreferenceScreen, key: String): Boolean {
        screen.findPreference<Preference>(key)?.let { if (it is LoxyColorRolePreference) return color(screen, it) }
        val list = screen.findPreference<ListPreference>(key) ?: return false
        keepOnly(screen, setOf(key) + PickScenes.related(key))
        list.isVisible = false
        val options = LoxyPickOptions(screen.context, list)
        options.order = -1
        screen.addPreference(options)
        options.fill()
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

/** The body typeface an overlay package of loxy_v_font sets, read from the package itself; without one, Roboto. */
private fun bodyFont(context: Context, pkg: String): Typeface? {
    if (pkg.isEmpty() || pkg == "default") return Typeface.create("roboto", Typeface.NORMAL)
    return try {
        val r = context.packageManager.getResourcesForApplication(pkg)
        val id = r.getIdentifier("config_bodyFontFamily", "string", pkg)
        if (id != 0) Typeface.create(r.getString(id), Typeface.NORMAL) else null
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}

/** One option of a choice as a row: its name, a few words about it, and the tick when it is the chosen one. */
class LoxyOptionPreference(context: Context, val value: String) : Preference(context) {
    /** The letters the name is written in, for a choice of fonts. */
    var face: Typeface? = null

    var chosen = false
        set(on) {
            if (field == on) return
            field = on
            // a row that scrolled away has given its views to another one
            mark?.takeIf { it.tag === this }?.isChecked = on
        }
    private var mark: CheckedTextView? = null

    init {
        isPersistent = false
        widgetLayoutResource = R.layout.loxy_option_mark
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        face?.let { (holder.findViewById(android.R.id.title) as? TextView)?.typeface = it }
        val m = holder.findViewById(R.id.loxy_option_mark) as? CheckedTextView ?: return
        mark = m
        m.tag = this
        m.isChecked = chosen
        m.jumpDrawablesToCurrentState()
        ViewCompat.setAccessibilityDelegate(holder.itemView, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = "android.widget.RadioButton"
                info.isCheckable = true
                info.isChecked = chosen
            }
        })
    }
}

/**
 * The options of a choice, one row each (item 340.3). They write through the [list] they stand for, so that nothing about
 * storing changes. The less used ones wait behind "Daha fazla" (item 346.4); the chosen one always shows.
 */
class LoxyPickOptions(
    context: Context,
    private val list: ListPreference,
    /** What the picture shows for the empty value, where that means "like everywhere else". */
    private val elsewhere: (() -> String)? = null,
) : PreferenceCategory(context) {
    private var stage: LoxyPickView? = null
    private val more = Preference(context)
    private val rows = ArrayList<LoxyOptionPreference>()
    private var open = false

    init {
        key = "loxy_pick"
        layoutResource = com.android.settingslib.widget.category.R.layout.settingslib_expressive_untitled_preference_category
        isPersistent = false
    }

    private fun value() = list.value ?: ""

    /** Once the category is on the screen: rows can only be added to a group that is. */
    fun fill() {
        val names = list.entries.indices.map { list.entryValues[it].toString() to list.entries[it].toString() }
        for ((value, text) in names.sortedBy { PickScenes.waits(list.key, it.first) }) {
            val row = LoxyOptionPreference(context, value)
            val name = PickScenes.name(list.key, value, text)
            row.title = name
            row.summary = PickScenes.about(name, text)
            if (list.key == LoxySecureDataStore.V_FONT) row.face = bodyFont(context, value)
            if (list.key == ThemeScene.ACCENT) row.icon = dot(value)
            row.setOnPreferenceClickListener {
                choose(value)
                true
            }
            rows += row
            addPreference(row)
        }
        val waiting = names.count { PickScenes.waits(list.key, it.first) }
        if (waiting > 0) {
            more.isPersistent = false
            more.title = "Daha fazla"
            more.setOnPreferenceClickListener {
                open = true
                follow()
                true
            }
            addPreference(more)
        } else {
            open = true
        }
        follow()
    }

    private fun dot(value: String): Drawable {
        val color = LoxyIconColors.resolve(context, value, true)
        return ParcaRenkNoktasi(context, 26f, if (color != 0) color or (0xFF shl 24) else LoxyDesign.accent(context), false)
    }

    private fun choose(value: String) {
        if (value == value() || !list.callChangeListener(value)) return
        list.value = value
        stage?.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        follow()
    }

    /** The tick, the picture and the rows that show, after anything that may have changed them. */
    private fun follow() {
        val now = value()
        // a colour of the user's own has no row; any other unknown value is what the phone does without a choice
        val known = rows.any { it.value.equals(now, ignoreCase = true) }
        val chosen = if (known || now.startsWith("#")) now else PickScenes.first(list.key).ifEmpty { rows.first().value }
        for (row in rows) {
            row.chosen = row.value.equals(chosen, ignoreCase = true)
            row.isVisible = open || row.chosen || !PickScenes.waits(list.key, row.value)
        }
        val hidden = rows.count { !it.isVisible }
        more.isVisible = hidden > 0
        more.summary = "$hidden seçenek daha"
        stage?.select(if (chosen.isEmpty() && elsewhere != null) elsewhere.invoke() else chosen, rows.firstOrNull { it.chosen }?.title)
    }

    /** The picture for the top of the page. */
    fun stage(): LoxyPickView {
        val v = LoxyPickView(context, list.key)
        stage = v
        follow()
        return v
    }

    /** A value a finger is passing on a slider of the page. */
    fun live(key: String, value: Any) {
        stage?.live(key, value)
    }

    /** Another setting of the page, or the choice itself, was changed elsewhere. */
    fun refresh() {
        follow()
        stage?.refresh()
    }
}

/** The one picture of a choice ([PickStage]) with what it needs from the phone; a touch plays its movement again. */
class LoxyPickView(context: Context, private val choice: String) : View(context) {
    private val source = LoxyPickSource(this)
    private val scene = PickScenes.of(choice)!!
    private var stage: PickStage? = null
    private var last = 0L

    init {
        source.lock = scene.lock
        source.refresh()
        if (!scene.still) setOnClickListener {
            stage?.replay()
            invalidate()
        }
    }

    fun select(value: String, name: CharSequence?) {
        val s = stage
        if (s == null) stage = PickStage(source.kit, scene, value) else s.select(value)
        contentDescription = "Önizleme: " + (name ?: "kendi rengin")
        invalidate()
    }

    /** The colour [value] of the setting [key], on what it colours; [moving] = a finger is still choosing it. */
    fun color(key: String, value: String, moving: Boolean) {
        source.stage(if (moving) mapOf(key to value) else emptyMap())
        val look = PickColors.look(key, value, source.kit.choice(choice, PickScenes.first(choice)))
        val s = stage
        if (moving && s != null) s.follow(look) else select(look, null)
        contentDescription = "Önizleme: " + PickColors.name(value)
        invalidate()
    }

    fun refresh() {
        source.staged = emptyMap()
        source.refresh()
    }

    fun live(key: String, value: Any) = source.stage(mapOf(key to value))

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
        // the options need their room too, also on a screen that lies on its side
        val most = resources.displayMetrics.heightPixels * MOST
        setMeasuredDimension(w, stage?.layout(w.toFloat(), most)?.toInt() ?: 0)
    }

    override fun onDraw(c: Canvas) {
        val s = stage ?: return
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else (now - last) / 1000f
        last = now
        val moving = s.step(dt)
        s.draw(c)
        // frames only while someone can see them
        if (moving && isShown && hasWindowFocus()) postInvalidateOnAnimation() else last = 0L
    }

    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has) refresh()
    }

    private companion object {
        /** The largest part of the window's height the picture takes. */
        const val MOST = 0.42f
    }
}

/** What the shared drawings need from the phone: settings, wallpaper, icons, time and charge, for one scene in [view]. */
internal class LoxyPickSource(private val view: View) {
    private val context = view.context
    val kit = PickKit(context)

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
        kit.fonts = { bodyFont(context, it) }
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
        kit.card = if (kit.theme == LoxyDesign.THEME_LIGHT) LoxyDesign.card(c) else LoxyColors.CELL_DARK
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

    internal companion object {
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

    /** Values under a finger. */
    fun stage(values: Map<String, Any?>) = parts.forEach { it.source.stage(values) }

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
            "loxy_page_glass_places" to listOf("loxy_cam_yer_dock", "loxy_cam_yer_bildirim"),
            "loxy_page_ground" to listOf("loxy_ground_shade", "loxy_ground_drawer"),
            "loxy_page_display" to listOf("loxy_v_font"),
            "loxy_cat_screens" to listOf(LoxyKeys.HOME_GRID, LoxyKeys.ICON_MODE),
            "loxy_page_icons" to listOf(LoxyKeys.ICON_MODE, "loxy_icon_anim"),
            "loxy_page_navigation" to listOf("loxy_back_anim", "loxy_recents_style"),
            "loxy_page_keyboard" to listOf(LoxyKeys.KB_ANIM),
            "loxy_page_motion" to listOf(LoxyKeys.MOTION_APP_OPEN, LoxyKeys.SCREEN_OFF_ANIM),
            "loxy_cat_motion" to listOf(LoxyKeys.MOTION_APP_OPEN, LoxyKeys.SCREEN_OFF_ANIM),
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
