/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.parca;

import android.app.Activity;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyDesign;

/**
 * A page of settings of an app's own, in the measures of Settings: the name large at the top third's foot, back as a glass
 * disc over what scrolls, and the name small beside it once the large one has gone up. Made and shown in onCreate.
 */
public final class ParcaSayfa {
    private static final float AD_TABANI = 154f;
    private static final float ICERIK = 204f;
    private static final float YAZI = 38f;

    private final Activity mA;
    private final float d;
    public final boolean koyu;
    /** Everything, for a window of ours over the page. */
    public final FrameLayout kok;
    /** The content, one under the other, each as wide as the screen. */
    public final LinearLayout sutun;

    public ParcaSayfa(Activity a, CharSequence ad) {
        mA = a;
        d = a.getResources().getDisplayMetrics().density;
        koyu = LoxyDesign.theme(a) != LoxyDesign.THEME_LIGHT;
        LoxyColors.Ramp ramp = LoxyColors.ramp(koyu);
        int zemin = ramp.groupedBackground;
        kok = new FrameLayout(a);
        kok.setBackgroundColor(zemin);
        ScrollView kaydir = new ScrollView(a);
        kaydir.setClipToPadding(false);
        kaydir.setClipChildren(false);
        kaydir.setVerticalScrollBarEnabled(false);
        sutun = new LinearLayout(a);
        sutun.setOrientation(LinearLayout.VERTICAL);
        sutun.setClipChildren(false);
        sutun.setClipToPadding(false);
        kaydir.addView(sutun, new FrameLayout.LayoutParams(-1, -2));
        kok.addView(kaydir, new FrameLayout.LayoutParams(-1, -1));

        TextView buyuk = new TextView(a);
        buyuk.setText(ad);
        buyuk.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f);
        buyuk.setTypeface(ParcaYazi.yuz(500));
        buyuk.setTextColor(ramp.labelPrimary);
        buyuk.setIncludeFontPadding(false);
        buyuk.setSingleLine(true);
        buyuk.setAutoSizeTextTypeUniformWithConfiguration(22, 36, 1, TypedValue.COMPLEX_UNIT_SP);
        buyuk.setGravity(Gravity.BOTTOM);
        buyuk.setAccessibilityHeading(true);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(46f));
        bp.leftMargin = bp.rightMargin = dp(YAZI);
        // the box ends where the letters' feet do, plus what hangs under the line
        bp.topMargin = dp(AD_TABANI) + Math.round(buyuk.getPaint().getFontMetrics().descent) - bp.height;
        bp.bottomMargin = dp(ICERIK) - bp.topMargin - bp.height;
        sutun.addView(buyuk, bp);

        // what scrolls under the back button and the status bar goes into the ground
        View perde = new View(a);
        perde.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {zemin, LoxyDesign.withAlpha(zemin, 0.92f), LoxyDesign.withAlpha(zemin, 0f)}));
        perde.setAlpha(0f);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-1, dp(120f));
        kok.addView(perde, pp);
        TextView kucuk = ParcaYazi.uygula(new TextView(a), ParcaYazi.Stil.GOVDE_KALIN);
        kucuk.setText(ad);
        kucuk.setTextColor(ramp.labelPrimary);
        kucuk.setSingleLine(true);
        kucuk.setEllipsize(TextUtils.TruncateAt.END);
        kucuk.setGravity(Gravity.CENTER_VERTICAL);
        kucuk.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        kucuk.setAlpha(0f);
        FrameLayout.LayoutParams kp = new FrameLayout.LayoutParams(-1, dp(60f));
        kp.leftMargin = dp(80f);
        kp.rightMargin = dp(24f);
        kok.addView(kucuk, kp);
        ParcaDugme geri = ParcaDugme.geri(a).koyu(koyu);
        geri.setOnClickListener(v -> a.finishAfterTransition());
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(dp(60f), dp(60f));
        gp.leftMargin = dp(8f);
        kok.addView(geri, gp);

        kaydir.setOnScrollChangeListener((v, x, y, ex, ey) -> {
            // follows the finger: the large name is gone as soon as it is level with the button
            float k = Math.max(0f, Math.min(1f, (y - dp(48f)) / (float) dp(36f)));
            buyuk.setAlpha(1f - k);
            kucuk.setAlpha(k);
            perde.setAlpha(Math.max(0f, Math.min(1f, y / (float) dp(48f))));
        });
        kok.setOnApplyWindowInsetsListener((v, ins) -> {
            Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            sutun.setPadding(s.left, 0, s.right, s.bottom + dp(32f));
            pp.height = s.top + dp(84f);
            gp.topMargin = kp.topMargin = s.top + dp(6f);
            gp.leftMargin = s.left + dp(8f);
            perde.setLayoutParams(pp);
            geri.setLayoutParams(gp);
            kucuk.setLayoutParams(kp);
            return WindowInsets.CONSUMED;
        });
    }

    /** Puts the page on the screen, with the bars' symbols in the ink its ground needs. */
    public void goster() {
        mA.getWindow().setDecorFitsSystemWindows(false);
        mA.setContentView(kok);
        WindowInsetsController ic = mA.getWindow().getInsetsController();
        if (!koyu && ic != null) {
            int acik = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ic.setSystemBarsAppearance(acik, acik);
        }
    }

    /** A card of airy rows. */
    public ParcaBolum bolum(String baslik) {
        ParcaBolum b = new ParcaBolum(mA).ferah(true).ayirici(false).koyu(koyu);
        if (baslik != null) b.baslik(baslik);
        sutun.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }

    private int dp(float v) {
        return Math.round(v * d);
    }
}
