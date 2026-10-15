/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.loxy.common.LoxyDesign;

/** Views of the Loxy app drawer layouts (alphabetical letter headers). */
public final class LoxyDrawerViews {

    private LoxyDrawerViews() { }

    /** Full width letter header (LTD group header type, accent colour). */
    @NonNull
    public static View createSectionHeader(@NonNull Context context, @NonNull ViewGroup parent) {
        TextView tv = new TextView(context);
        tv.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxyLauncherStyle.drawerHeaderTextSp());
        tv.setTypeface(LoxyLauncherStyle.drawerHeaderTypeface());
        tv.setTextColor(LoxyLauncherStyle.drawerHeaderColor(context));
        tv.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        int h = LoxyDesign.dpi(context, LoxyDesign.PAGE_MARGIN + 4f);
        int top = LoxyDesign.dpi(context, LoxyDesign.GROUP_GAP - 4f);
        int bottom = LoxyDesign.dpi(context, LoxyDesign.GROUP_HEADER_GAP);
        tv.setPaddingRelative(h, top, h, bottom);
        tv.setSingleLine(true);
        tv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        tv.setAccessibilityHeading(true);
        return tv;
    }
}
