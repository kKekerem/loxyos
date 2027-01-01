/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import androidx.annotation.Nullable;

import com.loxy.common.LoxyBirim;
import com.loxy.common.LoxyHaptics;
import com.loxy.common.LoxyHesap;
import com.loxy.parca.ParcaSatir;
import com.loxy.parca.ParcaSembol;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Item 403.32 and 33: what the search works out by itself. "12x8" gives 96 and "5 mil" 8,05 km in the first row, on the
 * phone, without a network. A tap copies it.
 */
public final class LoxySearchAnswer {

    /** How long the tick stands where the copy symbol was. */
    private static final long TICK_MS = 1600;

    /** "96" */
    public final String answer;
    /** "12 × 8" */
    public final String question;
    /** What a tap copies. */
    public final String copy;

    private LoxySearchAnswer(String answer, String question, String copy) {
        this.answer = answer;
        this.question = question;
        this.copy = copy;
    }

    /** The answer to {@code query}, null when it is not a question of that kind. */
    @Nullable
    public static LoxySearchAnswer of(@Nullable CharSequence query) {
        if (query == null || query.length() < 2) return null;
        LoxyBirim.Sonuc unit = LoxyBirim.cevir(query);
        if (unit != null) return new LoxySearchAnswer(unit.yazi(), unit.soru, unit.yazi());
        String sum = LoxyHesap.anla(query);
        if (sum == null || !finished(sum) || onlyDashes(sum) || !LoxyHesap.islemVar(sum)) return null;
        try {
            BigDecimal value = LoxyHesap.hesapla(sum, true);
            if (value == null) return null;
            String plain = LoxyHesap.sayi(value);
            return new LoxySearchAnswer(LoxyHesap.grupla(plain), LoxyHesap.okunur(sum), plain);
        } catch (LoxyHesap.Tanimsiz e) {
            return null;
        }
    }

    /** "12×" is still being typed. */
    private static boolean finished(String sum) {
        char last = sum.charAt(sum.length() - 1);
        return Character.isDigit(last) || last == ')' || last == '%' || last == '!' || last == 'π';
    }

    /** Numbers held together by two or more dashes are a date or a telephone number, not a sum. */
    private static boolean onlyDashes(String sum) {
        int dashes = 0;
        for (int i = 1; i < sum.length(); i++) {
            char c = sum.charAt(i);
            if (c == LoxyHesap.EKSI) dashes++;
            else if (!Character.isDigit(c)) return false;
        }
        return dashes > 1;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LoxySearchAnswer a && answer.equals(a.answer) && question.equals(a.question);
    }

    @Override
    public int hashCode() {
        return Objects.hash(answer, question);
    }

    /** Shows it in {@code row}: the answer as the heading, what was asked under it, the copy symbol at the end. */
    public void show(ParcaSatir row) {
        row.sembol(ParcaSembol.HESAP_MAKINESI).baslik(answer).bas(true).alt(question).secili(false)
                .aksesuarSembol(ParcaSembol.KOPYALA);
        final Runnable back = () -> row.secili(false).aksesuarSembol(ParcaSembol.KOPYALA);
        row.setOnClickListener(v -> {
            ClipboardManager clip = v.getContext().getSystemService(ClipboardManager.class);
            if (clip == null) return;
            clip.setPrimaryClip(ClipData.newPlainText(question, copy));
            LoxyHaptics.toggle(v);
            row.aksesuar(ParcaSatir.Aksesuar.ONAY).secili(true);
            v.removeCallbacks(back);
            v.postDelayed(back, TICK_MS);
        });
    }

    /** A row for the drawer's list of results. */
    static ParcaSatir row(Context context) {
        return new ParcaSatir(context).ferah(true);
    }
}
