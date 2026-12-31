/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.loxy.common.LoxyColors;
import com.loxy.common.LoxySpringValue;
import com.loxy.parca.ParcaAramaAlani;
import com.loxy.parca.ParcaSatir;
import com.loxy.parca.ParcaYay;
import com.loxy.parca.ParcaYazi;

import java.util.List;

/**
 * The card of the home screen's search (item 403.7): one piece of the system's glass with the search field at the top
 * and the results under it. It is as tall as what it holds and goes to a new height on a spring, so results do not jump
 * in. It knows nothing of apps and settings: {@link LoxySearchSheet} fills it.
 */
public class LoxySearchCard extends ViewGroup {

    /** Everything around the content, dp. */
    private static final float PAD = 10f;
    private static final float FIELD = 50f;
    private static final float CORNER = 35f;
    private static final float HEADING_SIDE = 16f;

    private final float mD;
    private final ParcaAramaAlani mField;
    private final ScrollView mScroll;
    private final LinearLayout mResults;
    private final LoxySpringValue mHeight;
    private boolean mGlass;
    @Nullable private Runnable mMoved;
    private float mWanted = -1f;

    public LoxySearchCard(Context context) {
        super(context);
        mD = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        mField = new ParcaAramaAlani(context).boy(FIELD);
        mField.setLiquidGlass(false); // it lies on glass
        addView(mField);
        mResults = new LinearLayout(context);
        mResults.setOrientation(LinearLayout.VERTICAL);
        mResults.setPadding(0, 0, 0, Math.round((PAD - 4f) * mD));
        mScroll = new ScrollView(context);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.addView(mResults, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(mScroll);
        mHeight = new LoxySpringValue(0f, ParcaYay.uygun(context, ParcaYay.APPLE_SMOOTH), (v, velocity, settled) -> {
            invalidateOutline();
            invalidate();
            if (mMoved != null) mMoved.run();
        });
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), Math.max(1, shownHeight()), CORNER * mD);
            }
        });
        setClipToOutline(true);
        mGlass = LoxySystemGlass.placeOn(this, "alt_sayfa") && LoxySystemGlass.setPlace(this, "alt_sayfa");
        if (!mGlass) LoxySystemGlass.setEdge(this, true);
    }

    public ParcaAramaAlani field() {
        return mField;
    }

    /** Runs with every step of the card's height. */
    public void onHeight(Runnable moved) {
        mMoved = moved;
    }

    /** Whether there is more in the results than fits, so that a finger on them scrolls. */
    public boolean scrolls() {
        return mScroll.canScrollVertically(1) || mScroll.canScrollVertically(-1);
    }

    /** For still pictures: the glass is drawn by whoever makes the picture. */
    public void drawnOnGlass() {
        mGlass = true;
    }

    /** The height that is seen now; the view itself is as tall as the room it has. */
    public int shownHeight() {
        return Math.min(getHeight(), Math.round(mHeight.value()));
    }

    // ------------------------------------------------------------------ content

    public void clear() {
        mResults.removeAllViews();
        mScroll.scrollTo(0, 0);
    }

    public TextView heading(CharSequence text) {
        TextView t = ParcaYazi.uygula(new TextView(getContext()), ParcaYazi.Stil.DIPNOT_KALIN);
        t.setText(text);
        t.setTextColor(LoxyColors.ramp(dark()).labelSecondary);
        t.setGravity(Gravity.START);
        int side = Math.round(HEADING_SIDE * mD);
        t.setPadding(side, Math.round(16 * mD), side, Math.round(6 * mD));
        t.setAccessibilityHeading(true);
        mResults.addView(t);
        return t;
    }

    /** A row on the glass, in the measures of every page that is glass. */
    public ParcaSatir row() {
        ParcaSatir r = new ParcaSatir(getContext()).ferah(true).camda(true);
        mResults.addView(r, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return r;
    }

    /** App icons, {@code columns} in a row, each cell {@code height} px tall. */
    public void grid(List<View> cells, int columns, int height) {
        LinearLayout line = null;
        for (int i = 0; i < Math.ceil(cells.size() / (float) columns) * columns; i++) {
            if (i % columns == 0) {
                line = new LinearLayout(getContext());
                mResults.addView(line, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, height));
            }
            // the last line keeps the columns of the others
            line.addView(i < cells.size() ? cells.get(i) : new View(getContext()),
                    new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        }
    }

    public void remove(@Nullable View v) {
        if (v != null) mResults.removeView(v);
    }

    // ------------------------------------------------------------------ measures

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = MeasureSpec.getSize(heightSpec);
        // the field brings 4 dp of its own around the capsule
        int side = Math.round((PAD - 4f) * mD);
        mField.measure(MeasureSpec.makeMeasureSpec(w - 2 * side, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int top = side + mField.getMeasuredHeight();
        mScroll.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, h - top), MeasureSpec.AT_MOST));
        float wanted = top + mScroll.getMeasuredHeight();
        if (wanted != mWanted) {
            boolean first = mWanted < 0f || !isLaidOut();
            mWanted = wanted;
            if (first) mHeight.snapTo(wanted);
            else mHeight.animateTo(wanted);
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int side = Math.round((PAD - 4f) * mD);
        mField.layout(side, side, side + mField.getMeasuredWidth(), side + mField.getMeasuredHeight());
        int top = side + mField.getMeasuredHeight();
        mScroll.layout(0, top, r - l, top + mScroll.getMeasuredHeight());
    }

    // ------------------------------------------------------------------ drawing

    private boolean dark() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!mGlass) canvas.drawColor(LoxyColors.ramp(dark()).raised);
    }
}
