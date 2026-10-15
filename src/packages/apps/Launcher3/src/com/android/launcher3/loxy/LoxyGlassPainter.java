/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import androidx.annotation.NonNull;

import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySquircle;

/**
 * Draws a Loxy surface (dock capsule, folder sheet): a G2 superellipse filled with the tinted
 * material colour and, for GLASS, a one pixel specular edge lit from the top. The backdrop blur
 * itself is provided by the caller (cross-window blur drawable) and drawn below this.
 */
public final class LoxyGlassPainter {

    private static final int EDGE_TOP_COLOR = 0x5CFFFFFF;
    private static final int EDGE_BOTTOM_COLOR = 0x12FFFFFF;

    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final Path mEdgePath = new Path();
    private final RectF mLastBounds = new RectF();
    private final RectF mTmp = new RectF();
    private float mLastRadius = -1f;
    private final float mEdgeWidth;

    private LoxyLauncherSettings.Surface mSurface = LoxyLauncherSettings.Surface.OPAQUE;
    private int mTint;

    public LoxyGlassPainter(float density) {
        mEdgeWidth = Math.max(1f, Math.round(density * 0.75f));
        mFillPaint.setStyle(Paint.Style.FILL);
        mEdgePaint.setStyle(Paint.Style.STROKE);
        mEdgePaint.setStrokeWidth(mEdgeWidth);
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
        if (!bounds.equals(mLastBounds) || radius != mLastRadius) {
            mLastBounds.set(bounds);
            mLastRadius = radius;
            mPath.reset();
            LoxySquircle.addRect(mPath, bounds, radius, LoxySquircle.N_CARD);
            mEdgePath.reset();
            mTmp.set(bounds);
            float inset = mEdgeWidth / 2f;
            mTmp.inset(inset, inset);
            LoxySquircle.addRect(mEdgePath, mTmp, Math.max(0f, radius - inset),
                    LoxySquircle.N_CARD);
            mEdgePaint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                    EDGE_TOP_COLOR, EDGE_BOTTOM_COLOR, Shader.TileMode.CLAMP));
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
            mEdgePaint.setAlpha(Math.round(255 * Math.min(1f, alphaMultiplier)));
            canvas.drawPath(mEdgePath, mEdgePaint);
        }
    }
}
