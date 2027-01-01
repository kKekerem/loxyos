/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.NetworkInfo
import android.net.wifi.WifiManager

/**
 * Whether the phone is joining a Wi-Fi network at this moment (detail 50). Android's tile only knows "connected" and
 * "not connected"; the Wi-Fi service says the steps in between with a broadcast that stays. Main thread only.
 */
internal object LoxyWifiJoin {
    private val listeners = LinkedHashSet<(Boolean) -> Unit>()
    private var listening = false
    var joining = false
        private set

    fun add(context: Context, listener: (Boolean) -> Unit) {
        listeners += listener
        if (listening) return
        listening = true
        val last =
            context.applicationContext.registerReceiver(
                receiver,
                IntentFilter(WifiManager.NETWORK_STATE_CHANGED_ACTION),
                Context.RECEIVER_EXPORTED,
            )
        if (last != null) take(last)
    }

    fun remove(listener: (Boolean) -> Unit) {
        listeners -= listener
    }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = take(intent)
        }

    private fun take(intent: Intent) {
        val now =
            when (intent.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO, NetworkInfo::class.java)?.detailedState) {
                NetworkInfo.DetailedState.CONNECTING,
                NetworkInfo.DetailedState.AUTHENTICATING,
                NetworkInfo.DetailedState.OBTAINING_IPADDR -> true
                else -> false
            }
        if (now == joining) return
        joining = now
        listeners.toList().forEach { it(now) }
    }
}
