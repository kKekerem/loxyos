/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.launcher3.deviceprofile

import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.Utilities.getIconSizeWithOverlap
import kotlin.math.min

/**
 * Loxy OS adjustments applied on top of the computed profiles. Each function returns the input
 * unchanged when there is nothing to do, so the default path is exactly AOSP.
 */
object LoxyProfileTweaks {

    /**
     * Hides workspace labels (loxy_icon_labels = hide). Mirrors the AOSP
     * hideWorkspaceLabelsIfNotEnoughSpace() logic: the icon is centred in its cell and the label
     * space is given back.
     */
    @JvmStatic
    fun hideWorkspaceLabels(
        profile: WorkspaceProfile,
        inv: InvariantDeviceProfile,
    ): WorkspaceProfile {
        if (profile.isItemsLabelHidden) return profile
        val cellHeightPx = getIconSizeWithOverlap(profile.iconSizePx)
        return profile.copy(
            iconTextSizePx = 0,
            iconDrawablePaddingPx = 0,
            cellHeightPx = cellHeightPx,
            maxIconTextLineCount = 0,
            isItemsLabelHidden = true,
            cellLayoutHeightSpecification =
                ((cellHeightPx * inv.numRows) +
                    (profile.cellLayoutBorderSpacePx.y * (inv.numRows - 1)) +
                    profile.cellLayoutPaddingPx.top +
                    profile.cellLayoutPaddingPx.bottom),
        )
    }

    /** Forces single line workspace labels (loxy_icon_labels = single). */
    @JvmStatic
    fun singleLineWorkspaceLabels(profile: WorkspaceProfile): WorkspaceProfile =
        if (profile.maxIconTextLineCount <= 1) profile
        else profile.copy(maxIconTextLineCount = min(1, profile.maxIconTextLineCount))

    /**
     * Removes the space reserved for the hotseat search bar (loxy_home_search = 0). The non
     * inline bar size is iconSize + qsbSpace + qsbVisualHeight + bottomSpace, and the workspace
     * padding recomputes it from qsbSpace / qsbVisualHeight, so zeroing both keeps every caller
     * consistent.
     */
    @JvmStatic
    fun withoutHotseatQsb(
        values: HotseatProfileInitialValues,
        isVerticalBarLayout: Boolean,
    ): HotseatProfileInitialValues {
        if (isVerticalBarLayout || values.isQsbInline) return values
        return values.copy(
            qsbVisualHeight = 0,
            qsbSpace = 0,
            barSizePx = values.barSizePx - values.qsbSpace - values.qsbVisualHeight,
        )
    }
}
