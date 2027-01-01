/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.ai

import android.app.role.RoleManager
import android.content.Context
import android.os.Process
import android.provider.Settings

/**
 * Loxy AI's place in the system: Android's assistant, and what the keys and the bar at the bottom do. Nothing is kept
 * twice. Only the switches in Settings > Loxy AI change them, and switching off gives back what
 * was there before.
 */
class AiRole(private val context: Context) {
    private val prefs = AiPrefs(context)
    private val roles = context.getSystemService(RoleManager::class.java)

    val assistant: Boolean
        get() = roles.getRoleHolders(RoleManager.ROLE_ASSISTANT).contains(context.packageName)

    /** [done] is told whether it worked. With the assistant come both ways to open it; each can be switched off by itself. */
    fun setAssistant(on: Boolean, done: (Boolean) -> Unit) {
        val now = roles.getRoleHolders(RoleManager.ROLE_ASSISTANT).firstOrNull()
        val me = Process.myUserHandle()
        if (on) {
            if (now != context.packageName) prefs.before = now
            roles.addRoleHolderAsUser(RoleManager.ROLE_ASSISTANT, context.packageName, 0, me, context.mainExecutor) { worked ->
                if (worked) {
                    keys = true
                    bar = true
                }
                done(worked)
            }
            return
        }
        if (keys) keys = false
        if (bar) bar = false
        val old = prefs.before
        if (old != null) roles.addRoleHolderAsUser(RoleManager.ROLE_ASSISTANT, old, 0, me, context.mainExecutor) { done(it) }
        else roles.removeRoleHolderAsUser(RoleManager.ROLE_ASSISTANT, context.packageName, 0, me, context.mainExecutor) { done(it) }
    }

    /**
     * Power and volume up together open the assistant (the user's choice, 23 Dec 2026). The pair was one way to the power
     * menu, so that holding the power key has to open the menu from then on.
     */
    var keys: Boolean
        get() = Settings.Global.getInt(context.contentResolver, Settings.Global.KEY_CHORD_POWER_VOLUME_UP, -1) == PAIR_ASSISTANT
        set(on) {
            val cr = context.contentResolver
            if (on == keys) return
            if (on) {
                prefs.keysBefore = Settings.Global.getString(cr, Settings.Global.KEY_CHORD_POWER_VOLUME_UP)
                prefs.powerBefore = Settings.Global.getString(cr, Settings.Global.POWER_BUTTON_LONG_PRESS)
                Settings.Global.putInt(cr, Settings.Global.POWER_BUTTON_LONG_PRESS, POWER_MENU)
                Settings.Global.putInt(cr, Settings.Global.KEY_CHORD_POWER_VOLUME_UP, PAIR_ASSISTANT)
            } else {
                Settings.Global.putString(cr, Settings.Global.KEY_CHORD_POWER_VOLUME_UP, prefs.keysBefore)
                Settings.Global.putString(cr, Settings.Global.POWER_BUTTON_LONG_PRESS, prefs.powerBefore)
            }
        }

    /** Holding the bar at the bottom of the screen opens the assistant; the home screen's gestures ask for it. */
    var bar: Boolean
        get() = Settings.Secure.getInt(context.contentResolver, BAR, 0) == 1
        set(on) {
            Settings.Secure.putInt(context.contentResolver, BAR, if (on) 1 else 0)
        }

    private companion object {
        /** PhoneWindowManager.LONG_PRESS_POWER_GLOBAL_ACTIONS */
        const val POWER_MENU = 1

        /** KeyGestureController.POWER_VOLUME_UP_BEHAVIOR_ASSISTANT */
        const val PAIR_ASSISTANT = 3

        /** NavHandleLongPressHandler.OPENS_ASSISTANT */
        const val BAR = "loxy_ai_bar"
    }
}
