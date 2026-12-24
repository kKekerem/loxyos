/*
 * Copyright (C) 2026 Loxy OS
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

package com.android.systemui.loxy.lockscreen

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.runtime.mutableStateOf
import com.android.systemui.loxy.LoxyMaterials
import com.android.systemui.loxy.LoxySquircleDrawable
import com.android.systemui.loxy.LoxyTheme
import com.android.systemui.plugins.ActivityStarter
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasStore
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyMaterial
import com.loxy.common.LoxySprings
import java.util.concurrent.Executors

/** Loxy UI glass place of the lock screen widgets (com.android.internal.loxy.LoxyMaterial.PLACES). */
private const val LOXY_WIDGET_PLACE = "widget"

/**
 * Item 223 (16 Dec): a widget on the glass is part of the system material, not a card glued on top of it. Its own
 * opaque background (Android 12+ `android:id/background`, the view launchers theme) would cover the glass: it goes
 * transparent, the content stays, the corners come from the glass frame. An image there that is a photo stays
 * (only plain colour / shape fills go). Called after every layout: RemoteViews updates may set it again.
 */
internal fun loxyClearWidgetBackground(hostView: View) {
    val bg = hostView.findViewById<View>(android.R.id.background) ?: return
    if (bg.background != null) bg.background = null
    if (bg is android.widget.ImageView) {
        val d = bg.drawable
        if (
            d is android.graphics.drawable.ColorDrawable ||
                d is android.graphics.drawable.GradientDrawable ||
                d is android.graphics.drawable.ShapeDrawable
        ) {
            bg.setImageDrawable(null)
        }
    }
}

/** The widget ids SystemUI keeps for the lock screen (it holds BIND_APPWIDGET, so binding asks nothing). */
object LoxyLockWidgets {
    private const val TAG = "LoxyLockWidgets"

    /**
     * Binds one widget id per key of [wanted] (key -> provider) on [host]: keeps the ids whose
     * provider still matches, allocates and binds new ones, deletes the ids of keys that are
     * gone and the host's orphan ids. Returns key -> id for the ones that could be bound, in
     * the order of [wanted]. The ids live in device-protected storage ([prefsName]) so the
     * mapping is readable before the first unlock.
     */
    @JvmStatic
    fun bindKeyed(
        context: Context,
        host: AppWidgetHost,
        prefsName: String,
        wanted: Map<String, ComponentName>,
    ): Map<String, Int> {
        val prefs =
            context.createDeviceProtectedStorageContext()
                .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val manager = AppWidgetManager.getInstance(context) ?: return emptyMap()
        val editor = prefs.edit()
        // Delete ids of widgets that were removed from the layout.
        for ((key, value) in prefs.all) {
            if (key !in wanted) {
                (value as? Int)?.let { safeDelete(host, it) }
                editor.remove(key)
            }
        }
        val result = LinkedHashMap<String, Int>()
        for ((key, provider) in wanted) {
            var id = prefs.getInt(key, -1)
            if (id != -1 && manager.getAppWidgetInfo(id)?.provider != provider) {
                safeDelete(host, id)
                id = -1
            }
            if (id == -1) {
                id = host.allocateAppWidgetId()
                val ok =
                    try {
                        manager.bindAppWidgetIdIfAllowed(id, provider)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Unable to bind $provider", e)
                        false
                    }
                if (!ok) {
                    safeDelete(host, id)
                    editor.remove(key)
                    continue
                }
                editor.putInt(key, id)
            }
            result[key] = id
        }
        editor.apply()
        // Drop orphan ids of this host (e.g. after a crash between allocate and save).
        val known = result.values.toSet()
        try {
            host.appWidgetIds?.forEach { if (it !in known) safeDelete(host, it) }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to clean widget ids", e)
        }
        return result
    }

    private fun safeDelete(host: AppWidgetHost, id: Int) {
        try {
            host.deleteAppWidgetId(id)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to delete widget $id", e)
        }
    }
}

/**
 * Widgets placed by the lock / AOD editor (LOXY_KILIT_AOD_DUZENLEYICI.md): the "widget"
 * elements of the layout document's lock canvas, each at its own grid cells
 * ([LoxyCanvasWidgetsArea]). Widgets are lock-only (the editor does not offer them on the AOD
 * canvas). SystemUI hosts them with its own [AppWidgetHost]; the ids are keyed by the element id.
 * The editor stores only the provider: an id belongs to the host that allocated it.
 */
object LoxyCanvasWidgets {
    /** "LOXC" */
    const val HOST_ID = 0x4C4F5843
    private const val PREFS = "loxy_canvas_widgets"

    class Item(
        val element: LoxyCanvasLayout.Element,
        val provider: ComponentName,
        /** props.background: "glass" (default) or "none". */
        val glass: Boolean,
    ) {
        val key: String
            get() = "canvas:${element.id}"
    }

    @JvmStatic
    fun items(layout: LoxyCanvasLayout?): List<Item> {
        if (layout == null) return emptyList()
        val result = ArrayList<Item>()
        for (e in layout.canvas(LoxyCanvasLayout.LOCK)) {
            if (e.type != LoxyCanvasLayout.WIDGET || e.id.isNullOrEmpty()) continue
            val provider =
                ComponentName.unflattenFromString(e.props.optString("provider", "")) ?: continue
            result.add(Item(e, provider, e.props.optString("background", "glass") != "none"))
        }
        return result
    }

    @JvmStatic
    fun bindAll(context: Context, host: AppWidgetHost, items: List<Item>): Map<String, Int> =
        LoxyLockWidgets.bindKeyed(
            context,
            host,
            PREFS,
            items.associateTo(LinkedHashMap()) { it.key to it.provider },
        )
}

/**
 * Keeps the editor's widget elements bound and their frames alive for
 * [LoxyCanvasWidgetsArea]: reads the layout document (again when it changes and when the user
 * unlocks), binds the widgets on its own host and builds one frame per element (glass backing
 * or none). [awake] is false while dozing: the widgets belong to the lock canvas only.
 */
class LoxyCanvasWidgetController(
    private val context: Context,
    activityStarter: ActivityStarter,
) {
    class Shown(
        val item: LoxyCanvasWidgets.Item,
        val widgetId: Int,
        val frame: LoxyWidgetFrame,
        /** The widget is drawn in its light colours. */
        val light: Boolean,
    )

    val shown = mutableStateOf<List<Shown>>(emptyList())
    val awake = mutableStateOf(true)

    private val host = AppWidgetHost(context, LoxyCanvasWidgets.HOST_ID)
    private val main = Handler(Looper.getMainLooper())
    private var listening = false
    private var started = false
    private var generation = 0
    private var lightWallpaper = false

    private val observer =
        object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = reload()
        }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_USER_UNLOCKED) reload() else updateAwake()
            }
        }

    init {
        try {
            host.setInteractionHandler(
                RemoteViews.InteractionHandler { view, pendingIntent, response ->
                    val launch = response.getLaunchOptions(view)
                    if (pendingIntent.isActivity) {
                        // the fill-in intent says which row of a list was touched
                        activityStarter.startPendingIntentMaybeDismissingKeyguard(
                            pendingIntent,
                            /* dismissShade = */ true,
                            /* intentSentUiThreadCallback = */ null,
                            /* animationController = */ null,
                            launch.first,
                            launch.second?.toBundle(),
                            /* customMessage = */ null,
                        )
                        true
                    } else {
                        RemoteViews.startPendingIntent(view, pendingIntent, launch)
                    }
                }
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Default widget click handling", e)
        }
    }

    fun start() {
        if (started) return
        started = true
        try {
            context.contentResolver.registerContentObserver(LoxyCanvasStore.URI, false, observer)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to watch the layout document", e)
        }
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_UNLOCKED)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
        try {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to watch the screen", e)
        }
        updateAwake()
        reload()
    }

    fun stop() {
        if (!started) return
        started = false
        generation++
        try {
            context.contentResolver.unregisterContentObserver(observer)
        } catch (e: RuntimeException) {
            // not registered
        }
        try {
            context.unregisterReceiver(receiver)
        } catch (e: RuntimeException) {
            // not registered
        }
        if (listening) {
            try {
                host.stopListening()
            } catch (e: RuntimeException) {
                Log.w(TAG, "stopListening failed", e)
            }
            listening = false
        }
        shown.value = emptyList()
    }

    private fun updateAwake() {
        val pm = context.getSystemService(PowerManager::class.java)
        awake.value = pm == null || pm.isInteractive
    }

    private fun reload() {
        val gen = ++generation
        loader.execute {
            val layout =
                try {
                    LoxyCanvasStore.read(context.contentResolver)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Layout document not available", e)
                    null
                }
            val items = LoxyCanvasWidgets.items(layout)
            main.post { if (gen == generation && started) apply(items) }
        }
    }

    private fun apply(items: List<LoxyCanvasWidgets.Item>) {
        if (items.isEmpty()) {
            shown.value = emptyList()
            return
        }
        if (!listening) {
            try {
                host.startListening()
                listening = true
            } catch (e: RuntimeException) {
                // AppWidgetService is unavailable until the user is unlocked.
                Log.w(TAG, "Widget host not ready", e)
            }
        }
        val ids =
            try {
                LoxyCanvasWidgets.bindAll(context, host, items)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Widgets not available yet", e)
                emptyMap()
            }
        val manager = AppWidgetManager.getInstance(context)
        val old = shown.value.associateBy { it.item.key }
        val result = ArrayList<Shown>()
        for (item in items) {
            val id = ids[item.key] ?: continue
            val prev = old[item.key]
            // On the glass the wallpaper is what a widget is read against, not the theme of the system.
            val light = if (item.glass) lightWallpaper else systemLight()
            if (prev != null && prev.widgetId == id && prev.item.glass == item.glass && prev.light == light) {
                result.add(Shown(item, id, prev.frame, light))
                continue
            }
            try {
                val info = manager?.getAppWidgetInfo(id) ?: continue
                val hostView = host.createView(themed(light), id, info)
                result.add(Shown(item, id, LoxyWidgetFrame(context, hostView, item.glass), light))
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unable to show widget ${item.provider}", e)
            }
        }
        shown.value = result
    }

    /** The wallpaper turned light or dark: the widgets on glass are drawn again in the colours read on it. */
    fun setLightWallpaper(light: Boolean) {
        if (light == lightWallpaper) return
        lightWallpaper = light
        if (started && shown.value.any { it.item.glass }) reload()
    }

    private fun systemLight() =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
            Configuration.UI_MODE_NIGHT_YES

    /** RemoteViews take the day or night colours of an app from the configuration of the context they are drawn in. */
    private fun themed(light: Boolean): Context {
        if (light == systemLight()) return context
        val c = Configuration(context.resources.configuration)
        c.uiMode =
            (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (light) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
        return context.createConfigurationContext(c)
    }

    companion object {
        private const val TAG = "LoxyCanvasWidgets"
        private val loader = Executors.newSingleThreadExecutor()
    }
}

/**
 * One widget of the lock screen, on the system's glass or as it comes. It arrives on the system's spring (Anayasa
 * Madde 24), leaves on it when something passes over the lock screen, and is gone at once when the screen goes dark.
 */
class LoxyWidgetFrame(
    context: Context,
    private val hostView: AppWidgetHostView,
    private val glass: Boolean,
) : FrameLayout(context) {
    private var full = 1f
    private var here = false
    private var parked = false
    private val motion =
        com.loxy.common.LoxySpringValue(0f, LoxySprings.BASELINE) { v, _, settled ->
            alpha = full * v.coerceIn(0f, 1f)
            scaleX = 0.94f + 0.06f * v
            scaleY = scaleX
            if (settled) see()
        }

    init {
        visibility = INVISIBLE
        if (glass) {
            val fill =
                com.android.internal.graphics.ColorUtils.setAlphaComponent(
                    LoxyTheme.card(context),
                    LoxyMaterials.fillAlpha(LoxyMaterial.LOCK_WIDGET),
                )
            val shape =
                LoxySquircleDrawable(
                    fill,
                    LoxyDesign.dp(context, LoxyDesign.RADIUS_L),
                    specular = LoxyMaterials.wantsSpecularEdge(LoxyMaterial.LOCK_WIDGET),
                )
            background = shape
            clipToOutline = true
            // item 215e: the "widget" place of Loxy UI is system glass (shape from the drawable, body by the framework)
            shape.systemGlass = LoxyMaterials.systemGlass(this, LOXY_WIDGET_PLACE)
        }
        addView(
            hostView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    fun show(alpha: Float) {
        if (here) {
            if (full != alpha) {
                full = alpha
                this.alpha = alpha * motion.value().coerceIn(0f, 1f)
            }
            return
        }
        full = alpha
        here = true
        see()
        motion.animateTo(1f)
    }

    /** Something covers the lock screen: it keeps its state, and nothing of it is drawn. */
    fun park(on: Boolean) {
        if (on == parked) return
        parked = on
        see()
    }

    private fun see() {
        visibility = if (!parked && (here || motion.value() > 0.004f)) VISIBLE else INVISIBLE
    }

    fun leave() {
        if (!here) return
        here = false
        motion.animateTo(0f)
    }

    fun hide() {
        if (!here && visibility != VISIBLE) return
        here = false
        motion.snapTo(0f)
        see()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (glass) loxyClearWidgetBackground(hostView)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val density = resources.displayMetrics.density
        try {
            hostView.updateAppWidgetSize(Bundle(), listOf(SizeF(w / density, h / density)))
        } catch (e: RuntimeException) {
            Log.w("LoxyWidgetFrame", "Unable to size widget", e)
        }
    }
}
