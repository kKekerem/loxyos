/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.settings.accessibility;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.widget.LinearLayout;

import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;

import com.android.settings.R;
import com.android.settings.loxy.LoxyColorDots;

/**
 * Layout for Screen flash notification color picker: Stüdyo's colour dots, four in a row (417.4). The screen flashes in a
 * thin veil of the colour; the dots show the colour itself.
 */
public class ColorSelectorLayout extends LinearLayout {
    private static final int PER_ROW = 4;

    /** In the order of {@link R.array#screen_flash_notification_preset_opacity_colors}. */
    private static final int[] NAMES = {
            R.string.screen_flash_color_blue,
            R.string.screen_flash_color_azure,
            R.string.screen_flash_color_cyan,
            R.string.screen_flash_color_spring_green,
            R.string.screen_flash_color_green,
            R.string.screen_flash_color_chartreuse_green,
            R.string.screen_flash_color_yellow,
            R.string.screen_flash_color_orange,
            R.string.screen_flash_color_red,
            R.string.screen_flash_color_rose,
            R.string.screen_flash_color_magenta,
            R.string.screen_flash_color_violet,
    };

    private final int[] mColors;
    private final LoxyColorDots mDots;

    @Nullable
    private OnCheckedChangeListener mOnCheckedChangeListener;

    public ColorSelectorLayout(Context context) {
        this(context, null);
    }

    public ColorSelectorLayout(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        mColors = context.getResources()
                .getIntArray(R.array.screen_flash_notification_preset_opacity_colors);
        inflate(context, R.layout.layout_color_selector, this);
        mDots = findViewById(R.id.color_selector_dots);

        final int[] seen = new int[mColors.length];
        final CharSequence[] names = new CharSequence[mColors.length];
        for (int i = 0; i < mColors.length; i++) {
            seen[i] = mColors[i] | Color.BLACK;
            names[i] = i < NAMES.length ? context.getText(NAMES[i]) : "";
        }
        mDots.setColors(seen, names, PER_ROW);
        mDots.setOnChosen(this::told);
    }

    void setOnCheckedChangeListener(OnCheckedChangeListener listener) {
        mOnCheckedChangeListener = listener;
    }

    void setCheckedColor(@ColorInt int color) {
        int at = -1;
        for (int i = 0; i < mColors.length; i++) {
            if (mColors[i] == color) at = i;
        }
        if (at == mDots.getSelection()) return;
        mDots.setSelection(at);
        told();
    }

    int getCheckedColor(int defaultColor) {
        final int at = mDots.getSelection();
        return at < 0 || at >= mColors.length ? defaultColor : mColors[at];
    }

    private void told() {
        if (mOnCheckedChangeListener != null) {
            mOnCheckedChangeListener.onCheckedChanged(this);
        }
    }

    interface OnCheckedChangeListener {
        void onCheckedChanged(ColorSelectorLayout group);
    }
}
