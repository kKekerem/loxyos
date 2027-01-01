/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.loxy.LoxyField;

import com.google.android.material.textfield.TextInputLayout;

/**
 * 417.4: a text field with its name inside, as Stüdyo's "Metin alanı": the name stands small above the words in the same
 * capsule, a password has its eye, and what is wrong turns the ring red and is said underneath. Material does the
 * moving of the name; the capsule is the system's own ({@link LoxyField}), so every field of the phone is the same one.
 */
public class LoxyInputLayout extends TextInputLayout {

    public LoxyInputLayout(@NonNull Context context) {
        super(context);
    }

    /** The theme's {@code textInputStyle} dresses it: {@code Widget.Loxy.TextInputLayout} in the windows' theme. */
    public LoxyInputLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public LoxyInputLayout(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public void setError(@Nullable CharSequence error) {
        super.setError(error);
        ring();
    }

    @Override
    public void setErrorEnabled(boolean enabled) {
        super.setErrorEnabled(enabled);
        ring();
    }

    private void ring() {
        // also called while the parent class is still being built: there is no field yet
        if (getEditText() != null) LoxyField.wrong(getEditText(), isErrorEnabled() && !TextUtils.isEmpty(getError()));
    }
}
