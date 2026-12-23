/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyShortcutIcon
import java.util.concurrent.Executor

/** Opens the lock screen editor with one of the two bottom buttons selected ([LoxyLockButtons.SLOTS]). */
internal const val EXTRA_BUTTON = "loxy_button"

/**
 * What a button of the lock screen can do, as Android itself lists it for this phone (item 285), and which of it its
 * two bottom buttons do. SystemUI keeps both (its CustomizationProvider); nothing here is a list of our own.
 */
internal class LoxyLockButtons(
    private val context: Context,
    private val io: Executor,
    private val main: Handler,
) {
    /** [off]: why it cannot be used now, in Android's words; [fix] opens what changes that. */
    class Action(val id: String, val name: String, val icon: Drawable?, val off: String?, val fix: Intent?)

    var actions by mutableStateOf<List<Action>>(emptyList())
        private set

    private var chosen by mutableStateOf<Map<String, String>>(emptyMap())
    private var apps by mutableStateOf<Map<String, String>>(emptyMap())
    private var appIcons by mutableStateOf<Map<String, Drawable?>>(emptyMap())

    fun load() = io.execute { read() }

    private fun read() {
        val list = affordances(context)
        val now = HashMap<String, String>()
        try {
            context.contentResolver.query(table("selections"), null, null, null, null)?.use { c ->
                val slot = c.getColumnIndexOrThrow("slot_id")
                val id = c.getColumnIndexOrThrow("affordance_id")
                while (c.moveToNext()) now[c.getString(slot)] = c.getString(id)
            }
        } catch (e: Exception) {
            Log.w(TAG, "What the buttons do is not known", e)
        }
        val a = KEYS.mapValues { Settings.Secure.getString(context.contentResolver, it.value).orEmpty() }
        val icons = a.values.filter { it.isNotEmpty() }.associateWith { picture(context, list, APP_ACTION, it) }
        main.post {
            if (list.isNotEmpty()) actions = list
            chosen = now
            apps = a
            appIcons = icons
        }
    }

    /** What the button of [slot] does: an id of [actions], [APP] or "" for no button. */
    fun of(slot: String): String = chosen[slot].orEmpty().let { if (it.startsWith(APP)) APP else it }

    /** The app of [slot]'s button, flattened. */
    fun app(slot: String): String = chosen[slot]?.let { apps[it] }.orEmpty()

    /** The picture on [slot]'s button; null = there is no button. */
    fun icon(slot: String): Drawable? {
        val id = of(slot)
        return if (id == APP) appIcons[app(slot)] else icon(id, "")
    }

    /** The picture of an action, or of [target] where the action is an app. */
    fun icon(action: String, target: String): Drawable? {
        if (action != APP_ACTION) return picture(context, actions, action, target)
        return cache.getOrPut(target) { arrayOf(picture(context, actions, action, target)) }[0]
    }

    private val cache = HashMap<String, Array<Drawable?>>()

    /** [slot]'s button does [id] from now on; "" takes the button away. */
    fun choose(slot: String, id: String) {
        chosen = if (id.isEmpty()) chosen - slot else chosen + (slot to id)
        io.execute {
            try {
                val cr = context.contentResolver
                if (id.isEmpty()) {
                    cr.delete(table("selections"), null, arrayOf(slot))
                } else {
                    cr.insert(
                        table("selections"),
                        ContentValues().apply {
                            put("slot_id", slot)
                            put("affordance_id", id)
                        },
                    )
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "The button was not changed", e)
            }
            // what is shown is what Android has now, whatever became of the change
            read()
        }
    }

    /** [slot]'s button opens [component]. */
    fun chooseApp(slot: String, component: String) {
        val id = if (slot == START) "${APP}1" else "${APP}2"
        io.execute { Settings.Secure.putString(context.contentResolver, KEYS.getValue(id), component) }
        choose(slot, id)
    }

    companion object {
        private const val TAG = "LoxyLockButtons"
        const val START = "bottom_start"
        const val END = "bottom_end"
        val SLOTS = listOf(START, END)
        /** Affordances of ours: an app on a bottom button (SystemUI LoxyAppShortcut1/2QuickAffordanceConfig). */
        const val APP = "loxy_app_"

        /** Android's list, without the two of ours. */
        private fun affordances(context: Context): List<Action> {
            val list = ArrayList<Action>()
            try {
                val sysui = context.createPackageContext("com.android.systemui", 0)
                context.contentResolver.query(table("affordances"), null, null, null, null)?.use { c ->
                    val id = c.getColumnIndexOrThrow("id")
                    val name = c.getColumnIndexOrThrow("name")
                    val icon = c.getColumnIndexOrThrow("icon")
                    val enabled = c.getColumnIndexOrThrow("is_enabled")
                    val why = c.getColumnIndexOrThrow("enablement_explanation")
                    val fix = c.getColumnIndexOrThrow("enablement_action_intent")
                    while (c.moveToNext()) {
                        // the two apps of ours are one choice here: "Uygulama"
                        if (c.getString(id).startsWith(APP)) continue
                        val on = c.getInt(enabled) == 1
                        list.add(
                            Action(
                                c.getString(id),
                                c.getString(name),
                                runCatching { sysui.getDrawable(c.getInt(icon))?.mutate() }.getOrNull()
                                    ?.also { it.setTint(Color.WHITE) },
                                if (on) null else c.getString(why).orEmpty(),
                                if (on) null
                                else c.getString(fix)?.let {
                                    runCatching { Intent.parseUri(it, Intent.URI_INTENT_SCHEME) }.getOrNull()
                                },
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Android's shortcut list is not there", e)
            }
            return list
        }

        private fun table(name: String): Uri =
            Uri.parse("content://com.android.systemui.customization/lockscreen_quickaffordance/$name")

        /** The picture on every shortcut of [layout]'s lock screen, by element id. Asks SystemUI: not on the main thread. */
        @JvmStatic
        fun pictures(context: Context, layout: LoxyCanvasLayout): Map<String, Drawable> {
            val shortcuts = layout.canvas(LoxyCanvasLayout.LOCK).filter { it.type == LoxyCanvasLayout.SHORTCUT }
            if (shortcuts.isEmpty()) return emptyMap()
            val list = affordances(context)
            return shortcuts
                .mapNotNull { e ->
                    picture(context, list, e.props.optString("action", "flashlight"), e.props.optString("target", ""))
                        ?.let { e.id to it }
                }
                .toMap()
        }

        private fun picture(context: Context, list: List<Action>, action: String, target: String): Drawable? {
            if (action != APP_ACTION) {
                // "silent": documents written before the names were Android's own
                val id = if (action == "silent") "mute" else action
                return list.firstOrNull { it.id == id }?.icon
            }
            val app = if (target.isEmpty()) null else loadAppIcon(context, target)
            return app?.let { d ->
                LoxyShortcutIcon.of(d, context.resources.displayMetrics.density)
                    .also { if (it !is LoxyShortcutIcon.OwnColours) it.setTint(Color.WHITE) }
            }
        }

        /** props.action of a shortcut element that opens an app. */
        const val APP_ACTION = "app"
        private val KEYS = mapOf("${APP}1" to LoxyKeys.LOCK_APP_1, "${APP}2" to LoxyKeys.LOCK_APP_2)
    }
}
