/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.RadioButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.loxy.common.LoxyColors;
import com.loxy.common.LoxySpringValue;
import com.loxy.parca.ParcaRenkNoktasi;
import com.loxy.parca.ParcaYay;

import java.util.ArrayList;
import java.util.List;

/**
 * A few colours to choose from, all in sight (417.4): Stüdyo's colour dots in a row, a ring springs open around the one
 * that is chosen. For a handful; a free choice of colour is {@link com.loxy.parca.ParcaRenkPaneli}.
 */
public class LoxyColorDots extends LinearLayout {
    /** dp: a dot, the ring around it, and the place a finger has. */
    private static final float DOT = 36f;
    private static final float RING = 46f;
    private static final float PLACE = 52f;

    private final List<Dot> mDots = new ArrayList<>();
    private int mChosen = -1;
    @Nullable private Runnable mOnChosen;

    public LoxyColorDots(@NonNull Context context) {
        this(context, null);
    }

    public LoxyColorDots(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
    }

    /** [colors] as they are seen in the theme that is on, [names] for the one who listens to the screen. */
    public void setColors(@NonNull int[] colors, @NonNull CharSequence[] names) {
        setColors(colors, names, colors.length);
    }

    /** The same in several rows, [perRow] dots in each. */
    public void setColors(@NonNull int[] colors, @NonNull CharSequence[] names, int perRow) {
        removeAllViews();
        mDots.clear();
        LinearLayout row = null;
        for (int i = 0; i < colors.length; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(getContext());
                row.setGravity(Gravity.CENTER_VERTICAL);
                addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            }
            final int at = i;
            final Dot dot = new Dot(getContext(), colors[i]);
            dot.setContentDescription(names[i]);
            dot.setOnClickListener(v -> {
                if (at == mChosen) return;
                v.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK);
                choose(at, true);
                if (mOnChosen != null) mOnChosen.run();
            });
            row.addView(dot, new LayoutParams(0, Math.round(PLACE * getResources().getDisplayMetrics().density), 1f));
            mDots.add(dot);
        }
        final int kept = mChosen;
        mChosen = -1;
        choose(kept, false);
    }

    /** Called when a finger has chosen another colour. */
    public void setOnChosen(@Nullable Runnable told) {
        mOnChosen = told;
    }

    public void setSelection(int at) {
        choose(at, false);
    }

    public int getSelection() {
        return mChosen;
    }

    private void choose(int at, boolean moving) {
        mChosen = at;
        for (int i = 0; i < mDots.size(); i++) mDots.get(i).chosen(i == at, moving);
    }

    /** Turning the phone keeps what the finger has chosen. */
    @Override
    protected Parcelable onSaveInstanceState() {
        final Bundle kept = new Bundle();
        kept.putParcelable("view", super.onSaveInstanceState());
        kept.putInt("chosen", mChosen);
        return kept;
    }

    @Override
    protected void onRestoreInstanceState(Parcelable state) {
        if (!(state instanceof Bundle)) {
            super.onRestoreInstanceState(state);
            return;
        }
        final Bundle kept = (Bundle) state;
        super.onRestoreInstanceState(kept.getParcelable("view", Parcelable.class));
        choose(kept.getInt("chosen", -1), false);
    }

    private static final class Dot extends View {
        private final Paint mRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ParcaRenkNoktasi mDot;
        private final LoxySpringValue mOpen;
        private final float d;
        private float mShare;

        Dot(Context context, int color) {
            super(context);
            d = getResources().getDisplayMetrics().density;
            mDot = new ParcaRenkNoktasi(context, DOT, color, false);
            final boolean dark = getResources().getConfiguration().isNightModeActive();
            mRing.setStyle(Paint.Style.STROKE);
            mRing.setColor(LoxyColors.ramp(dark).labelPrimary);
            mOpen = new LoxySpringValue(0f, ParcaYay.uygun(context, ParcaYay.SECIM), (v, speed, settled) -> {
                mShare = v;
                invalidate();
            });
            setFocusable(true);
            setClickable(true);
        }

        void chosen(boolean yes, boolean moving) {
            setSelected(yes);
            if (moving) mOpen.animateTo(yes ? 1f : 0f); else mOpen.snapTo(yes ? 1f : 0f);
        }

        @Override
        protected void onDraw(@NonNull Canvas c) {
            final float x = getWidth() / 2f;
            final float y = getHeight() / 2f;
            final float half = DOT * d / 2f;
            mDot.setBounds(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half));
            mDot.draw(c);
            final float seen = Math.max(0f, Math.min(1f, mShare));
            if (seen <= 0.01f) return;
            mRing.setStrokeWidth(2.5f * d * seen);
            // it opens from the dot's edge outwards and may overshoot a little
            c.drawCircle(x, y, half + (RING - DOT) * d / 2f * mShare, mRing);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(RadioButton.class.getName());
            info.setCheckable(true);
            info.setChecked(isSelected());
        }
    }
}
