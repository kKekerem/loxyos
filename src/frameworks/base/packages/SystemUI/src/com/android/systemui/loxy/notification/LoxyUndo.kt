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
package com.android.systemui.loxy.notification

import android.os.Handler
import android.service.notification.NotificationStats
import android.view.View
import android.widget.FrameLayout
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.StatusBarState
import com.android.systemui.statusbar.notification.collection.NotifPipeline
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.coordinator.Coordinator
import com.android.systemui.statusbar.notification.collection.coordinator.dagger.CoordinatorScope
import com.android.systemui.statusbar.notification.collection.listbuilder.pluggable.NotifFilter
import com.android.systemui.statusbar.notification.collection.notifcollection.DismissedByUserStats
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifDismissInterceptor
import com.android.systemui.statusbar.notification.collection.render.NotificationVisibilityProvider
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.loxy.common.LoxySpringValue
import com.loxy.parca.ParcaYay
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 403.14: a notification swiped away in the panel or on the lock screen can be taken back for a few seconds. It is only
 * hidden until then: neither the system nor its app hears of the deletion before the time is up, the panel closes or the
 * screen goes to sleep. An app that changes or removes the notification meanwhile has the last word.
 */
@CoordinatorScope
class LoxyUndo
@Inject
constructor(
    @Main private val handler: Handler,
    @Application private val scope: CoroutineScope,
    private val bar: StatusBarStateController,
    private val shade: ShadeInteractor,
    private val visibility: NotificationVisibilityProvider,
) : Coordinator {

    /** [with]: the other notifications of the group that go when this summary goes. [from]: where the card went, px. */
    private class Held(
        val entry: NotificationEntry,
        val stats: DismissedByUserStats,
        val with: Set<String>,
        val from: Float?,
    )

    private lateinit var pipeline: NotifPipeline
    private lateinit var ended: NotifDismissInterceptor.OnEndDismissInterception
    /** Cards under way to the edge: their deletion is reported in this same turn of the main thread. */
    private val swiped = HashMap<String, Float>()
    private val held = LinkedHashMap<String, Held>()
    private val hidden = HashSet<String>()
    private var offer: LoxyUndoOffer? = null
    private var root: FrameLayout? = null
    private var watch: Job? = null
    private val timeUp = Runnable { finish() }

    override fun attach(pipeline: NotifPipeline) {
        this.pipeline = pipeline
        pipeline.addNotificationDismissInterceptor(interceptor)
        pipeline.addPreGroupFilter(filter)
        pipeline.addCollectionListener(arrivals)
        bar.addCallback(
            object : StatusBarStateController.StateListener {
                override fun onDozingChanged(isDozing: Boolean) {
                    if (isDozing) finishSoon()
                }

                override fun onStateChanged(newState: Int) {
                    if (!reachable(shade.isAnyExpanded.value)) finishSoon()
                }
            }
        )
        one = this
    }

    /** The list is on the screen and can be touched. */
    private fun reachable(expanded: Boolean) = expanded || bar.state == StatusBarState.KEYGUARD

    private fun onSwiped(row: ExpandableNotificationRow) {
        // a card that came down from the notch has no panel behind it in which it could be offered again
        if (row.isBundle || row.isPinned || bar.isDozing || !reachable(shade.isAnyExpanded.value)) return
        root = row.rootView as? FrameLayout ?: return
        val key = row.key
        val way = row.translation
        swiped[key] = if (way == 0f) row.width.toFloat() else if (way > 0) row.width.toFloat() else -row.width.toFloat()
        row.post { swiped.remove(key) }
    }

    private val filter =
        object : NotifFilter(TAG) {
            override fun shouldFilterOut(entry: NotificationEntry, now: Long) = entry.key in hidden
        }

    private val interceptor =
        object : NotifDismissInterceptor {
            override fun getName() = TAG

            override fun setCallback(callback: NotifDismissInterceptor.OnEndDismissInterception) {
                ended = callback
            }

            override fun shouldInterceptDismissal(entry: NotificationEntry): Boolean {
                if (entry.isCanceled) return false
                val group = entry.sbn.groupKey
                val leads = entry.sbn.notification.isGroupSummary
                val from = swiped[entry.key]
                // the unseen summary of a group goes just before the last card of that group
                val lastOfGroup = leads && swiped.keys.any { pipeline.getEntry(it)?.sbn?.groupKey == group }
                if (from == null && !lastOfGroup) return false
                val with = if (!leads) emptySet() else members(group).mapTo(HashSet()) { it.key }
                held[entry.key] = Held(entry, stats(entry), with, from)
                hidden += entry.key
                hidden += with
                handler.post(::offer)
                return true
            }

            override fun cancelDismissInterception(entry: NotificationEntry) {
                // changed or removed by its app: it is no longer ours to delete
                if (held.remove(entry.key) != null) settle()
            }
        }

    /** Something new in a group whose summary waits to be deleted: it would be deleted too, so the group comes back. */
    private val arrivals =
        object : NotifCollectionListener {
            override fun onEntryAdded(entry: NotificationEntry) = joined(entry)

            override fun onEntryUpdated(entry: NotificationEntry) = joined(entry)

            private fun joined(entry: NotificationEntry) {
                val group = entry.sbn.groupKey
                val waits = held.values.filter { it.entry.sbn.groupKey == group }
                if (waits.none { it.entry.sbn.notification.isGroupSummary }) return
                waits.forEach { held.remove(it.entry.key)?.entry?.row?.reset() }
                settle()
            }
        }

    private fun members(group: String) = pipeline.allNotifs.filter { it.sbn.groupKey == group }

    private fun stats(entry: NotificationEntry) =
        DismissedByUserStats(
            if (bar.state == StatusBarState.KEYGUARD) NotificationStats.DISMISSAL_LOCKSCREEN
            else NotificationStats.DISMISSAL_SHADE,
            NotificationStats.DISMISS_SENTIMENT_NEUTRAL,
            visibility.obtain(entry, true),
        )

    /** After [held] changed by itself: the list is built again by whoever changed it. */
    private fun settle() {
        hidden.clear()
        held.values.forEach {
            hidden += it.entry.key
            hidden += it.with
        }
        handler.post(::offer)
    }

    /** Shows how many cards can come back, or takes the offer away when there is none. */
    private fun offer() {
        val count = held.values.count { it.from != null }
        if (count == 0) {
            if (held.isNotEmpty()) finish() else close()
            return
        }
        val place = root ?: return finish()
        val now = offer ?: LoxyUndoOffer(place, ::undo).also { offer = it }
        now.show(count, bar.state == StatusBarState.KEYGUARD)
        handler.removeCallbacks(timeUp)
        handler.postDelayed(timeUp, now.patience(WAIT_MS))
        if (watch == null) watch = scope.launch { shade.isAnyExpanded.collect { if (!reachable(it)) finishSoon() } }
    }

    private fun close() {
        handler.removeCallbacks(timeUp)
        watch?.cancel()
        watch = null
        offer?.leave()
        offer = null
    }

    private fun finishSoon() {
        if (held.isNotEmpty()) handler.post(timeUp)
    }

    /** Nobody wanted them back: now they are deleted. */
    private fun finish() {
        val all = held.values.toList()
        held.clear()
        // they stay hidden until each of them is on its way out of the list
        all.forEach { ended.onEndDismissInterception(interceptor, it.entry, it.stats) }
        hidden.clear()
        // what the system does not delete with its group (something still running) is seen again
        if (all.any { it.with.isNotEmpty() }) filter.invalidateList(TAG)
        close()
    }

    private fun undo() {
        val all = held.values.toList()
        held.clear()
        hidden.clear()
        all.forEach { gone ->
            val row = gone.entry.row ?: return@forEach
            row.reset()
            row.setContentAlpha(1f)
            gone.from?.let { comeBack(row, it) }
        }
        filter.invalidateList(TAG)
        close()
    }

    /** The card comes in from the side to which it left. The list puts it back in its place, so it only slides. */
    private fun comeBack(row: ExpandableNotificationRow, from: Float) {
        fun slide() {
            var last = from
            var spring: LoxySpringValue? = null
            spring =
                LoxySpringValue(from, ParcaYay.uygun(row.context, ParcaYay.APPLE_SNAPPY)) { value, _, settled ->
                    // a finger that takes the card on its way has it
                    if (abs(row.translation - last) > 1f) {
                        spring?.stop()
                    } else {
                        last = if (settled) 0f else value
                        row.translation = last
                    }
                }
            row.translation = from
            // the others make room first, so that it does not slide over them
            row.postDelayed({ if (row.translation == from) spring.animateTo(0f) }, ROOM_MS)
        }
        if (row.isAttachedToWindow) return slide()
        row.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    slide()
                }

                override fun onViewDetachedFromWindow(v: View) {}
            }
        )
    }

    companion object {
        private const val TAG = "LoxyUndo"
        private const val WAIT_MS = 4000
        private const val ROOM_MS = 80L
        private var one: LoxyUndo? = null

        /** The user swiped [row] away; its deletion waits in the queue of the main thread and is reported right after this. */
        @JvmStatic
        fun swiped(row: ExpandableNotificationRow) {
            one?.onSwiped(row)
        }
    }
}
