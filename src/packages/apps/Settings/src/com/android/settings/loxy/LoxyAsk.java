/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.android.settings.R;
import com.loxy.common.LoxyDesign;
import com.loxy.parca.ParcaMetinAlani;
import com.loxy.parca.ParcaSegment;

/**
 * Asks for a short text in the system's alert: one field, when needed a choice of a few words under it. The question stays
 * open, and says why, while the field is empty.
 */
public final class LoxyAsk {
    /** The text without spaces around it and the place of the chosen word (0 without a choice). */
    public interface Answer {
        void given(String text, int choice);
    }

    private final Context mContext;
    private final AlertDialog.Builder mAlert;
    private final LinearLayout mBody;
    private final ParcaMetinAlani mField;
    private ParcaSegment mChoice;
    private String mEmpty = "";

    public LoxyAsk(Context c, CharSequence title) {
        mContext = c;
        mAlert = new AlertDialog.Builder(c).setTitle(title);
        mBody = new LinearLayout(c);
        mBody.setOrientation(LinearLayout.VERTICAL);
        int side = LoxyDesign.dpi(c, 20);
        mBody.setPadding(side, LoxyDesign.dpi(c, 8), side, LoxyDesign.dpi(c, 8));
        mField = new ParcaMetinAlani(c).koyu(dark());
        mBody.addView(mField, new LinearLayout.LayoutParams(-1, -2));
    }

    private boolean dark() {
        return LoxyDesign.theme(mContext) != LoxyDesign.THEME_LIGHT;
    }

    /** What is asked for, what is there now, how long it may be and what to say while it is empty. */
    public LoxyAsk text(String label, String now, int most, String empty) {
        mEmpty = empty;
        mField.etiket(label);
        EditText e = mField.alan();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setFilters(new InputFilter[] {new InputFilter.LengthFilter(most)});
        if (now != null) mField.metin(now);
        return this;
    }

    public LoxyAsk choice(int chosen, String... words) {
        mChoice = new ParcaSegment(mContext);
        mChoice.setKoyu(dark());
        mChoice.setOgeler(words);
        mChoice.setSecili(chosen);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = LoxyDesign.dpi(mContext, 16);
        mBody.addView(mChoice, lp);
        return this;
    }

    /** A third button that removes what is being changed. */
    public LoxyAsk remove(Runnable r) {
        mAlert.setNeutralButton(R.string.loxy_gl_delete, (d, w) -> r.run());
        return this;
    }

    public void show(CharSequence yes, Answer answer) {
        AlertDialog d = mAlert.setView(mBody).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(yes, null).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = mField.metin().trim();
            if (text.isEmpty()) {
                mField.hata(mEmpty);
                return;
            }
            d.dismiss();
            answer.given(text, mChoice == null ? 0 : mChoice.getSecili());
        }));
        mField.alan().requestFocus();
        d.show();
    }
}
