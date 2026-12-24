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

import android.content.res.Resources
import com.android.systemui.loxy.LoxyPrefs
import com.loxy.common.LoxyKeys

/**
 * Notification card geometry for [LoxyKeys.NOTIF_CARD_STYLE]:
 * - "pixel" (default): AOSP's corners.
 * - "ios": far apart, almost capsules, drawn in from the edges.
 * - "minimal": close together and wide, for as many as possible at once.
 *
 * Item 336.1: "oneui" differed from the default by 4 dp of corner and 1 dp of gap; it is the default now.
 *
 * In every style every card is fully rounded (the "small" inner radius used between stacked AOSP
 * cards equals the outer one; item 62).
 */
object LoxyNotifStyle {
    const val PIXEL = "pixel"
    const val IOS = "ios"
    const val MINIMAL = "minimal"

    @JvmStatic fun style(): String = LoxyPrefs.getString(LoxyKeys.NOTIF_CARD_STYLE, PIXEL)

    @JvmStatic fun isStock(): Boolean = style().let { it != IOS && it != MINIMAL }

    /** Outer card radius in px; [aospPx] is the stock `notification_corner_radius`. */
    @JvmStatic
    fun cornerRadius(res: Resources, aospPx: Float): Float {
        val d = res.displayMetrics.density
        return when (style()) {
            IOS -> 40f * d
            MINIMAL -> 22f * d // item 269: 10 dp read as square on a card
            else -> aospPx
        }
    }

    /** Radius between adjacent cards; [aospPx] is `notification_corner_radius_small`. */
    @JvmStatic
    fun smallCornerRadius(res: Resources, aospPx: Float): Float =
        // Item 62 (16 Dec, "nothing square"): the AOSP small radius between stacked cards made the default style
        // look square-cornered. Every card is fully rounded in every style, the stock one included.
        cornerRadius(res, res.getDimension(com.android.systemui.res.R.dimen.notification_corner_radius))

    /** Gap between cards in px; [aospPx] is `notification_divider_height`. */
    @JvmStatic
    fun gap(res: Resources, aospPx: Int): Int {
        val d = res.displayMetrics.density
        return when (style()) {
            IOS -> (16f * d).toInt()
            MINIMAL -> (4f * d).toInt()
            // item 62: fully rounded cards 2 dp apart read as pinched seams; at least 6 dp between them
            else -> maxOf(aospPx, (6f * d).toInt())
        }
    }

    /**
     * Item 340.4a: whether an app's notifications lie on each other until they are opened: the newest one in front, the
     * edges of the cards behind it under it. The style for as many as possible at once keeps its lines.
     */
    @JvmStatic fun piles(): Boolean = style() != MINIMAL

    /** What a card in a pile shows of itself under the card before it, in px. */
    @JvmStatic fun pileStep(res: Resources): Int = (8f * res.displayMetrics.density).toInt()

    /** How much narrower than the card before it a card in a pile is, at each side, in px. */
    @JvmStatic fun pileSide(res: Resources): Int = (12f * res.displayMetrics.density).toInt()

    /** How much further in than the system places them the cards stand, in px (negative = further out). */
    @JvmStatic
    fun sideInset(res: Resources): Int {
        val d = res.displayMetrics.density
        return when (style()) {
            IOS -> (8f * d).toInt()
            MINIMAL -> (-6f * d).toInt()
            else -> 0
        }
    }

    /** Width of the per-app accent stripe in px (0 = none). */
    @JvmStatic
    fun accentStripeWidth(res: Resources): Float {
        val d = res.displayMetrics.density
        return if (style() == MINIMAL) 2f * d else 3f * d
    }
}
