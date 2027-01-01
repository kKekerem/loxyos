/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;

import com.loxy.common.LoxyIconColors;
import com.loxy.drawing.pick.PickColors;
import com.loxy.parca.ParcaRenkNoktasi;

/**
 * A colour as a row: its circle and its name. It is chosen on a page of its own ({@link LoxyPicks}). The value is a
 * colour of the wallpaper ("wallpaper1".."wallpaper3", LoxyIconColors), a colour of the system ("accent1_600") or
 * "#RRGGBB"; empty is automatic.
 */
public class LoxyColorRolePreference extends Preference {
    /** dp: as large as the symbols of the other rows. */
    private static final float DOT = 26f;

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
        return PickColors.name(mValue);
    }

    /** The colour {@code value} paints with this key; the grounds take a darker tone of the wallpaper's colours. */
    int colorOf(String value) {
        if (LoxyIconColors.isWallpaperRole(value)) {
            return LoxyIconColors.wallpaper(getContext(), value, PickColors.ground(getKey()));
        }
        return LoxyIconRenderer.parseRole(getContext(), value);
    }

    private void updateLook() {
        setIcon(new ParcaRenkNoktasi(getContext(), DOT, colorOf(mValue), mValue.isEmpty()));
        notifyChanged();
    }
}
