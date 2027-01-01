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
import android.graphics.Color
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceScreen
import androidx.preference.PreferenceViewHolder
import androidx.preference.TwoStatePreference
import com.android.settings.R
import com.android.settingslib.widget.NormalPaddingMixin
import com.android.settingslib.widget.SliderPreference
import com.loxy.common.LoxyCam
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyIconColors
import com.loxy.common.LoxySpringValue
import com.loxy.drawing.pick.PickColors
import com.loxy.drawing.pick.PickIcon
import com.loxy.drawing.pick.PickKit
import com.loxy.drawing.pick.PickRow
import com.loxy.drawing.pick.PickScenes
import com.loxy.drawing.pick.PickStage
import com.loxy.parca.ParcaYay
import java.util.Date
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How the settings of Loxy UI are chosen: an option where its row stands (items 375 and 409, [LoxyPickPanel]), a colour on a
 * page of its own (item 341), which is the setting's own page with everything else taken away.
 */
object LoxyPicks {
    /** Whether the row [p] is chosen on a page of its own. */
    @JvmStatic fun opens(p: Preference): Boolean = p is LoxyColorRolePreference && PickColors.has(p.key)

    /** Turns the inflated page into the page of the colour [key]; false when the page has no such colour. */
    @JvmStatic
    fun apply(screen: PreferenceScreen, key: String): Boolean {
        val role = screen.findPreference<Preference>(key) as? LoxyColorRolePreference ?: return false
        keepOnly(screen, setOf(role.key))
        role.isVisible = false
        val pick = LoxyColorPickPreference(screen.context, role)
        pick.order = -1
        screen.addPreference(pick)
        screen.title = role.title
        return true
    }

    /** What the row of a choice adds to the key of the setting. */
    const val PLACE = "@yer"

    /**
     * Every list of the page [screen] opens where its row stood, without a page or a window of its own. The list itself stays,
     * unseen: it is what stores the value.
     */
    fun inPlace(screen: PreferenceScreen, fresh: Boolean): List<LoxyPickPanel> {
        val lists = ArrayList<ListPreference>()
        fun collect(group: PreferenceGroup) {
            for (i in 0 until group.preferenceCount) {
                val p = group.getPreference(i)
                if (p is PreferenceGroup) collect(p) else if (p is ListPreference) lists += p
            }
        }
        collect(screen)
        return lists.mapNotNull { list ->
            val parent = list.parent ?: return@mapNotNull null
            val panel = LoxyPickPanel(screen.context, list)
            val row = panel.preference
            row.key = list.key + PLACE
            row.order = list.order
            row.isVisible = list.isVisible
            parent.addPreference(row)
            list.isVisible = false
            panel.fill(fresh)
            panel
        }
    }

    /** Shows or hides the setting [key] on [page]: its own row, or the one that stands for it. */
    @JvmStatic
    fun show(page: PreferenceGroup, key: String, visible: Boolean) {
        (page.findPreference<Preference>(key + PLACE) ?: page.findPreference<Preference>(key))?.isVisible = visible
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

/**
 * What the settings [rows] of a page were when it was opened, for its "Geri al" (item 375). A page that starts over by itself
 * (the theme changed on it) keeps what it was opened with, under [name].
 */
class LoxyPickMemory(private val rows: List<Preference>, name: String, fresh: Boolean) {
    private val before: HashMap<String, Any>

    init {
        if (fresh) kept.remove(name)
        before = kept.getOrPut(name) { HashMap() }
        for (p in rows) read(p)?.let { before.putIfAbsent(p.key, it) }
    }

    val changed get() = rows.any { read(it) != before[it.key] }

    fun restore() {
        for (p in rows) {
            val old = before[p.key]
            if (old == null || old == read(p) || !p.callChangeListener(old)) continue
            when (p) {
                is LoxyColorRolePreference -> p.value = old as String
                is ListPreference -> p.value = old as String
                is SliderPreference -> p.value = old as Int
                is TwoStatePreference -> p.isChecked = old as Boolean
            }
        }
    }

    private companion object {
        val kept = HashMap<String, HashMap<String, Any>>()

        fun read(p: Preference): Any? = when (p) {
            is LoxyColorRolePreference -> p.value
            is ListPreference -> p.value ?: ""
            is SliderPreference -> p.value
            is TwoStatePreference -> p.isChecked
            else -> null
        }
    }
}

/** A row of a card that is a view of its own, from edge to edge of the card. */
private class LoxyRowPreference(context: Context, private val view: View) : Preference(context), NormalPaddingMixin {
    init {
        layoutResource = R.layout.loxy_wide_row
        isPersistent = false
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val box = holder.itemView as ViewGroup
        if (view.parent === box) return
        (view.parent as? ViewGroup)?.removeView(view)
        box.removeAllViews()
        box.addView(view)
    }
}

/**
 * A choice as a row of its page ([PickRow]): its name and what is chosen; open, the options as small buttons with their names,
 * a few words about the chosen one and "Geri al" (item 409). It writes through the [list] it stands for, so that nothing about
 * storing changes.
 */
class LoxyPickPanel(
    private val context: Context,
    private val list: ListPreference,
    /** What the picture shows for the empty value, where that means "like everywhere else". */
    private val elsewhere: (() -> String)? = null,
) {
    private class Known(val value: String, val name: String, val about: String?)

    private val row = PickRow(context) { back() }
    private var values: List<String> = emptyList()
    private var options: List<Known> = emptyList()
    private var memory: LoxyPickMemory? = null

    val key: String get() = list.key

    /** Whether the picture at the top of the page can show it. */
    val pictured = PickScenes.has(list.key)

    /** For the list of the page. */
    val preference: Preference = LoxyRowPreference(context, row)

    /** What the picture shows for the choice now, and what that is called. */
    val shown: String get() = chosen().let { if (it.isEmpty() && elsewhere != null) elsewhere.invoke() else it }
    val name: String? get() = chosen().let { now -> options.firstOrNull { it.value.equals(now, ignoreCase = true) }?.name }

    /** Another option may be chosen now. */
    var followed: ((LoxyPickPanel) -> Unit)? = null

    /** A tap opened the row or closed it. */
    var turned: ((LoxyPickPanel, Boolean) -> Unit)? = null

    init {
        row.turned = { turned?.invoke(this, it) }
    }

    private fun value() = list.value ?: ""

    /** [fresh] = the page was just opened; "Geri al" goes back to what it found, kept under [name]. */
    fun fill(fresh: Boolean, name: String = key) {
        memory = LoxyPickMemory(listOf(list), name, fresh)
        write()
        follow()
    }

    private fun write() {
        values = list.entryValues.map { it.toString() }
        options = values.mapIndexed { i, value ->
            val text = list.entries[i].toString()
            val name = PickScenes.name(key, value, text)
            Known(value, name, PickScenes.about(name, text))
        }.sortedBy { PickScenes.waits(key, it.value) }
        val colours = values.any { it.startsWith("#") }
        row.show(
            list.title ?: "",
            options.map {
                PickRow.Option(
                    it.value, it.name, PickScenes.waits(key, it.value),
                    if (key == LoxySecureDataStore.V_FONT) bodyFont(context, it.value) else null,
                    if (colours) dot(it.value) else null,
                )
            },
            chosen(), ::choose,
        )
    }

    /** The colour an option of a list of colours stands for; 0 = the phone picks it by itself. */
    private fun dot(value: String): Int? = when {
        value.startsWith("#") -> Color.parseColor(value)
        value == "auto" -> 0
        else -> null
    }

    private fun choose(value: String) {
        if (value == value() || !list.callChangeListener(value)) return
        list.value = value
        follow()
    }

    private fun back() {
        memory?.restore()
        follow()
    }

    /** The option that is on: a colour of the user's own has none; any other unknown value is what the phone does by itself. */
    private fun chosen(): String {
        val now = value()
        val known = options.any { it.value.equals(now, ignoreCase = true) }
        return if (known || now.startsWith("#")) now else PickScenes.first(key).ifEmpty { options.firstOrNull()?.value ?: "" }
    }

    private fun follow() {
        val now = chosen()
        row.select(now, options.firstOrNull { it.value.equals(now, ignoreCase = true) }?.about, memory?.changed == true)
        followed?.invoke(this)
    }

    /** The list may have got other options, or nothing to do any more. */
    fun sync() {
        if (!values.contentEquals(list.entryValues)) {
            write()
            follow()
        }
        row.usable(list.isEnabled)
    }

    private fun List<String>.contentEquals(now: Array<CharSequence>) = size == now.size && indices.all { this[it].contentEquals(now[it]) }

    /** The choice, or another setting of the page, was changed. */
    fun refresh() {
        sync()
        follow()
    }

    fun open(yes: Boolean) = row.open(yes, row.isAttachedToWindow)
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
        if (!scene.still) setOnClickListener { replay() }
    }

    /** What the phone has for the choice, for a page that has no row for it. */
    val stored: String get() = source.read(choice) ?: PickScenes.first(choice)

    fun select(value: String, name: CharSequence?) {
        val s = stage
        if (s == null) {
            stage = PickStage(source.kit, scene, value)
            requestLayout()
        } else {
            s.select(value)
        }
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

    /** The movement from its beginning. */
    fun replay() {
        stage?.replay()
        invalidate()
    }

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
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY) {
            val h = MeasureSpec.getSize(heightSpec)
            stage?.fill(w.toFloat(), h.toFloat())
            return setMeasuredDimension(w, h)
        }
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
        if (has && isShown) refresh()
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

    /** Values that were chosen but are not stored yet. Those of the glass are lines of its file (item 421). */
    var staged: Map<String, Any?> = emptyMap()
        set(values) {
            field = values
            val glass = values.filterKeys(LoxyCam::isKey)
            kit.own = if (glass.isEmpty()) null else LoxyCam.now().with(glass.mapValues { it.value?.toString() })
        }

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

    /** The glass file was changed (item 421), here, by another app or by hand: everything made of glass is drawn anew. */
    private val glassChanged = Runnable {
        kit.forget()
        view.invalidate()
    }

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
        LoxyCam.watch(context, glassChanged)
        loadIcons()
    }

    fun detach() {
        attached = false
        LoxyCam.unwatch(glassChanged)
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
        // another icon pack or accent loads the icons anew
        if (attached) LoxyIconAssets.ensure(context, iconsListener)
        view.invalidate()
    }

    fun read(key: String): String? {
        when (val v = staged[key]) {
            null -> Unit
            is Boolean -> return if (v) "1" else "0"
            else -> return v.toString()
        }
        if (LoxyCam.isKey(key)) return LoxyCam.now().row(key).ifEmpty { null }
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
        iconRenderer.draw(c, r, icon, look, kit.wallDark)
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
 * The one picture at the top of a page (item 409): it shows the choice that is being made. The choices of a page take turns
 * in it, all in the same room, so that nothing below it moves.
 */
class LoxyPickTop(context: Context) : FrameLayout(context) {
    private val views = HashMap<String, LoxyPickView>()
    private var front: LoxyPickView? = null
    private var behind: LoxyPickView? = null
    private var room = 0f
    private var there = true

    /** The next choice comes over the one before it. */
    private val fade = LoxySpringValue(1f, SPRING) { v, _, settled ->
        front?.alpha = v.coerceIn(0f, 1f)
        if (settled) {
            behind?.visibility = GONE
            behind = null
        }
    }
    private val tall = LoxySpringValue(1f, SPRING) { v, _, _ ->
        visibility = if (v <= 0f && !there) INVISIBLE else VISIBLE
        requestLayout()
    }

    /** The choices [keys] will take turns here. */
    fun room(keys: Collection<String>) {
        room = PickStage.height(keys) * resources.displayMetrics.density
        requestLayout()
    }

    /** Shows the choice [key] with [value] on, which is called [name]; null = what is stored. */
    fun show(key: String, value: String?, name: CharSequence?) {
        val next = views.getOrPut(key) {
            LoxyPickView(context, key).also {
                it.visibility = GONE
                addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }
        }
        next.select(value ?: next.stored, name)
        if (next === front) return
        fade.snapTo(1f)
        val old = front
        front = next
        next.bringToFront()
        next.visibility = VISIBLE
        next.refresh()
        if (old == null || !isLaidOut || ParcaYay.hareketAzalt(context)) {
            old?.visibility = GONE
            next.alpha = 1f
            return
        }
        fade.snapTo(0f)
        behind = old
        fade.animateTo(1f)
    }

    /** A page that begins with pictures of its own has this one only while a row needs it. */
    fun there(yes: Boolean) {
        if (yes == there) return
        there = yes
        if (yes) front?.refresh()
        val to = if (yes) 1f else 0f
        if (isLaidOut && !ParcaYay.hareketAzalt(context)) tall.animateTo(to) else tall.snapTo(to)
    }

    /** A setting was changed: what shows it is read again. */
    fun refresh() {
        front?.refresh()
    }

    /** A value a finger is passing on a slider. */
    fun live(key: String, value: Any) {
        front?.live(key, value)
    }

    fun replay() {
        front?.replay()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        // the rows need their room too, also on a screen that lies on its side
        val full = if (front == null) 0 else min(room, MOST * resources.displayMetrics.heightPixels).roundToInt()
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(full, MeasureSpec.EXACTLY))
        setMeasuredDimension(measuredWidth, (full * tall.value().coerceIn(0f, 1f)).roundToInt())
    }

    override fun dispatchDraw(c: Canvas) {
        c.save()
        if (tall.value() < 1f) c.clipRect(0, 0, width, height)
        super.dispatchDraw(c)
        c.restore()
    }

    override fun onDetachedFromWindow() {
        fade.snapTo(1f)
        tall.snapTo(if (there) 1f else 0f)
        super.onDetachedFromWindow()
    }

    private companion object {
        /** At most this part of the window's height: the third where no finger has to reach. */
        const val MOST = 0.34f
        val SPRING = floatArrayOf(300f, 1f)
    }
}
