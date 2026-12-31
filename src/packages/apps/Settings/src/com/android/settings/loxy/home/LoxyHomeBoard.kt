/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home

import android.app.KeyguardManager
import android.app.UiModeManager
import android.app.WallpaperManager
import android.app.settings.SettingsEnums
import android.bluetooth.BluetoothManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.ColorDisplayManager
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.android.settings.AirplaneModeEnabler
import com.android.settings.R
import com.android.settings.core.SubSettingLauncher
import com.android.settings.display.NightDisplaySettings
import com.android.settings.display.darkmode.DarkModeSettingsFragment
import com.android.settings.homepage.SettingsHomepageActivity
import com.android.settings.loxy.LoxyPickSource
import com.android.settings.network.MobileNetworkListFragment
import com.android.settings.network.NetworkProviderSettings
import com.android.settings.network.telephony.MobileNetworkUtils
import com.android.settingslib.WirelessUtils
import com.android.settingslib.display.BrightnessUtils
import com.loxy.common.LoxyColors
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyKeys
import com.loxy.drawing.secure.SecureLockView
import com.loxy.parca.ParcaAyarKutulari
import com.loxy.parca.ParcaPano
import com.loxy.parca.ParcaPanoEkrani
import kotlin.math.roundToInt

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
        private val users = activity.getSystemService(UserManager::class.java)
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
        override fun baglantiOku(ne: String): String? = try {
            when (ne) {
                WIFI -> {
                    val info = activity.getSystemService(WifiManager::class.java).connectionInfo
                    when {
                        info == null || info.networkId == -1 -> "Bağlı değil"
                        else -> info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID }
                    }
                }
                MOBIL -> activity.getSystemService(TelephonyManager::class.java)
                    .createForSubscriptionId(SubscriptionManager.getDefaultDataSubscriptionId())
                    .networkOperatorName?.takeIf { it.isNotBlank() }
                BLUETOOTH -> activity.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
                    ?.filter { it.isConnected }?.map { it.alias ?: it.name }?.let { if (it.size > 1) "${it.size} cihaz" else it.firstOrNull() }
                else -> null
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "state of $ne", e)
            null
        }

        override fun acikMi(ne: String): Boolean = ne == GOZ && colors.isNightDisplayActivated

        // -------------------------------------------------------------- switching

        private fun forbidden(restriction: String) = users.hasUserRestriction(restriction)

        /** False: this switch is not the user's now (an administrator, flight mode, an emergency call); its page tells why. */
        override fun degistir(ne: String, acik: Boolean): Boolean = try {
            when (ne) {
                WIFI -> !forbidden(UserManager.DISALLOW_CHANGE_WIFI_STATE) &&
                    (!acik || WirelessUtils.isRadioAllowed(activity, Settings.Global.RADIO_WIFI)) &&
                    activity.getSystemService(WifiManager::class.java).setWifiEnabled(acik)
                BLUETOOTH -> !forbidden(UserManager.DISALLOW_BLUETOOTH) && !forbidden(UserManager.DISALLOW_CONFIG_BLUETOOTH) &&
                    (!acik || WirelessUtils.isRadioAllowed(activity, Settings.Global.RADIO_BLUETOOTH)) && bluetooth(acik)
                MOBIL -> !forbidden(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS) && mobileData(acik)
                UCAK -> !forbidden(UserManager.DISALLOW_AIRPLANE_MODE) && airplane(acik)
                KOYU_TEMA -> activity.getSystemService(UiModeManager::class.java).setNightModeActivated(acik)
                GOZ -> colors.setNightDisplayActivated(acik)
                else -> false
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "switch $ne", e)
            false
        }

        private fun bluetooth(on: Boolean): Boolean {
            val adapter = activity.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
            return if (on) adapter.enable() else adapter.disable()
        }

        private fun mobileData(on: Boolean): Boolean {
            val sub = SubscriptionManager.getDefaultDataSubscriptionId()
            if (!SubscriptionManager.isUsableSubscriptionId(sub)) return false
            MobileNetworkUtils.setMobileDataEnabled(activity, sub, on, false)
            return true
        }

        private fun airplane(on: Boolean): Boolean {
            if (AirplaneModeEnabler.isInEcmMode(activity, activity.getSystemService(TelephonyManager::class.java))) return false
            activity.getSystemService(ConnectivityManager::class.java).setAirplaneMode(on)
            return true
        }

        // -------------------------------------------------------------- brightness

        override fun parlaklik(): Float {
            val i = activity.display?.brightnessInfo ?: return super.parlaklik()
            val g = BrightnessUtils.convertLinearToGammaFloat(i.brightness, i.brightnessMinimum, i.brightnessMaximum)
            return ((g - BrightnessUtils.GAMMA_SPACE_MIN) / GAMMA).coerceIn(0f, 1f)
        }

        private fun panel(k: Float): Float? {
            val i = activity.display?.brightnessInfo ?: return null
            val g = BrightnessUtils.GAMMA_SPACE_MIN + (k.coerceIn(0f, 1f) * GAMMA).roundToInt()
            return BrightnessUtils.convertGammaToLinearFloat(g, i.brightnessMinimum, i.brightnessMaximum)
        }

        override fun parlaklikYaz(k: Float): Boolean {
            if (users.hasBaseUserRestriction(UserManager.DISALLOW_CONFIG_BRIGHTNESS, Process.myUserHandle())) return false
            display.setTemporaryBrightness(activity.displayId, panel(k) ?: return false)
            return true
        }

        override fun parlaklikBitti(k: Float) {
            if (users.hasBaseUserRestriction(UserManager.DISALLOW_CONFIG_BRIGHTNESS, Process.myUserHandle())) return
            display.setBrightness(activity.displayId, panel(k) ?: return)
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
        private const val TAG = "LoxyHomeBoard"
        private const val TITLE_TOP = 92f
        private const val ROWS_TOP = 12f
        private const val GAMMA = (BrightnessUtils.GAMMA_SPACE_MAX - BrightnessUtils.GAMMA_SPACE_MIN).toFloat()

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
