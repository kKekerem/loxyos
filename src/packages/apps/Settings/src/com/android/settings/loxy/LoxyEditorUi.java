/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import com.loxy.common.LoxyDesign;

/** What the pages of Loxy UI that are built by hand share: their texts in the sizes of the one table, and small helpers. */
final class LoxyEditorUi {
    private LoxyEditorUi() {}

    static int dp(Context c, float v) {
        return LoxyDesign.dpi(c, v);
    }

    static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Full display size in px, portrait order: {width, height} with width <= height. */
    static int[] screenSize(Context c) {
        int w = 0;
        int h = 0;
        try {
            WindowManager wm = c.getSystemService(WindowManager.class);
            if (wm != null) {
                Rect b = wm.getMaximumWindowMetrics().getBounds();
                w = b.width();
                h = b.height();
            }
        } catch (RuntimeException ignored) {
            // fall back to the display metrics below
        }
        if (w <= 0 || h <= 0) {
            DisplayMetrics m = c.getResources().getDisplayMetrics();
            w = m.widthPixels;
            h = m.heightPixels;
        }
        return new int[] {Math.max(1, Math.min(w, h)), Math.max(1, Math.max(w, h))};
    }

    // ------------------------------------------------------------------- text
    static TextView text(Context c, CharSequence s, float sp, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, weight, false));
        t.setTextColor(color);
        return t;
    }

    /** Group header above a card (LTD 12 sp / 600, secondary colour). */
    static TextView header(Context c, CharSequence s) {
        TextView t = text(c, s, LoxyDesign.TYPE_GROUP_HEADER, LoxyDesign.WEIGHT_TITLE,
                LoxyDesign.textSecondary(c));
        int h = dp(c, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        t.setPadding(h, dp(c, LoxyDesign.GROUP_GAP), h, dp(c, LoxyDesign.GROUP_HEADER_GAP));
        return t;
    }

    /** Short explanatory line inside the page margins. */
    static TextView body(Context c, CharSequence s) {
        TextView t = text(c, s, LoxyDesign.TYPE_ROW_SUMMARY, LoxyDesign.WEIGHT_BODY,
                LoxyDesign.textSecondary(c));
        int h = dp(c, LoxyDesign.PAGE_MARGIN + LoxyDesign.CARD_PADDING);
        t.setPadding(h, dp(c, 6), h, dp(c, 6));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        return t;
    }

    static void setEnabled(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : 0.38f);
    }

    /** Draws {@code d} centred in {@code box}, scaled to fit (aspect kept). */
    static void drawFit(Canvas c, Drawable d, RectF box) {
        int iw = d.getIntrinsicWidth();
        int ih = d.getIntrinsicHeight();
        float w = box.width();
        float h = box.height();
        if (iw > 0 && ih > 0) {
            float s = Math.min(box.width() / iw, box.height() / ih);
            w = iw * s;
            h = ih * s;
        }
        int l = Math.round(box.centerX() - w / 2f);
        int t = Math.round(box.centerY() - h / 2f);
        d.setBounds(l, t, l + Math.round(w), t + Math.round(h));
        d.draw(c);
    }
}
