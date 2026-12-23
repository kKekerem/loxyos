/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.loxy.notification

import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow
import com.loxy.common.LoxyKeys

/**
 * How the lock screen shows its notifications (item 285), as chosen in its editor:
 * - [LIST]: as many cards as fit, the rest as icons under them.
 * - [STACK]: the first card, the edges of the ones waiting under it.
 * - [COUNT]: one pill with how many there are.
 * - [ICONS]: one pill with the apps' icons.
 *
 * Opening the shade shows all of them in every look; what may be read on the lock screen stays Android's own setting.
 */
object LoxyLockNotifLook {
    const val LIST = "list"
    const val STACK = "stack"
    const val COUNT = "count"
    const val ICONS = "icons"

    @JvmStatic
    fun look(): String =
        when (LoxyPrefs.getString(LoxyKeys.LOCK_NOTIF_MODE, LIST)) {
            STACK -> STACK
            COUNT -> COUNT
            // "compact" is what the key said before the editor had names for all four
            ICONS,
            "compact" -> ICONS
            else -> LIST
        }

    /** How many cards stand on the lock screen before the shelf; -1 = as many as fit. */
    @JvmStatic
    fun cards(): Int =
        when (look()) {
            STACK -> 1
            COUNT,
            ICONS -> 0
            else -> -1
        }

    /** The notifications behind [row]: those of its group, or itself. */
    @JvmStatic
    fun notificationsIn(row: ExpandableNotificationRow): Int = row.attachedChildren?.size?.coerceAtLeast(1) ?: 1
}
