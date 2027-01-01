/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ImageButton;

import com.android.internal.loxy.LoxyButton;

/** The system's round button for a layout: 44 dp, with a symbol that does something (close, back). */
public final class LoxyRoundButton extends ImageButton {

    public LoxyRoundButton(Context context, AttributeSet attrs) {
        super(context, attrs);
        LoxyButton.round(this);
    }
}
