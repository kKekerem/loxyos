/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;

import com.android.internal.loxy.LoxyButton;

/**
 * The system button for a layout whose button leads on: the accent as its body, or red when its words say that something
 * goes for good (item 417.4.6). Any other button of a layout is a plain {@link LoxyButton}.
 */
public final class LoxyLeadButton extends LoxyButton {

    public LoxyLeadButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        look(getText());
    }

    @Override
    protected void onTextChanged(CharSequence text, int start, int before, int after) {
        super.onTextChanged(text, start, before, after);
        look(text);
    }

    private void look(CharSequence words) {
        setKind(destroys(getContext(), words) ? KIND_DESTRUCTIVE : KIND_PRIMARY);
    }
}
