/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.Keep
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.android.settings.R
import com.android.settingslib.widget.GroupSectionDividerMixin
import com.loxy.common.LoxyDesign
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaMiniTelefon
import com.loxy.parca.ParcaResimKarti
import com.loxy.parca.ParcaSegment
import com.loxy.parca.ParcaYazi
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Item 369: the one place where a wallpaper is chosen. The lock screen and the home screen of this phone stay at the
 * top; a picture that is touched below shows on them at once and is set only by "Uygula". What moves (crystal, aurora,
 * video, parallax) is drawn by Loxy Duvar Kağıtları and opens in Android's own live preview.
 */
@Keep
class LoxyWallpaperFragment : LoxyPageFragment() {
    private var stage: LoxyWallpaperStage? = null

    override fun defaultPage() = PAGE

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (pick() != null) return
        val shelves = findPreference<LoxyWallpaperShelves>("loxy_walls") ?: return
        val s = LoxyWallpaperStage(requireContext(), shelves)
        stage = s
        setPinnedHeaderView(s)
    }

    override fun onDestroyView() {
        stage?.close()
        stage = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        stage?.refresh()
    }

    override fun onPreferenceTreeClick(preference: Preference): Boolean {
        when (preference.key) {
            "lx_wall_photo" -> startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PHOTO)
            "lx_wall_parallax" -> start(".ParallaxPickActivity", null)
            "lx_wall_crystal" -> start(".LivePickActivity", "kristal")
            "lx_wall_aurora" -> start(".LivePickActivity", "aurora")
            "lx_wall_video" -> start(".LivePickActivity", "video")
            else -> return super.onPreferenceTreeClick(preference)
        }
        return true
    }

    private fun start(activity: String, kind: String?) {
        try {
            startActivity(Intent().setClassName(PACKAGE, PACKAGE + activity).putExtra("tur", kind).putExtra("onizle", true))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.loxy_wall_no_live, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("the platform's own result of a picked document")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == PHOTO && resultCode == Activity.RESULT_OK && uri != null) stage?.photo(uri)
    }

    private companion object {
        const val PAGE = "loxy_page_wallpaper"
        const val PACKAGE = "com.loxy.wallpapers"
        const val PHOTO = 201
    }
}

/** A picture that can be the wallpaper: a Loxy pair or a single one, a gradient, or a photo of the user's. */
class LoxyWall private constructor(
    val id: String,
    val name: String,
    private val pair: Boolean = false,
    private val colors: IntArray? = null,
    private val photo: Uri? = null,
) {
    /** The file's name in this theme; null when the picture is not one of the files. */
    fun variant(dark: Boolean): String? = when {
        colors != null || photo != null -> null
        pair -> id + if (dark) "_dark" else "_light"
        else -> id
    }

    fun exists(dark: Boolean): Boolean = variant(dark)?.let { file(it).canRead() } ?: true

    /** The picture about [width] pixels wide; null when it cannot be read. */
    fun small(c: Context, dark: Boolean, width: Int): Bitmap? = when {
        colors != null -> gradient(width, width * 2)
        photo != null -> decode(c, photo, width, 1)
        else -> {
            val path = file(variant(dark)!!).path
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            o.inJustDecodeBounds = false
            o.inSampleSize = 1
            while (o.outWidth / (o.inSampleSize * 2) >= width) o.inSampleSize *= 2
            BitmapFactory.decodeFile(path, o)
        }
    }

    /**
     * Sets the picture on the screens [which] and writes down what is where: LoxyServices turns a pair with the theme only
     * on the screens that still show it, and the lock screen's clock finds the picture's prepared depth by its name.
     */
    @Throws(IOException::class)
    fun put(c: Context, dark: Boolean, which: Int) {
        val wm = WallpaperManager.getInstance(c)
        val m = c.resources.displayMetrics
        val w = min(m.widthPixels, m.heightPixels)
        val h = max(m.widthPixels, m.heightPixels)
        val file = variant(dark)
        val number = when {
            colors != null -> wm.setBitmap(gradient(w, h), null, true, which)
            photo != null -> {
                val b = decode(c, photo, w * 3 / 2, h * 3 / 2) ?: throw IOException(c.getString(R.string.loxy_wall_unreadable))
                wm.setBitmap(b, null, true, which)
            }
            else -> FileInputStream(file(file!!)).use { wm.setStream(it, null, true, which) }
        }
        val r = c.contentResolver
        if (which and WallpaperManager.FLAG_LOCK != 0) {
            Settings.Secure.putInt(r, "loxy_wall_lock_id", number)
            Settings.Secure.putString(r, "loxy_wall_lock_name", file)
        }
        if (which and WallpaperManager.FLAG_SYSTEM != 0) {
            Settings.Secure.putInt(r, "loxy_wall_id", number)
            Settings.Secure.putString(r, "loxy_wall_applied", if (pair) file else null)
            Settings.Secure.putString(r, "loxy_wall_pair", if (pair) id else "")
        }
    }

    private fun gradient(w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.DITHER_FLAG)
        p.shader = LinearGradient(0f, 0f, w * 0.4f, h.toFloat(), colors!![0], colors[1], Shader.TileMode.CLAMP)
        Canvas(b).drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        return b
    }

    companion object {
        private const val DIR = "/product/media/wallpaper/loxy/"

        val PAIRS = listOf(
            pair("pair00_pearl_wave", "İnci dalga"),
            pair("pair01_loxy_genesis", "Genesis"),
            pair("pair02_fluid_void", "Sıvı boşluk"),
            pair("pair03_prismatic_caustics", "Prizma ışığı"),
            pair("pair04_geometric_obsidian", "Obsidyen"),
            pair("pair05_spectral_aurora", "Kutup ışığı"),
            pair("pair06_matrix", "Matris"),
        )
        val CRYSTALS = listOf(
            LoxyWall("extra_spatial_ribbon_dark", "Kurdele"),
            LoxyWall("extra_fluid_crystal_dark", "Sıvı kristal"),
            LoxyWall("extra_prism_crystal_light", "Prizma"),
        )
        val GRADIENTS = listOf(
            gradient("gece", "Gece", 0xFF0F172A, 0xFF1E3A8A), // parca: duvar kağıdının kendi rengi
            gradient("grafit", "Grafit", 0xFF111111, 0xFF3A3A3C), // parca: duvar kağıdının kendi rengi
            gradient("kum", "Kum", 0xFFE7D9C4, 0xFFB89F7E), // parca: duvar kağıdının kendi rengi
            gradient("petrol", "Petrol", 0xFF003B46, 0xFF07575B), // parca: duvar kağıdının kendi rengi
            gradient("mor", "Mor", 0xFF2E1065, 0xFF7C3AED), // parca: duvar kağıdının kendi rengi
            gradient("gumus", "Gümüş", 0xFFF2F2F7, 0xFFD1D1D6), // parca: duvar kağıdının kendi rengi
        )

        fun photo(uri: Uri) = LoxyWall("photo:$uri", "", photo = uri)

        private fun pair(id: String, name: String) = LoxyWall(id, name, pair = true)

        private fun gradient(id: String, name: String, top: Long, bottom: Long) =
            LoxyWall(id, name, colors = intArrayOf(top.toInt(), bottom.toInt()))

        private fun file(name: String): File = File("$DIR$name.jpg").takeIf { it.canRead() } ?: File(DIR + "loxy_wall_$name.jpg")

        /** A photo the right way up, no larger than it takes to cover [w] x [h]. */
        private fun decode(c: Context, uri: Uri, w: Int, h: Int): Bitmap? = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = max(w / info.size.width.toFloat(), h / info.size.height.toFloat())
                if (s < 1f) {
                    d.setTargetSize(max(1, (info.size.width * s).roundToInt()), max(1, (info.size.height * s).roundToInt()))
                }
            }
        }.getOrNull()

        /** Width and height of the photo as it is shown; null when it cannot be read. */
        fun size(c: Context, uri: Uri): IntArray? {
            var size: IntArray? = null
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
                    size = intArrayOf(info.size.width, info.size.height)
                    d.setTargetSize(1, 1)
                }
            }
            return size
        }
    }
}

/** The top of the page: this phone's two screens with the picture that waits on them, which of them it is for, "Uygula". */
class LoxyWallpaperStage(context: Context, private val shelves: LoxyWallpaperShelves) : LinearLayout(context) {
    private val dark = LoxyDesign.theme(context) != LoxyDesign.THEME_LIGHT
    private val main = Handler(Looper.getMainLooper())
    private val work: ExecutorService = Executors.newFixedThreadPool(2)
    private val lock = Screen(WallpaperManager.FLAG_LOCK, R.string.loxy_wall_lock)
    private val home = Screen(WallpaperManager.FLAG_SYSTEM, R.string.loxy_wall_home)
    private val target = ParcaSegment(context)
    private val apply = ParcaDugme(context)
    private var waiting: LoxyWall? = null
    private var waitingPicture: Bitmap? = null
    private var setting = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val side = dp(LoxyDesign.PAGE_MARGIN)
        setPadding(side, dp(4f), side, dp(16f))
        addView(LinearLayout(context).apply {
            addView(lock.view)
            addView(home.view, LayoutParams(-2, -2).apply { marginStart = dp(24f) })
        }, LayoutParams(-2, -2))

        target.setKoyu(dark)
        target.setOgeler(text(R.string.loxy_wall_both), text(R.string.loxy_wall_lock), text(R.string.loxy_wall_home))
        target.setDinleyici { _, _, byUser -> if (byUser) paint() }
        apply.tur(ParcaDugme.Tur.BIRINCIL).boy(ParcaDugme.Boy.KUCUK).koyu(dark).yazi(text(R.string.loxy_wall_apply))
        apply.isEnabled = false
        apply.setOnClickListener { put() }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(target, LayoutParams(0, -2, 1f))
            addView(apply, LayoutParams(-2, -2).apply { marginStart = dp(12f) })
        }, LayoutParams(-1, -2).apply { topMargin = dp(14f) })

        shelves.chosen = ::wait
        shelves.pictures = { wall, width, ready ->
            work.execute {
                val b = wall.small(context.applicationContext, dark, width)
                main.post { if (b != null) ready(b) }
            }
        }
        apps()
    }

    /** One of the two screens with its name. */
    private inner class Screen(val which: Int, name: Int) {
        val phone = ParcaMiniTelefon(context).koyu(dark).en(PHONE).saat(which == WallpaperManager.FLAG_LOCK)
        private val label: TextView = ParcaYazi.uygula(TextView(context), ParcaYazi.Stil.DIPNOT).apply {
            setText(name)
            setTextColor(LoxyDesign.textSecondary(context))
            gravity = Gravity.CENTER
        }
        val view = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(phone, LayoutParams(-2, -2))
            addView(label, LayoutParams(-2, -2).apply { topMargin = dp(8f) })
        }
        private val name = text(name)
        private var now: Bitmap? = null

        /** What this screen really shows; a live wallpaper has no picture, its name says that it moves. */
        fun read() {
            val wm = WallpaperManager.getInstance(context)
            // the lock screen without a wallpaper of its own shows the home screen's
            val shown = if (wm.getWallpaperId(which) < 0) WallpaperManager.FLAG_SYSTEM else which
            val moves = wm.getWallpaperInfo(shown) != null
            label.text = if (moves) context.getString(R.string.loxy_wall_moving, name) else name
            if (moves) {
                now = null
                paint()
            } else {
                LoxyPickSource.wallpaper(context, which) {
                    now = it
                    paint()
                }
            }
        }

        fun show(waits: Bitmap?) {
            phone.duvar(waits ?: now)
        }

        fun settled(b: Bitmap?) {
            now = b
            label.text = name
        }
    }

    private fun which(): Int = when (target.secili) {
        1 -> WallpaperManager.FLAG_LOCK
        2 -> WallpaperManager.FLAG_SYSTEM
        else -> WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM
    }

    private fun paint() {
        for (s in listOf(lock, home)) s.show(waitingPicture?.takeIf { which() and s.which != 0 })
    }

    /** The screens as they are now, after the live preview or another app changed them. */
    fun refresh() {
        if (setting) return
        lock.read()
        home.read()
        if (waiting == null) shelves.mark(current())
    }

    /** The collection's picture on the home screen, when it is still the one that was set from here. */
    private fun current(): String? {
        val r = context.contentResolver
        val id = WallpaperManager.getInstance(context).getWallpaperId(WallpaperManager.FLAG_SYSTEM)
        if (id < 0 || id != Settings.Secure.getInt(r, "loxy_wall_id", -1)) return null
        return Settings.Secure.getString(r, "loxy_wall_pair")?.takeIf { it.isNotEmpty() }
    }

    private fun wait(wall: LoxyWall) {
        if (setting) return
        waiting = wall
        shelves.mark(wall.id)
        val width = dp(PHONE) * 3 / 2
        work.execute {
            val b = wall.small(context.applicationContext, dark, width)
            main.post {
                if (waiting !== wall) return@post
                if (b == null) {
                    waiting = null
                    Toast.makeText(context, R.string.loxy_wall_unreadable, Toast.LENGTH_SHORT).show()
                    return@post
                }
                waitingPicture = b
                apply.basari(false, null)
                apply.isEnabled = true
                paint()
            }
        }
    }

    /** A photo of the user's: says first when it is so small that the screen would have to stretch it. */
    fun photo(uri: Uri) {
        val app = context.applicationContext
        work.execute {
            val size = LoxyWall.size(app, uri)
            main.post {
                val m = resources.displayMetrics
                if (size == null || min(size[0], size[1]) >= min(m.widthPixels, m.heightPixels) * 0.6f) {
                    wait(LoxyWall.photo(uri))
                } else {
                    AlertDialog.Builder(context)
                        .setTitle(R.string.loxy_wall_small_title)
                        .setMessage(context.getString(R.string.loxy_wall_small_text, size[0], size[1], m.widthPixels, m.heightPixels))
                        .setPositiveButton(R.string.loxy_wall_small_use) { _, _ -> wait(LoxyWall.photo(uri)) }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun put() {
        val wall = waiting ?: return
        val picture = waitingPicture
        val which = which()
        setting = true
        apply.yukleniyor(true, null)
        val app = context.applicationContext
        work.execute {
            val error = runCatching { wall.put(app, dark, which) }.exceptionOrNull()
            main.post {
                setting = false
                apply.yukleniyor(false, null)
                if (error != null) {
                    Toast.makeText(app, error.message ?: text(R.string.loxy_wall_unreadable), Toast.LENGTH_LONG).show()
                    return@post
                }
                for (s in listOf(lock, home)) if (which and s.which != 0) s.settled(picture)
                waiting = null
                waitingPicture = null
                paint()
                apply.basari(true, text(R.string.loxy_wall_applied))
                apply.isEnabled = false
            }
        }
    }

    /** The home screen shows the user's own apps. */
    private fun apps() {
        val app = context.applicationContext
        work.execute {
            val icons = com.loxy.parca.ParcaAyarKutulari.simgeler(app, 20)
            main.post { home.phone.uygulamalar(icons) }
        }
    }

    fun close() {
        shelves.chosen = null
        shelves.pictures = null
        work.shutdown()
        main.removeCallbacksAndMessages(null)
    }

    private fun text(id: Int): String = context.getString(id)

    private fun dp(v: Float): Int = LoxyDesign.dpi(context, v)

    private companion object {
        const val PHONE = 104f
    }
}

/** The collections: a shelf of pictures for each, moved sideways. */
class LoxyWallpaperShelves(context: Context, attrs: android.util.AttributeSet?) : Preference(context, attrs), GroupSectionDividerMixin {
    var chosen: ((LoxyWall) -> Unit)? = null
    var pictures: ((LoxyWall, Int, (Bitmap) -> Unit) -> Unit)? = null
        set(value) {
            field = value
            if (value != null) for ((wall, card) in cards) load(wall, card)
        }
    private val dark = LoxyDesign.theme(context) != LoxyDesign.THEME_LIGHT
    private val cards = LinkedHashMap<LoxyWall, ParcaResimKarti>()
    private var marked: String? = null
    private val shelves = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        shelf(R.string.loxy_wall_shelf_loxy, R.string.loxy_wall_shelf_loxy_note, LoxyWall.PAIRS)
        shelf(R.string.loxy_wall_shelf_crystal, 0, LoxyWall.CRYSTALS)
        shelf(R.string.loxy_wall_shelf_gradient, 0, LoxyWall.GRADIENTS)
    }

    init {
        layoutResource = R.layout.loxy_wallpaper_shelves
        isPersistent = false
        isSelectable = false
    }

    /** The ring goes to the picture [id]; null = none of them is the wallpaper. */
    fun mark(id: String?) {
        marked = id
        val accent = LoxyDesign.accent(context)
        for ((wall, card) in cards) card.secili(wall.id == id, accent)
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val frame = holder.findViewById(R.id.loxy_wall_shelves) as? FrameLayout ?: return
        if (shelves.parent === frame) return
        (shelves.parent as? ViewGroup)?.removeView(shelves)
        frame.removeAllViews()
        frame.addView(shelves, FrameLayout.LayoutParams(-1, -2))
    }

    private fun LinearLayout.shelf(title: Int, note: Int, walls: List<LoxyWall>) {
        val here = walls.filter { it.exists(dark) }
        if (here.isEmpty()) return
        val side = dp(LoxyDesign.PAGE_MARGIN)
        addView(line(title, ParcaYazi.Stil.BASLIK3, LoxyDesign.textPrimary(context)),
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(side, dp(if (cards.isEmpty()) 8f else 26f), side, 0) })
        if (note != 0) {
            addView(line(note, ParcaYazi.Stil.DIPNOT, LoxyDesign.textSecondary(context)),
                LinearLayout.LayoutParams(-1, -2).apply { setMargins(side, dp(2f), side, 0) })
        }
        val row = LinearLayout(context).apply { setPadding(side, dp(12f), side, dp(4f)) }
        for (wall in here) {
            val card = ParcaResimKarti(context).ad(wall.name).koyu(dark)
            card.setOnClickListener { chosen?.invoke(wall) }
            cards[wall] = card
            row.addView(card, LinearLayout.LayoutParams(dp(CARD), -2).apply { if (row.childCount > 0) marginStart = dp(GAP) })
        }
        addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun load(wall: LoxyWall, card: ParcaResimKarti) {
        pictures?.invoke(wall, dp(CARD)) { card.resim(it) }
    }

    private fun line(text: Int, style: ParcaYazi.Stil, color: Int): TextView = ParcaYazi.uygula(TextView(context), style).apply {
        setText(text)
        setTextColor(color)
    }

    private fun dp(v: Float): Int = LoxyDesign.dpi(context, v)

    private companion object {
        const val CARD = 112f
        const val GAP = 12f
    }
}
