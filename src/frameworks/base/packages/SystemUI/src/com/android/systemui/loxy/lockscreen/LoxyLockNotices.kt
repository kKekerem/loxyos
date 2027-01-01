/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.lockscreen

import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Item 399: how many notifications wait, for the matrix of the lock screen and the AOD. Only the number: no app, no
 * text. What a service keeps there or what came without a sound does not count. Main thread.
 */
object LoxyLockNotices {
    fun interface Listener {
        fun onCount(count: Int)
    }

    var count = 0
        private set

    private val listeners = ArrayList<Listener>()

    fun start(scope: CoroutineScope, notifications: ActiveNotificationsInteractor) {
        scope.launch {
            notifications.allRepresentativeNotifications
                .map { all ->
                    all.values.count { !it.isSilent && !it.isAmbient && !it.isForegroundService && !it.isOngoingEvent && !it.isGroupSummary }
                }
                .distinctUntilChanged()
                .collect { n ->
                    count = n
                    for (l in ArrayList(listeners)) l.onCount(n)
                }
        }
    }

    fun add(l: Listener) {
        if (l !in listeners) listeners.add(l)
    }

    fun remove(l: Listener) {
        listeners.remove(l)
    }
}
