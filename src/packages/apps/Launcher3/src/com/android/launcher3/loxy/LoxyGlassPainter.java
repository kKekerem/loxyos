/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import androidx.annotation.NonNull;

import com.loxy.common.LoxyEdge;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySquircle;

/**
 * Draws a Loxy surface (dock capsule, folder sheet): a G2 superellipse filled with the tinted
 * material colour and, for GLASS, the hairline every part of the system has ({@link LoxyEdge}).
 * The backdrop blur itself is provided by the caller (cross-window blur drawable) and drawn below
 * this.
 */
public final class LoxyGlassPainter {

    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final Path mEdgePath = new Path();
    private final RectF mLastBounds = new RectF();
    private final RectF mTmp = new RectF();
    private float mLastRadius = -1f;
    private float mLastInset = -1f;
    private final float mUnit;

    private LoxyLauncherSettings.Surface mSurface = LoxyLauncherSettings.Surface.OPAQUE;
    private int mTint;

    public LoxyGlassPainter(float density) {
        mUnit = density;
        mFillPaint.setStyle(Paint.Style.FILL);
    }

    /** Updates the material and the base tint (alpha of the tint is replaced). */
    public void setSurface(@NonNull LoxyLauncherSettings.Surface surface, int tint) {
        mSurface = surface;
        mTint = tint;
    }

    /** True if something is drawn for the current material. */
    public boolean isVisible() {
        return !mSurface.isOpaque()
                && (mSurface.fillAlpha > 0 || mSurface.material == LoxyMaterial.GLASS);
    }

    /** Builds (and caches) the superellipse path for the bounds. */
    @NonNull
    public Path getPath(@NonNull RectF bounds, float radius) {
        // the line's width is a setting: it can change while the surface stays
        final float inset = LoxyEdge.inset(mUnit);
        if (!bounds.equals(mLastBounds) || radius != mLastRadius || inset != mLastInset) {
            mLastBounds.set(bounds);
            mLastRadius = radius;
            mLastInset = inset;
            mPath.reset();
            LoxySquircle.addRect(mPath, bounds, radius, LoxySquircle.N_CARD);
            mEdgePath.reset();
            mTmp.set(bounds);
            mTmp.inset(inset, inset);
            LoxySquircle.addRect(mEdgePath, mTmp, Math.max(0f, radius - inset),
                    LoxySquircle.N_CARD);
        }
        return mPath;
    }

    /**
     * Draws the surface.
     *
     * @param alphaMultiplier 0..1 multiplier applied on top of the material alpha.
     */
    public void draw(@NonNull Canvas canvas, @NonNull RectF bounds, float radius,
            float alphaMultiplier) {
        if (!isVisible() || bounds.isEmpty() || alphaMultiplier <= 0f) {
            return;
        }
        Path path = getPath(bounds, radius);
        int fillAlpha = Math.round(mSurface.fillAlpha * Math.min(1f, alphaMultiplier));
        if (fillAlpha > 0) {
            mFillPaint.setColor((mTint & 0x00FFFFFF) | (fillAlpha << 24));
            canvas.drawPath(path, mFillPaint);
        }
        if (mSurface.material == LoxyMaterial.GLASS) {
            LoxyEdge.draw(canvas, mEdgePath, bounds, radius, mTint | 0xFF000000,
                    Math.min(1f, alphaMultiplier), mUnit);
        }
    }
}
