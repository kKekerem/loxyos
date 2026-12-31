/*
 * Copyright (C) 2026 Loxy OS
 *
 * Licensed under the Apache License, Version 2.0
 */
// WSL-YER: loxy_is/LatinIME/java/src/com/android/inputmethod/latin/suggestions/LoxyClipChip.java
package com.android.inputmethod.latin.suggestions;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import com.loxy.common.LoxySpringValue;
import com.loxy.parca.ParcaDugme;
import com.loxy.parca.ParcaSembol;

/** What has just been copied, as a button in the middle of the strip (item 403, detail 79). */
public final class LoxyClipChip extends FrameLayout {
    private static final float[] IN = {520f, 0.72f};
    private static final float[] OUT = {900f, 1f};

    private final ParcaDugme mButton;
    private final LoxySpringValue mThere;
    private boolean mOffered;

    public LoxyClipChip(final Context context) {
        super(context);
        setClipChildren(false);
        mButton = new ParcaDugme(context).tur(ParcaDugme.Tur.IKINCIL).boy(ParcaDugme.Boy.KUCUK)
                .sembol(ParcaSembol.YAPISTIR).camda(true);
        mButton.setLiquidGlass(false);
        addView(mButton, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        mThere = new LoxySpringValue(0f, IN, (value, speed, settled) -> {
            final float scale = 0.86f + 0.14f * value;
            mButton.setScaleX(scale);
            mButton.setScaleY(scale);
            mButton.setAlpha(Math.max(0f, Math.min(1f, value)));
            if (settled && !mOffered) setVisibility(GONE);
        });
        setVisibility(GONE);
    }

    public void offer(final String text, final String says, final boolean dark,
            final View.OnClickListener paste) {
        mButton.koyu(dark).yazi(text).aciklama(says);
        mButton.setOnClickListener(paste);
        if (mOffered) return;
        mOffered = true;
        setVisibility(VISIBLE);
        mThere.setSpring(IN);
        mThere.animateTo(1f);
    }

    public void drop() {
        if (!mOffered) return;
        mOffered = false;
        mButton.setOnClickListener(null);
        mButton.setClickable(false);
        mThere.setSpring(OUT);
        mThere.animateTo(0f);
    }

    public boolean offered() {
        return mOffered;
    }
}
