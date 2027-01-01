/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;

import com.android.internal.loxy.LoxyButton;
import com.android.internal.loxy.LoxySizes;

import com.google.android.setupcompat.template.IFooterActionButton;
import com.google.android.setupcompat.view.ButtonBarLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * The buttons at the end of every page that leads through something (item 417.4.6): setting a lock, a fingerprint, a
 * card, a code to scan. Android makes the buttons and tells them what to do ({@code FooterBarMixin}); here they get the
 * system button's look ({@link LoxyButton}) and their places:
 * <ul>
 *   <li>one button is as wide as the page;</li>
 *   <li>two stand side by side in equal halves, the one that leads on at the end;</li>
 *   <li>when the words of one don't fit its half, they stand under each other, the one that leads on above.</li>
 * </ul>
 * The one that leads on carries the accent, or red when its words say that something goes for good.
 */
public final class LoxyFlowButtons extends ButtonBarLayout {
    private static final float GAP = 10f;

    private final List<Button> mShown = new ArrayList<>();
    /** What each button was dressed as. */
    private final WeakHashMap<View, Integer> mKind = new WeakHashMap<>();
    private final int mGap;
    private boolean mUnder;

    public LoxyFlowButtons(Context context, AttributeSet attrs) {
        super(context, attrs);
        mGap = Math.round(GAP * getResources().getDisplayMetrics().density);
    }

    private static boolean leadsOn(View v) {
        return v instanceof IFooterActionButton b && b.isPrimaryButtonStyle();
    }

    private void dress(Button b) {
        final int kind = !leadsOn(b) ? LoxyButton.KIND_GLASS
                : LoxyButton.destroys(getContext(), b.getText()) ? LoxyButton.KIND_DESTRUCTIVE : LoxyButton.KIND_PRIMARY;
        final Integer was = mKind.put(b, kind);
        if (was != null && was == kind) return;
        LoxyButton.adopt(b, kind, LoxySizes.BUTTON);
        if (was == null) LoxyButton.press(b);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        mShown.clear();
        for (int i = 0; i < getChildCount(); i++) {
            final View v = getChildAt(i);
            if (!(v instanceof Button b) || v.getVisibility() == GONE) continue;
            dress(b);
            // the one that leads on is the last of them
            if (leadsOn(b) || mShown.isEmpty() || !leadsOn(mShown.get(mShown.size() - 1))) mShown.add(b);
            else mShown.add(mShown.size() - 1, b);
        }
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final int room = Math.max(0, width - getPaddingLeft() - getPaddingRight());
        final int n = mShown.size();
        final int part = n < 2 ? room : (room - (n - 1) * mGap) / n;
        mUnder = false;
        for (Button b : mShown) {
            final float words = b.getPaint().measureText(b.getText().toString());
            if (n > 1 && words + b.getPaddingLeft() + b.getPaddingRight() > part) mUnder = true;
        }
        int height = 0;
        for (Button b : mShown) {
            b.measure(MeasureSpec.makeMeasureSpec(mUnder ? room : part, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            height = mUnder ? height + b.getMeasuredHeight() : Math.max(height, b.getMeasuredHeight());
        }
        if (mUnder) height += (n - 1) * mGap;
        final int all = n == 0 ? 0 : height + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(width, resolveSize(all, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        final boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int y = getPaddingTop();
        int x = getPaddingLeft();
        final int n = mShown.size();
        for (int i = 0; i < n; i++) {
            final Button v = mShown.get(mUnder || rtl ? n - 1 - i : i);
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
            v.setPivotX(v.getMeasuredWidth() / 2f);
            v.setPivotY(v.getMeasuredHeight() / 2f);
            if (mUnder) y += v.getMeasuredHeight() + mGap;
            else x += v.getMeasuredWidth() + mGap;
        }
    }

    /** A button that can't be pressed yet stands back. */
    @Override
    public void childDrawableStateChanged(View child) {
        super.childDrawableStateChanged(child);
        if (mKind.containsKey(child)) child.setAlpha(child.isEnabled() ? 1f : 0.4f);
    }
}
