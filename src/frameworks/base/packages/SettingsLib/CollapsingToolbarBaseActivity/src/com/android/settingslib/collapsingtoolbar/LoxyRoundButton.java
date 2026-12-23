/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.collapsingtoolbar;

import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;

/**
 * The back button of an AppCompat toolbar becomes the system's round button (357). The framework's part is reached by
 * name: this library is also built against the public SDK, and elsewhere the button simply keeps its own circle.
 */
public final class LoxyRoundButton {
    private static final String PART = "com.android.internal.loxy.LoxyButton";

    private LoxyRoundButton() {}

    /** Dresses the navigation button of [bar], once its icon is set. */
    public static void dress(@NonNull Toolbar bar) {
        CharSequence says = bar.getNavigationContentDescription();
        for (int i = 0; i < bar.getChildCount(); i++) {
            View c = bar.getChildAt(i);
            if (!(c instanceof ImageButton) || !TextUtils.equals(says, c.getContentDescription())) continue;
            try {
                Class<?> part = Class.forName(PART);
                part.getMethod("round", View.class).invoke(null, c);
                part.getMethod("bare", Drawable.class).invoke(null, ((ImageButton) c).getDrawable());
            } catch (ReflectiveOperationException | RuntimeException e) {
                // a system without the part
            }
            return;
        }
    }
}
