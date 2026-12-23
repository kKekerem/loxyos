/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy

import android.app.KeyguardManager
import android.content.Context
import com.android.systemui.plugins.ActivityStarter
import com.loxy.common.LoxyKeys
import java.security.SecureRandom

/** What Loxy Secure (item 290) does while the phone is locked. */
object LoxySecure {
    private val NETWORK_TILES =
        setOf("internet", "wifi", "cell", "bt", "airplane", "hotspot", "location")

    private var keyguard: KeyguardManager? = null
    private var starter: ActivityStarter? = null

    fun start(context: Context, activityStarter: ActivityStarter) {
        keyguard = context.getSystemService(KeyguardManager::class.java)
        starter = activityStarter
    }

    /** Runs [action] now, or once the phone is unlocked if it is locked and [key] asks for that. */
    @JvmStatic
    fun afterUnlock(context: Context, key: String, action: Runnable) {
        val s = starter
        if (s == null || !LoxyPrefs.getBool(context, key, false) || keyguard?.isDeviceLocked != true) {
            action.run()
        } else {
            s.dismissKeyguardThenExecute(
                {
                    action.run()
                    false
                },
                null,
                false,
            )
        }
    }

    /** The same for a tile of the panel; the panel stays open over the unlocked phone. */
    fun tile(spec: String, action: () -> Unit) {
        val s = starter
        if (
            s != null &&
                spec in NETWORK_TILES &&
                LoxyPrefs.getBool(LoxyKeys.SECURE_NETWORK, false) &&
                keyguard?.isDeviceLocked == true
        ) {
            s.postQSRunnableDismissingKeyguard { action() }
        } else {
            action()
        }
    }

    /** Which digit each key of a PIN pad has: 1 to 9 row by row, then the key at the bottom. */
    fun pinOrder(context: Context): List<Int> {
        val usual = (1..9) + 0
        return if (LoxyPrefs.getBool(context, LoxyKeys.SECURE_PIN, false)) {
            usual.shuffled(SecureRandom())
        } else {
            usual
        }
    }
}
