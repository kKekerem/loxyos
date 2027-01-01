/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.island

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.loxy.LoxyIslandBridge
import com.android.systemui.loxy.edgelight.LoxyEdgeLightController
import com.android.systemui.loxy.statusbar.LoxyIslandRoom
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.shared.system.UncaughtExceptionPreHandlerManager
import com.android.systemui.statusbar.NotificationListener
import com.android.systemui.statusbar.NotificationLockscreenUserManager
import com.loxy.island.IslandController
import com.loxy.island.IslandHost
import dagger.Lazy
import javax.inject.Inject

/**
 * The island ([IslandController], vendor/loxy/lib/LoxyIsland) in SystemUI (items 186, 359). It gets its notifications
 * from SystemUI's own listener, and the bars beside it are told where it is heading in the frame it starts to go there.
 *
 * It must not be able to take SystemUI down with it for good: when it was in the way of two crashes within ten minutes it
 * stays off until they are older than that, and the phone goes on without an island.
 */
@SysUISingleton
class LoxyIsland
@Inject
constructor(
    private val context: Context,
    @Main private val main: Handler,
    private val listener: NotificationListener,
    private val users: Lazy<NotificationLockscreenUserManager>,
    private val starter: ActivityStarter,
    private val edgeLight: LoxyEdgeLightController,
    private val crashes: UncaughtExceptionPreHandlerManager,
) : IslandHost, NotificationListener.NotificationHandler {
    private var island: IslandController? = null
    /** What was posted when: the same post comes again when the listener connects anew. */
    private val posts = HashMap<String, Long>()
    /** What was there before SystemUI started has been told. */
    private var settled = false

    fun start() {
        if (fellTwice()) {
            Log.e(TAG, "The island took SystemUI down twice; it stays off for now")
            return
        }
        crashes.registerHandler(Thread.UncaughtExceptionHandler { _, e -> noteCrash(e) })
        val reader = HandlerThread("LoxyIsland", Process.THREAD_PRIORITY_DEFAULT)
        reader.start()
        val made = IslandController(context, main, Handler(reader.looper), this)
        made.start()
        island = made
        LoxyIslandBridge.island = made
        listener.addNotificationHandler(this)
    }

    // ------------------------------------------------------------------ what the island asks

    override fun onRoom(left: Int, right: Int) = LoxyIslandRoom.set(left, right)

    override fun onShown(shown: Boolean) {
        LoxyIslandBridge.shown = shown
    }

    override fun onHighlight(pkg: String, key: String, color: Int) = edgeLight.highlight(pkg, color)

    override fun concerns(userId: Int): Boolean = users.get().isCurrentProfile(userId)

    override fun open(start: Runnable) =
        starter.executeRunnableDismissingKeyguard(
            start,
            null,
            /* dismissShade= */ true,
            /* afterKeyguardGone= */ false,
            /* deferred= */ false,
        )

    // ------------------------------------------------------------------ notifications

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        val again = posts.put(sbn.key, sbn.postTime) == sbn.postTime
        val rank = Ranking()
        val importance =
            if (rankingMap.getRanking(sbn.key, rank)) rank.importance else IslandController.IMPORTANCE_UNKNOWN
        island?.posted(sbn, importance, settled && !again)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) {
        posts.remove(sbn.key)
        island?.removed(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) =
        onNotificationRemoved(sbn, rankingMap)

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {}

    override fun onNotificationsInitialized() {
        settled = true
    }

    // ------------------------------------------------------------------ the guard

    private fun memory() = context.getSharedPreferences("loxy_island", Context.MODE_PRIVATE)

    private fun fellTwice(): Boolean {
        val since = System.currentTimeMillis() - memory().getLong(CRASH_BEFORE, 0L)
        return since in 0..CRASH_WINDOW_MS
    }

    /** The process is going down: written at once. */
    private fun noteCrash(error: Throwable?) {
        if (!isOurs(error)) return
        val m = memory()
        m.edit()
            .putLong(CRASH_BEFORE, m.getLong(CRASH_LAST, 0L))
            .putLong(CRASH_LAST, System.currentTimeMillis())
            .commit()
    }

    private fun isOurs(error: Throwable?): Boolean {
        var e = error
        var depth = 0
        while (e != null && depth++ < 8) {
            if (e.stackTrace.any { it.className.startsWith("com.loxy.island.") }) return true
            e = e.cause
        }
        return false
    }

    private companion object {
        const val TAG = "LoxyIsland"
        const val CRASH_LAST = "crash_last"
        const val CRASH_BEFORE = "crash_before"
        const val CRASH_WINDOW_MS = 10 * 60 * 1000L
    }
}
