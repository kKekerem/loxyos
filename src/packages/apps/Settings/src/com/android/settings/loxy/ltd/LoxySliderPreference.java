/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy.ltd;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.settingslib.widget.SliderPreference;
import com.google.android.material.slider.Slider;
import com.loxy.common.LoxyCam;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;

/**
 * SettingsLib's {@link SliderPreference} (the stock Material 3 {@link Slider}) in the user's slider look
 * (loxy_slider_style, {@link LoxySliderLook}).
 * Layout, persistence and accessibility stay SettingsLib's; the value stands at the end of the title line with its unit
 * ({@link LoxyUnits}) and follows the finger (item 337.2).
 */
public class LoxySliderPreference extends SliderPreference {
    private static final float[] RUN = {520f, 1f};

    private TextView mNumber;
    private OnMove mOnMove;
    private boolean mInitializing;

    /** Told of every value the finger passes, before anything is stored. */
    public interface OnMove {
        void moved(String key, int value);
    }

    public void setOnMove(@Nullable OnMove onMove) {
        mOnMove = onMove;
    }

    /** The thumb on its way to the value of another setting ({@link #follow}). */
    private final LoxySpringValue mRun = new LoxySpringValue(0f, RUN, (v, vel, done) -> showRunning(v, done));
    private boolean mOnRun;

    public LoxySliderPreference(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setExtraChangeListener((slider, value, fromUser) -> {
            if (mNumber != null) mNumber.setText(LoxyUnits.of(getKey(), value));
            // the glass on the screen changes with the finger; the setting is stored when it lets go
            if (!fromUser) return;
            if (LoxyCam.isKey(getKey())) {
                String now = LoxyCam.fromSlider(getKey(), Math.round(value));
                // the system's glass and the pictures read the file each with a class of their own
                com.android.internal.loxy.LoxyCam.trial(getKey(), now);
                LoxyCam.trial(getKey(), now);
            }
            if (mOnMove != null) mOnMove.moved(getKey(), Math.round(value));
        });
        setLabelFormater(v -> LoxyUnits.of(getKey(), v));
        limits();
    }

    /** A value of the glass file goes as far as the file says (item 421). */
    private void limits() {
        LoxyCam.Range r = LoxyCam.isKey(getKey()) ? LoxyCam.range(getKey()) : null;
        if (r == null) return;
        setMin(Math.min(0, getMin()));
        setMax(Math.round(r.max * r.scale));
        setMin(Math.round(r.min * r.scale));
        setSliderIncrement(1);
    }

    public LoxySliderPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LoxySliderPreference(@NonNull Context context) {
        this(context, null);
    }

    /**
     * Loads the stored value without writing it back (SliderPreference would persist the
     * default on first bind, which would wake every Settings.Secure observer and stage a
     * change in "Uygula" mode), and snaps values written elsewhere onto the step grid so the
     * Material Slider never sees an off-grid value.
     */
    @Override
    protected void onSetInitialValue(@Nullable Object defaultValue) {
        mInitializing = true;
        try {
            super.onSetInitialValue(defaultValue);
            int snapped = Math.round(onGrid(getValue()));
            if (snapped != getValue()) setValue(snapped);
        } finally {
            mInitializing = false;
        }
    }

    private float onGrid(float v) {
        int step = Math.max(1, getSliderIncrement());
        float snapped = getMin() + Math.round((v - getMin()) / step) * (float) step;
        return Math.max(getMin(), Math.min(getMax(), snapped));
    }

    @Override
    protected boolean persistInt(int value) {
        return !mInitializing && super.persistInt(value);
    }

    /**
     * Stands for the setting {@code key} from now on: one row for a group of like settings. With {@code run} the thumb goes
     * to the new value on a spring.
     */
    public void follow(@NonNull String key, boolean run) {
        if (key.equals(getKey())) return;
        float from = mOnRun ? mRun.value() : getValue();
        mInitializing = true;
        try {
            setKey(key);
            limits();
            setValue(Math.round(onGrid(getPersistedInt(getMin()))));
        } finally {
            mInitializing = false;
        }
        Slider slider = getSlider();
        if (run && slider != null && slider.isAttachedToWindow() && from != getValue()) {
            mOnRun = false;
            mRun.snapTo(from);
            mOnRun = true;
            mRun.animateTo(getValue());
        } else {
            mOnRun = false;
            mRun.stop();
        }
    }

    private void showRunning(float v, boolean done) {
        if (!mOnRun) return;
        if (done) mOnRun = false;
        Slider slider = getSlider();
        if (slider != null) slider.setValue(done ? getValue() : onGrid(v));
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        Slider slider = getSlider();
        if (slider == null) return;
        if (mOnRun) slider.setValue(onGrid(mRun.value()));
        LoxySliderLook.bind(slider);
        mNumber = number(holder);
        if (mNumber != null) {
            fit(mNumber);
            mNumber.setText(LoxyUnits.of(getKey(), slider.getValue()));
            mNumber.setEnabled(isEnabled());
        }
    }

    @Override
    public void onDetached() {
        mRun.stop();
        mOnRun = false;
        super.onDetached();
    }

    /** As wide as the longest value: a value that changes under the finger must not lay the list out again. */
    private void fit(TextView v) {
        int step = Math.max(1, getSliderIncrement());
        float w = 0f;
        for (float at : new float[] {getMin(), getMin() + step, onGrid((getMin() + getMax()) / 2f + step), getMax() - step,
                getMax()}) {
            w = Math.max(w, v.getPaint().measureText(LoxyUnits.of(getKey(), at)));
        }
        int width = (int) Math.ceil(w) + v.getPaddingStart() + v.getPaddingEnd();
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p.width == width) return;
        p.width = width;
        v.setLayoutParams(p);
    }

    /** The value at the end of the title's line, made once for each row; null in a layout without that room. */
    @Nullable
    private TextView number(PreferenceViewHolder holder) {
        View title = holder.findViewById(android.R.id.title);
        View made = holder.itemView.findViewById(R.id.loxy_slider_value);
        if (made instanceof TextView) return (TextView) made;
        if (!(title instanceof TextView) || !(title.getParent() instanceof RelativeLayout)) return null;
        Context c = holder.itemView.getContext();
        TextView v = new TextView(c);
        v.setId(R.id.loxy_slider_value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, ((TextView) title).getTextSize());
        v.setTypeface(((TextView) title).getTypeface());
        v.setFontFeatureSettings("tnum");
        v.setTextColor(LoxyDesign.textSecondary(c));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setPaddingRelative(LoxyDesign.dpi(c, 12), 0, 0, 0);
        v.setGravity(Gravity.END);
        RelativeLayout.LayoutParams at = new RelativeLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        at.addRule(RelativeLayout.ALIGN_PARENT_END);
        at.addRule(RelativeLayout.ALIGN_BASELINE, android.R.id.title);
        ((RelativeLayout) title.getParent()).addView(v, at);
        RelativeLayout.LayoutParams t = (RelativeLayout.LayoutParams) title.getLayoutParams();
        t.addRule(RelativeLayout.START_OF, R.id.loxy_slider_value);
        t.addRule(RelativeLayout.ALIGN_PARENT_START);
        title.setLayoutParams(t);
        return v;
    }
}
