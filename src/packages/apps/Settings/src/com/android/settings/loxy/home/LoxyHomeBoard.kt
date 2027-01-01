/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home

import android.app.KeyguardManager
import android.app.WallpaperManager
import android.app.settings.SettingsEnums
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.ColorDisplayManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.android.settings.R
import com.android.settings.core.SubSettingLauncher
import com.android.settings.display.NightDisplaySettings
import com.android.settings.display.darkmode.DarkModeSettingsFragment
import com.android.settings.homepage.SettingsHomepageActivity
import com.android.settings.loxy.LoxyPickSource
import com.android.settings.network.MobileNetworkListFragment
import com.android.settings.network.NetworkProviderSettings
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.secure.SecureLockView
import com.loxy.parca.ParcaAyarKutulari
import com.loxy.parca.ParcaPano
import com.loxy.parca.ParcaPanoEkrani

/**
 * The first page of Settings (item 353.1): the big title and the board of live tiles over the rows, the glass search
 * field at the thumb. The page and its parts are the Stüdyo's ([ParcaPanoEkrani]); here is what only Settings may do:
 * switch the radios, set the brightness, open the pages and keep the arrangement.
 */
class LoxyHomeBoard(private val activity: SettingsHomepageActivity) : DefaultLifecycleObserver {
    private val resolver = activity.contentResolver
    private val theme = LoxyDesign.theme(activity)
    private val tiles: Tiles
    private val page: ParcaPanoEkrani
    private var wallpaper: Bitmap? = null

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            page.geri()
        }
    }

    init {
        LoxyColors.extraDark(theme == LoxyDesign.THEME_EXTRA_DARK)
        tiles = Tiles()
        val scroll = activity.requireViewById<ViewGroup>(R.id.main_content_scrollable_container)
        page = ParcaPanoEkrani(activity, tiles, theme != LoxyDesign.THEME_LIGHT, TITLE_TOP, layout(resolver), object : ParcaPanoEkrani.Ev {
            override fun altBosluk(px: Int) = scroll.setPadding(0, 0, 0, px)

            override fun duzenleme(acik: Boolean) {
                back.isEnabled = acik
            }
        })
        val rows = activity.requireViewById<LinearLayout>(R.id.homepage_container)
        rows.addView(page.ust(), 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = LoxyDesign.dpi(activity, ROWS_TOP) })
        activity.requireViewById<ViewGroup>(R.id.settings_homepage_container).addView(page.alt(), ViewGroup.LayoutParams(-1, -1))
        page.aramaDugmesi().id = R.id.search_action_bar
        activity.onBackPressedDispatcher.addCallback(activity, back)
        activity.lifecycle.addObserver(this)
        LoxyPickSource.wallpaper(activity, WallpaperManager.FLAG_SYSTEM) {
            wallpaper = it
            tiles.duvarGeldi()
        }
    }

    /** The bars' heights: the rows fade away under the clock and the search field stands above the gesture bar. */
    fun insets(top: Int, bottom: Int) {
        page.ustPay(top)
        page.altPay(bottom)
    }

    override fun onResume(owner: LifecycleOwner) {
        page.basla()
        tiles.watch(true)
    }

    override fun onPause(owner: LifecycleOwner) {
        tiles.watch(false)
        page.dur()
    }

    private inner class Tiles : ParcaAyarKutulari(activity) {
        private val display = activity.getSystemService(DisplayManager::class.java)
        private val switches = LoxySwitches(activity)
        private val colors = activity.getSystemService(ColorDisplayManager::class.java)
        private val eyeComfort = ColorDisplayManager.isNightDisplayAvailable(activity)
        private var watching = false

        // the light follows the room too, not only this slider
        private val light = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = Unit

            override fun onDisplayRemoved(id: Int) = Unit

            override fun onDisplayChanged(id: Int) = sonraYenile()
        }

        fun watch(on: Boolean) {
            if (on == watching) return
            watching = on
            if (on) {
                display.registerDisplayListener(light, Handler(Looper.getMainLooper()), DisplayManager.EVENT_TYPE_DISPLAY_BRIGHTNESS)
            } else {
                display.unregisterDisplayListener(light)
            }
        }

        override fun duvar(): Bitmap? = wallpaper

        override fun guvenlikGorseli(c: Context): View = SecureLockView(c).apply {
            lockSize = 104f
            ground = LoxyColors.ramp(theme != LoxyDesign.THEME_LIGHT).cell
            setLocked(c.getSystemService(KeyguardManager::class.java).isDeviceSecure)
        }

        override fun duzenDegisti(p: ParcaPano, duzen: String) {
            Settings.Secure.putString(resolver, LoxyKeys.SETTINGS_BOARD, duzen.takeIf { it != ilkDuzen() })
            activity.mainFragment?.applyLoxyLayout()
        }

        override fun durumOku(ne: String): String? = when {
            ne == GOZ && eyeComfort -> if (colors.isNightDisplayActivated) "Açık" else "Kapalı"
            else -> null
        }

        /** What the connection itself reports; an unknown name stays unknown. */
        override fun baglantiOku(ne: String): String? = switches.name(ne)

        override fun acikMi(ne: String): Boolean = ne == GOZ && colors.isNightDisplayActivated

        /** False: this switch is not the user's now (an administrator, flight mode, an emergency call); its page tells why. */
        override fun degistir(ne: String, acik: Boolean): Boolean = switches.set(ne, acik)

        // -------------------------------------------------------------- brightness

        override fun parlaklik(): Float = switches.light() ?: super.parlaklik()

        override fun parlaklikYaz(k: Float): Boolean = switches.light(k, false)

        override fun parlaklikBitti(k: Float) {
            switches.light(k, true)
        }

        // -------------------------------------------------------------- pages

        override fun ac(ne: String) {
            when (ne) {
                WIFI -> open(NetworkProviderSettings::class.java.name)
                MOBIL -> open(MobileNetworkListFragment::class.java.name)
                KOYU_TEMA -> open(DarkModeSettingsFragment::class.java.name)
                GOZ -> open(NightDisplaySettings::class.java.name)
                else -> {
                    val home = activity.mainFragment ?: return
                    // the row's own way in, also when the tile stands for it and the row is not shown
                    (ROWS[ne] ?: WAYS[ne])?.firstNotNullOfOrNull { key ->
                        home.findPreference<androidx.preference.Preference>(key)?.takeIf { it.isEnabled }
                    }?.performClick()
                }
            }
        }

        private fun open(fragment: String) = SubSettingLauncher(activity)
            .setDestination(fragment)
            .setSourceMetricsCategory(SettingsEnums.DASHBOARD_SUMMARY)
            .setTitleRes(-1)
            .setIsSecondLayerPage(true)
            .launch()
    }

    companion object {
        private const val TITLE_TOP = 92f
        private const val ROWS_TOP = 12f

        /** Tiles that open the whole page of a row: while such a tile is on the board its row is not listed again. */
        private val ROWS = mapOf(
            ParcaAyarKutulari.LOXY_UI to listOf("top_level_loxy"),
            ParcaAyarKutulari.PIL to listOf("top_level_battery"),
            ParcaAyarKutulari.GUVENLIK to listOf("top_level_safety_center", "top_level_security"),
            ParcaAyarKutulari.DEPOLAMA to listOf("top_level_storage"),
            ParcaAyarKutulari.BILDIRIM to listOf("top_level_notifications"),
            ParcaAyarKutulari.UYGULAMA to listOf("top_level_apps"),
            ParcaAyarKutulari.KONUM to listOf("top_level_location"),
            ParcaAyarKutulari.TELEFON to listOf("top_level_about_device"),
        )

        /** Tiles that show one thing out of a page; the page keeps its row. */
        private val WAYS = mapOf(
            ParcaAyarKutulari.BAGLANTI to listOf("top_level_network"),
            ParcaAyarKutulari.UCAK to listOf("top_level_network"),
            ParcaAyarKutulari.BLUETOOTH to listOf("top_level_connected_devices"),
            ParcaAyarKutulari.PARLAKLIK to listOf("top_level_display"),
            ParcaAyarKutulari.SES to listOf("top_level_sound"),
        )

        private const val FIRST = ParcaAyarKutulari.ILK_DUZEN

        private fun layout(cr: ContentResolver): String = LoxyKeys.getString(cr, LoxyKeys.SETTINGS_BOARD, FIRST)

        /** Keys of the rows whose tile is on the board now. */
        @JvmStatic
        fun rowsOnBoard(cr: ContentResolver): Set<String> =
            layout(cr).split(' ').flatMapTo(HashSet()) { ROWS[it.substringBefore(':')] ?: emptyList() }
    }
}
