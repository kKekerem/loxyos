/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.parca;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import com.loxy.common.LoxyColors;
import com.loxy.common.LoxyEdge;
import com.loxy.common.LoxySquircle;

/**
 * The body of a part with its razor-thin lit edge (user, 23 Dec: "her parçanın kenarına ince bir jilet çizgi ve ışık",
 * Anayasa Madde 76). Every solid body inside a part is drawn here; a part whose whole outline is one object gets the
 * line from the system instead ({@link ParcaCam#serit}).
 */
final class ParcaKenar {
    private static final int KOYU_KART = LoxyColors.CELL_DARK;

    private ParcaKenar() {
    }

    /** A filled body and its line. A see-through fill is lit as what the eye sees: the fill over a card. */
    static void govde(Canvas c, RectF r, float yaricap, Paint p, boolean koyu, float d) {
        LoxySquircle.draw(c, r, yaricap, p);
        cizgi(c, r, yaricap, p.getColor(), koyu, d);
    }

    /** Only the line of a body of colour [renk] (its alpha is how much it covers the card under it). */
    static void cizgi(Canvas c, RectF r, float yaricap, int renk, boolean koyu, float d) {
        int a = renk >>> 24;
        if (a < 6) return;
        int gorunen = a == 255 ? renk : LoxyColors.mix(koyu ? KOYU_KART : 0xFFFFFFFF, renk | 0xFF000000, a / 255f);
        LoxyEdge.row(c, r, yaricap, true, true, gorunen, 1f, d);
    }

    /** The line of a round body. */
    static void daire(Canvas c, float cx, float cy, float r, int renk, boolean koyu, float d) {
        cizgi(c, new RectF(cx - r, cy - r, cx + r, cy + r), r, renk, koyu, d);
    }
}
