/*
 * Copyright (C) 2026 Loxy OS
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

package com.android.internal.loxy;

import android.animation.ValueAnimator;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Looper;
import android.os.SystemProperties;
import android.util.TypedValue;
import android.widget.TextView;

import com.android.internal.dynamicanimation.animation.FloatValueHolder;
import com.android.internal.dynamicanimation.animation.SpringAnimation;
import com.android.internal.dynamicanimation.animation.SpringForce;

/**
 * The bubble that names a button while it is held down, in every app (item 336.7): Apple's popovers are glass, so it is
 * THE system glass of the "popover" place. It swells out of the button it names and goes back into it, on springs; before
 * it was a filled box that a timed window animation faded.
 *
 * <p>{@code persist.loxy.menu=aosp} brings AOSP's bubble back.
 *
 * @hide
 */
public final class LoxyTip {
    private static final String PLACE = "popover";

    private static final float IN_K = 420f;
    private static final float IN_Z = 0.72f;
    private static final float OUT_K = 900f;
    private static final float SMALL = 0.8f;
    private static final float RADIUS_DP = 18f;

    private final TextView mText;
    private final FloatValueHolder mThere = new FloatValueHolder(0f);
    private final SpringAnimation mMove;
    private boolean mAbove;
    @Nullable private Runnable mGone;

    /** Null when AOSP's own bubble is wanted. */
    @Nullable
    public static LoxyTip create(@NonNull TextView text) {
        if (Looper.myLooper() == null || "aosp".equals(SystemProperties.get("persist.loxy.menu", ""))) return null;
        return new LoxyTip(text);
    }

    private LoxyTip(TextView text) {
        mText = text;
        final Context c = text.getContext();
        final float d = c.getResources().getDisplayMetrics().density;
        if (LoxyMaterial.overWindows() && LoxyMaterial.dress(text, PLACE, RADIUS_DP * d, null, 0)) {
            // the glass is light or dark with the system, whatever the app's own theme is
            final boolean night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            text.setTextColor(night ? Color.WHITE : 0xFF1C1C1E);
        } else {
            text.setLoxyEdge(true);
        }
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, LoxySizes.SECOND);
        text.setTypeface(Typeface.create(text.getTypeface(), 500, false));
        text.setPadding(Math.round(14f * d), Math.round(8f * d), Math.round(14f * d), Math.round(8f * d));
        text.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> pivot());
        mMove = new SpringAnimation(mThere);
        mMove.setSpring(new SpringForce(1f));
        mMove.setMinimumVisibleChange(0.004f);
        mMove.addUpdateListener((a, value, velocity) -> show(value));
        mMove.addEndListener((a, canceled, value, velocity) -> {
            if (!canceled && value < 0.5f) gone();
        });
    }

    /** It comes out of the button: up from it when it stands above, down when below. */
    public void in(boolean above) {
        mAbove = above;
        mGone = null;
        pivot();
        if (!ValueAnimator.areAnimatorsEnabled()) {
            mMove.cancel();
            mThere.setValue(1f);
            show(1f);
            return;
        }
        show(mThere.getValue());
        go(1f, IN_K, IN_Z);
    }

    /** Back into the button; [gone] takes its window away. */
    public void out(@NonNull Runnable gone) {
        mGone = gone;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            gone();
            return;
        }
        go(0f, OUT_K, 1f);
    }

    /** Its window was taken away. */
    public void stop() {
        mGone = null;
        mMove.cancel();
        mThere.setValue(0f);
    }

    private void gone() {
        final Runnable r = mGone;
        mGone = null;
        if (r != null) r.run();
    }

    private void go(float to, float k, float z) {
        mMove.getSpring().setStiffness(k).setDampingRatio(z);
        mMove.animateToFinalPosition(to);
    }

    private void pivot() {
        mText.setPivotX(mText.getWidth() / 2f);
        mText.setPivotY(mAbove ? mText.getHeight() : 0f);
    }

    private void show(float t) {
        final float s = SMALL + (1f - SMALL) * t;
        mText.setScaleX(s);
        mText.setScaleY(s);
        mText.setAlpha(Math.max(0f, Math.min(1f, t / 0.6f)));
    }
}
