/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyIconColors;
import com.loxy.drawing.pick.ColorPainter;

/**
 * A colour as a row: its circle and its name. It is chosen on a page of its own ({@link LoxyPicks}). The value is a
 * colour of the wallpaper ("wallpaper1".."wallpaper3", LoxyIconColors), a colour of the system ("accent1_600") or
 * "#RRGGBB"; empty is automatic.
 */
public class LoxyColorRolePreference extends Preference {
    private String mValue = "";

    public LoxyColorRolePreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onSetInitialValue(@Nullable Object defaultValue) {
        mValue = getPersistedString(defaultValue instanceof String ? (String) defaultValue : "");
        updateLook();
    }

    /** Another page may have changed the colour. */
    void reread() {
        String now = getPersistedString("");
        if (now == null) now = "";
        if (now.equals(mValue)) return;
        mValue = now;
        updateLook();
    }

    @NonNull
    String getValue() {
        return mValue;
    }

    void setValue(@NonNull String value) {
        if (!callChangeListener(value)) return;
        mValue = value;
        persistString(value);
        updateLook();
    }

    @Override
    public CharSequence getSummary() {
        return ColorPainter.Companion.swatchName(mValue);
    }

    /** The colour {@code value} paints with this key; the grounds take a darker tone of the wallpaper's colours. */
    int colorOf(String value) {
        if (LoxyIconColors.isWallpaperRole(value)) {
            return LoxyIconColors.wallpaper(getContext(), value,
                    getKey().endsWith("_bg") || getKey().endsWith("_bg_color"));
        }
        return LoxyIconRenderer.parseRole(getContext(), value);
    }

    private void updateLook() {
        int color = colorOf(mValue);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        int px = LoxyDesign.dpi(getContext(), 24);
        dot.setSize(px, px);
        dot.setColor(color != 0 ? color : Color.TRANSPARENT);
        dot.setStroke(LoxyDesign.dpi(getContext(), 1), LoxyDesign.withAlpha(
                LoxyDesign.textPrimary(getContext()), 0.25f));
        setIcon(dot);
        notifyChanged();
    }
}
