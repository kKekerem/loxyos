/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.home

import android.app.Activity
import android.app.UiModeManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.hardware.display.ColorDisplayManager
import android.hardware.display.DisplayManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.TetheringManager
import android.net.wifi.WifiManager
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import com.android.settings.AirplaneModeEnabler
import com.android.settings.network.telephony.MobileNetworkUtils
import com.android.settingslib.TetherUtil
import com.android.settingslib.WirelessUtils
import com.android.settingslib.display.BrightnessUtils
import kotlin.math.roundToInt

/**
 * What the tiles of the first page and the round buttons of a page's head switch (items 353.1 and 417.3): one place that
 * knows how the radios, the location, the look of the screen and its light are read and set, and when that is not the
 * user's to do.
 */
class LoxySwitches(private val activity: Activity) {
    private val users = activity.getSystemService(UserManager::class.java)
    private val colors = activity.getSystemService(ColorDisplayManager::class.java)
    private val display = activity.getSystemService(DisplayManager::class.java)
    private val wifi get() = activity.getSystemService(WifiManager::class.java)
    private val phone get() = activity.getSystemService(TelephonyManager::class.java)
        .createForSubscriptionId(SubscriptionManager.getDefaultDataSubscriptionId())

    /** Null: this telephone has no such thing now (no SIM card, no radio). */
    fun isOn(what: String): Boolean? = try {
        when (what) {
            WIFI -> wifi?.isWifiEnabled
            BLUETOOTH -> activity.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled
            MOBILE -> if (SubscriptionManager.isUsableSubscriptionId(SubscriptionManager.getDefaultDataSubscriptionId())) phone.isDataEnabled else null
            AIRPLANE -> WirelessUtils.isAirplaneModeOn(activity)
            LOCATION -> activity.getSystemService(LocationManager::class.java).isLocationEnabled
            SHARING -> if (TetherUtil.isTetherAvailable(activity)) wifi.isWifiApEnabled else null
            DARK -> activity.resources.configuration.isNightModeActive
            NIGHT_LIGHT -> colors.isNightDisplayActivated
            else -> null
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "read $what", e)
        null
    }

    /** What the connection itself reports; an unknown name stays unknown. */
    fun name(what: String): String? = try {
        when (what) {
            WIFI -> {
                val info = wifi.connectionInfo
                when {
                    info == null || info.networkId == -1 -> "Bağlı değil"
                    else -> info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotBlank() && it != WifiManager.UNKNOWN_SSID }
                }
            }
            MOBILE -> phone.networkOperatorName?.takeIf { it.isNotBlank() }
            BLUETOOTH -> activity.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices
                ?.filter { it.isConnected }?.map { it.alias ?: it.name }?.let { if (it.size > 1) "${it.size} cihaz" else it.firstOrNull() }
            else -> null
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "name of $what", e)
        null
    }

    private fun forbidden(restriction: String) = users.hasUserRestriction(restriction)

    /** False: this switch is not the user's now (an administrator, flight mode, an emergency call); its page tells why. */
    fun set(what: String, on: Boolean): Boolean = try {
        when (what) {
            WIFI -> !forbidden(UserManager.DISALLOW_CHANGE_WIFI_STATE) &&
                (!on || WirelessUtils.isRadioAllowed(activity, Settings.Global.RADIO_WIFI)) && wifi.setWifiEnabled(on)
            BLUETOOTH -> !forbidden(UserManager.DISALLOW_BLUETOOTH) && !forbidden(UserManager.DISALLOW_CONFIG_BLUETOOTH) &&
                (!on || WirelessUtils.isRadioAllowed(activity, Settings.Global.RADIO_BLUETOOTH)) && bluetooth(on)
            MOBILE -> !forbidden(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS) && mobileData(on)
            AIRPLANE -> !forbidden(UserManager.DISALLOW_AIRPLANE_MODE) && airplane(on)
            LOCATION -> !forbidden(UserManager.DISALLOW_SHARE_LOCATION) && !forbidden(UserManager.DISALLOW_CONFIG_LOCATION) && location(on)
            SHARING -> !forbidden(UserManager.DISALLOW_CONFIG_TETHERING) && sharing(on)
            DARK -> activity.getSystemService(UiModeManager::class.java).setNightModeActivated(on)
            NIGHT_LIGHT -> colors.setNightDisplayActivated(on)
            else -> false
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "switch $what", e)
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

    private fun location(on: Boolean): Boolean {
        activity.getSystemService(LocationManager::class.java).setLocationEnabledForUser(on, Process.myUserHandle())
        return true
    }

    private fun sharing(on: Boolean): Boolean {
        if (!TetherUtil.isTetherAvailable(activity)) return false
        val m = activity.getSystemService(TetheringManager::class.java)
        if (on) {
            m.startTethering(TetheringManager.TETHERING_WIFI, activity.mainExecutor, object : TetheringManager.StartTetheringCallback {
                override fun onTetheringFailed(error: Int) {
                    Log.w(TAG, "sharing: $error")
                }
            })
        } else {
            m.stopTethering(TetheringManager.TETHERING_WIFI)
        }
        return true
    }

    // ------------------------------------------------------------------ the light of the screen

    /** 0..1 as the panel's slider counts; null when the screen does not say. */
    fun light(): Float? {
        val i = activity.display?.brightnessInfo ?: return null
        val g = BrightnessUtils.convertLinearToGammaFloat(i.brightness, i.brightnessMinimum, i.brightnessMaximum)
        return ((g - BrightnessUtils.GAMMA_SPACE_MIN) / GAMMA).coerceIn(0f, 1f)
    }

    /** [done]: the finger went up, the screen keeps it. False: an administrator keeps the light. */
    fun light(k: Float, done: Boolean): Boolean {
        if (users.hasBaseUserRestriction(UserManager.DISALLOW_CONFIG_BRIGHTNESS, Process.myUserHandle())) return false
        val i = activity.display?.brightnessInfo ?: return false
        val g = BrightnessUtils.GAMMA_SPACE_MIN + (k.coerceIn(0f, 1f) * GAMMA).roundToInt()
        val v = BrightnessUtils.convertGammaToLinearFloat(g, i.brightnessMinimum, i.brightnessMaximum)
        if (done) display.setBrightness(activity.displayId, v) else display.setTemporaryBrightness(activity.displayId, v)
        return true
    }

    companion object {
        private const val TAG = "LoxySwitches"
        private const val GAMMA = (BrightnessUtils.GAMMA_SPACE_MAX - BrightnessUtils.GAMMA_SPACE_MIN).toFloat()

        const val WIFI = "wifi"
        const val BLUETOOTH = "bluetooth"
        const val MOBILE = "mobil"
        const val AIRPLANE = "ucak"
        const val LOCATION = "konum"
        const val SHARING = "paylasim"
        const val DARK = "tema"
        const val NIGHT_LIGHT = "goz"
    }
}
