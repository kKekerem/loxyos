/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.network

import android.app.settings.SettingsEnums
import android.net.wifi.WifiManager
import android.view.WindowManager
import com.android.settings.R
import com.android.settings.core.SubSettingLauncher
import com.android.settings.wifi.ConfigureWifiSettings
import com.android.settingslib.spa.SpaAlert
import com.android.settingslib.spa.SpaDialogWindowTypeActivity
import com.android.settingslib.spa.widget.dialog.AlertDialogButton
import com.android.settingslib.wifi.WifiUtils.Companion.DIALOG_WINDOW_TYPE
import com.android.settingslib.wifi.WifiUtils.Companion.SSID

class WepNetworkDialogActivity : SpaDialogWindowTypeActivity() {

    override fun alert(): SpaAlert {
        val supported = getSystemService(WifiManager::class.java)?.isWepSupported == true
        return SpaAlert(
            title = String.format(
                getString(R.string.wifi_settings_wep_networks_blocked_title),
                intent.getStringExtra(SSID) ?: SSID
            ),
            message = getString(
                if (supported) R.string.wifi_settings_wep_networks_summary_toggle_off
                else R.string.wifi_settings_wep_networks_summary_blocked_by_carrier
            ),
            confirmButton = AlertDialogButton(
                getString(R.string.wifi_settings_ssid_block_button_close)
            ) { finish() },
            dismissButton = if (supported)
                AlertDialogButton(
                    getString(R.string.wifi_settings_wep_networks_button_allow)
                ) {
                    SubSettingLauncher(this)
                        .setTitleText(getText(R.string.network_and_internet_preferences_title))
                        .setSourceMetricsCategory(SettingsEnums.CONFIGURE_WIFI)
                        .setDestination(ConfigureWifiSettings::class.java.getName())
                        .launch()
                    finish()
                } else null,
        )
    }

    override fun getDialogWindowType(): Int {
        return intent.getIntExtra(
            DIALOG_WINDOW_TYPE,
            WindowManager.LayoutParams.FIRST_APPLICATION_WINDOW
        )
    }
}
