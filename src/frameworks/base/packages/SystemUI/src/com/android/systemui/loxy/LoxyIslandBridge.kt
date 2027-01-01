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

package com.android.systemui.loxy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.util.Log
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import com.android.systemui.statusbar.notification.headsup.OnHeadsUpChangedListener
import com.loxy.common.LoxyKeys
import com.loxy.island.IslandController

/**
 * What the rest of SystemUI has to say to the island ([com.android.systemui.loxy.island.LoxyIsland]): the volume and the
 * brightness while they change, a notification that comes down from the top, a code that was copied. Plain calls on the
 * main thread: the island moves in the frame the finger does.
 */
object LoxyIslandBridge {
    private const val TAG = "LoxyIslandBridge"
    /** The card is back in the notch by then. */
    private const val AFTER_CARD_MS = 260L

    /** The island, null while it does not run. */
    var island: IslandController? = null

    /** Whether the island is on the screen. */
    @JvmStatic
    var shown = false

    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null

    /** Starts observing volume and the brightness setting. Called from LoxyCoreStartable. */
    fun start(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext ?: context
        appContext = app
        try {
            val filter =
                IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply {
                    addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
                }
            app.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(c: Context, intent: Intent) {
                        onVolumeIntent(c, intent)
                    }
                },
                filter,
                null,
                handler,
                Context.RECEIVER_EXPORTED,
            )
            app.contentResolver.registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                false,
                object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        onBrightnessSetting(app)
                    }
                },
                UserHandle.USER_ALL,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "The island does not hear the volume and the brightness", e)
        }
    }

    /** Tells the island whenever a notification is pinned to the top. */
    fun watchHeadsUp(headsUp: HeadsUpManager) {
        headsUp.addListener(
            object : OnHeadsUpChangedListener {
                override fun onHeadsUpPinned(entry: NotificationEntry) {
                    if (shown) island?.giveWay()
                }
            }
        )
    }

    /** "Kopyalandı" from the island, where the card just went. False: the island is off or does not say such things. */
    fun sayCopied(): Boolean {
        val it = island ?: return false
        if (LoxyPrefs.getString(LoxyKeys.ISLAND_MODE, "auto") == "off") return false
        if (LoxyPrefs.getInt("loxy_island_show_states", 1) == 0) return false
        handler.postDelayed({ it.sayCopied() }, AFTER_CARD_MS)
        return true
    }

    private fun onVolumeIntent(context: Context, intent: Intent) {
        if (!shown) return
        val stream = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
        if (stream < 0) return
        sendVolume(context, stream)
    }

    /**
     * The volume UI was asked for while the panel lives in the notch: send the level of the
     * stream the keys change (media while something plays, the ringer otherwise). The volume
     * broadcast alone did not reach the island on begonia (11 Nov).
     */
    @JvmStatic
    fun pingVolume() {
        val ctx = appContext ?: return
        if (!shown) return
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        val stream = if (am.isMusicActive) AudioManager.STREAM_MUSIC else AudioManager.STREAM_RING
        // The show request comes with the key press; the new level is set right after.
        handler.postDelayed({ sendVolume(ctx, stream) }, 40L)
    }

    private fun sendVolume(context: Context, stream: Int) {
        val am = context.getSystemService(AudioManager::class.java) ?: return
        try {
            val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
            val min = am.getStreamMinVolume(stream)
            val v = am.getStreamVolume(stream)
            val level = ((v - min).toFloat() / (max - min).coerceAtLeast(1)).coerceIn(0f, 1f)
            island?.showVolume(stream, level, am.isStreamMute(stream))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to read stream $stream", e)
        }
    }

    private fun onBrightnessSetting(context: Context) {
        if (!shown) return
        try {
            val v =
                Settings.System.getIntForUser(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    -1,
                    UserHandle.USER_CURRENT,
                )
            if (v >= 0) onBrightness(v / 255f)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to read brightness", e)
        }
    }

    /** The brightness slider moves (live while dragging), [fraction] 0..1. */
    @JvmStatic
    fun onBrightness(fraction: Float) {
        if (shown) island?.showBrightness(fraction.coerceIn(0f, 1f))
    }
}
