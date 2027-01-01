/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.dragndrop.DragLayer;
import com.android.launcher3.model.data.ItemInfo;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;
import com.loxy.common.LoxySprings;
import com.loxy.common.LoxySquircle;

/**
 * Widget-like resize frame for an app icon on a home screen page (user, 11 Nov: "aynı widget gibi
 * noktalarla genişletelim"). Four dot handles on the frame's edges; dragging one snaps the frame to
 * whole cells (up to {@link LoxyWideIcons#MAX_SPAN_X} x {@link LoxyWideIcons#MAX_SPAN_Y}, only over
 * empty cells), letting go applies the size. A tap outside closes it. The frame follows the snapped
 * size on springs.
 */
public final class LoxyIconResizeFrame extends AbstractFloatingView {
    private static final float DOT_RADIUS_DP = 7f;
    private static final float TOUCH_SLOP_DP = 36f;
    private static final float STROKE_DP = 2f;
    private static final float CORNER_DP = 22f;

    private static final int NONE = -1;
    private static final int LEFT = 0;
    private static final int TOP = 1;
    private static final int RIGHT = 2;
    private static final int BOTTOM = 3;

    private final Launcher mLauncher;
    private final BubbleTextView mIcon;
    private final CellLayout mLayout;
    private final ItemInfo mInfo;
    private final Paint mFrame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect mTmp = new Rect();
    private final RectF mShown = new RectF();
    private final RectF mDrawn = new RectF();
    private final LoxySpringValue[] mEdges = new LoxySpringValue[4];
    private final float mDensity;

    private int mCellX;
    private int mCellY;
    private int mSpanX;
    private int mSpanY;
    private int mHandle = NONE;

    private LoxyIconResizeFrame(Launcher launcher, BubbleTextView icon, CellLayout layout) {
        super(launcher, null);
        mLauncher = launcher;
        mIcon = icon;
        mLayout = layout;
        mInfo = (ItemInfo) icon.getTag();
        mDensity = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        int accent = LoxyDesign.accent(launcher);
        mFrame.setStyle(Paint.Style.STROKE);
        mFrame.setStrokeWidth(STROKE_DP * mDensity);
        mFrame.setColor(accent);
        mDot.setColor(0xFFFFFFFF);
        mDotRim.setStyle(Paint.Style.STROKE);
        mDotRim.setStrokeWidth(2f * mDensity);
        mDotRim.setColor(accent);
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) icon.getLayoutParams();
        mCellX = lp.getCellX();
        mCellY = lp.getCellY();
        mSpanX = Math.max(1, lp.cellHSpan);
        mSpanY = Math.max(1, lp.cellVSpan);
        targetRect(mShown);
        float[] start = {mShown.left, mShown.top, mShown.right, mShown.bottom};
        for (int i = 0; i < 4; i++) {
            final int edge = i;
            mEdges[i] = new LoxySpringValue(start[i], LoxySprings.BOUNCY, (v, vel, done) -> {
                setEdge(edge, v);
                invalidate();
            });
        }
    }

    /** Opens the frame around {@code icon} if it sits in a home screen page's grid. */
    static void show(Launcher launcher, BubbleTextView icon) {
        ViewParent container = icon.getParent();
        if (!(icon.getLayoutParams() instanceof CellLayoutLayoutParams)
                || container == null || !(container.getParent() instanceof CellLayout layout)
                || !(icon.getTag() instanceof ItemInfo)) {
            return;
        }
        LoxyIconResizeFrame frame = new LoxyIconResizeFrame(launcher, icon, layout);
        DragLayer dl = launcher.getDragLayer();
        dl.addView(frame, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        frame.mIsOpen = true;
        LoxyWideIcons.pop(frame);
    }

    // ------------------------------------------------------------------ geometry
    /** The current cells in drag layer coordinates. */
    private void targetRect(RectF out) {
        mLayout.cellToRect(mCellX, mCellY, mSpanX, mSpanY, mTmp);
        float[] pts = {mTmp.left, mTmp.top, mTmp.right, mTmp.bottom};
        // Cell coordinates are in the layout; map both corners into the drag layer.
        float[] a = {pts[0], pts[1]};
        float[] b = {pts[2], pts[3]};
        mapToDragLayer(a);
        mapToDragLayer(b);
        out.set(a[0], a[1], b[0], b[1]);
    }

    private void mapToDragLayer(float[] xy) {
        int[] tmp = {Math.round(xy[0]), Math.round(xy[1])};
        mLauncher.getDragLayer().getDescendantCoordRelativeToSelf(mLayout, tmp);
        xy[0] = tmp[0];
        xy[1] = tmp[1];
    }

    private void setEdge(int edge, float v) {
        switch (edge) {
            case LEFT -> mShown.left = v;
            case TOP -> mShown.top = v;
            case RIGHT -> mShown.right = v;
            default -> mShown.bottom = v;
        }
    }

    private void animateToCells() {
        RectF t = new RectF();
        targetRect(t);
        mEdges[LEFT].animateTo(t.left);
        mEdges[TOP].animateTo(t.top);
        mEdges[RIGHT].animateTo(t.right);
        mEdges[BOTTOM].animateTo(t.bottom);
    }

    /** Distance between two neighbouring cells (cell plus border space). */
    private float pitchX() {
        Rect a = new Rect();
        Rect b = new Rect();
        mLayout.cellToRect(0, 0, 1, 1, a);
        mLayout.cellToRect(1, 0, 1, 1, b);
        return Math.max(1, b.left - a.left);
    }

    private float pitchY() {
        Rect a = new Rect();
        Rect b = new Rect();
        mLayout.cellToRect(0, 0, 1, 1, a);
        mLayout.cellToRect(0, 1, 1, 1, b);
        return Math.max(1, b.top - a.top);
    }

    // ------------------------------------------------------------------ drawing
    @Override
    protected void onDraw(Canvas canvas) {
        float inset = STROKE_DP * mDensity / 2f;
        mDrawn.set(mShown.left + inset, mShown.top + inset, mShown.right - inset,
                mShown.bottom - inset);
        canvas.drawPath(LoxySquircle.rect(mDrawn, Math.max(CORNER_DP * mDensity,
                0.42f * Math.min(mDrawn.width(), mDrawn.height())), LoxySquircle.N_CARD), // item 269
                mFrame);
        float r = DOT_RADIUS_DP * mDensity;
        float cx = mDrawn.centerX();
        float cy = mDrawn.centerY();
        drawDot(canvas, mDrawn.left, cy, r);
        drawDot(canvas, mDrawn.right, cy, r);
        drawDot(canvas, cx, mDrawn.top, r);
        drawDot(canvas, cx, mDrawn.bottom, r);
    }

    private void drawDot(Canvas c, float x, float y, float r) {
        c.drawCircle(x, y, r, mDot);
        c.drawCircle(x, y, r, mDotRim);
    }

    // ------------------------------------------------------------------ touch
    private int handleAt(float x, float y) {
        // User, 11 Nov: only the thin line around the dots took the touch. Now the whole edge
        // is a handle, a wide band on both sides of it; the nearest edge wins.
        float band = TOUCH_SLOP_DP * mDensity;
        boolean inY = y > mShown.top - band && y < mShown.bottom + band;
        boolean inX = x > mShown.left - band && x < mShown.right + band;
        float dl = inY ? Math.abs(x - mShown.left) : Float.MAX_VALUE;
        float dr = inY ? Math.abs(x - mShown.right) : Float.MAX_VALUE;
        float dt = inX ? Math.abs(y - mShown.top) : Float.MAX_VALUE;
        float db = inX ? Math.abs(y - mShown.bottom) : Float.MAX_VALUE;
        float min = Math.min(Math.min(dl, dr), Math.min(dt, db));
        if (min >= band) return NONE;
        if (min == dl) return LEFT;
        if (min == dr) return RIGHT;
        if (min == dt) return TOP;
        return BOTTOM;
    }

    @Override
    public boolean onControllerInterceptTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            int[] xy = {Math.round(ev.getX()), Math.round(ev.getY())};
            mHandle = handleAt(xy[0], xy[1]);
            if (mHandle != NONE) return true;
            if (!mShown.contains(xy[0], xy[1])) {
                close(true);
                return false;
            }
        }
        return mHandle != NONE;
    }

    @Override
    public boolean onControllerTouchEvent(MotionEvent ev) {
        return handleTouch(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        return handleTouch(ev);
    }

    private boolean handleTouch(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mHandle = handleAt(ev.getX(), ev.getY());
                return mHandle != NONE;
            case MotionEvent.ACTION_MOVE:
                if (mHandle != NONE) dragTo(ev.getX(), ev.getY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mHandle != NONE) {
                    mHandle = NONE;
                    commit();
                }
                return true;
            default:
                return true;
        }
    }

    /** Snaps the dragged edge to the nearest cell boundary the grid allows. */
    private void dragTo(float x, float y) {
        RectF cells = new RectF();
        targetRect(cells);
        int cx = mCellX;
        int cy = mCellY;
        int sx = mSpanX;
        int sy = mSpanY;
        switch (mHandle) {
            case RIGHT -> sx = mSpanX + Math.round((x - cells.right) / pitchX());
            case LEFT -> {
                int d = Math.round((cells.left - x) / pitchX());
                cx = mCellX - d;
                sx = mSpanX + d;
            }
            case BOTTOM -> sy = mSpanY + Math.round((y - cells.bottom) / pitchY());
            default -> {
                int d = Math.round((cells.top - y) / pitchY());
                cy = mCellY - d;
                sy = mSpanY + d;
            }
        }
        sx = Math.max(1, Math.min(LoxyWideIcons.MAX_SPAN_X, sx));
        sy = Math.max(1, Math.min(LoxyWideIcons.MAX_SPAN_Y, sy));
        if (mHandle == LEFT) cx = mCellX + mSpanX - sx;
        if (mHandle == TOP) cy = mCellY + mSpanY - sy;
        if (cx < 0 || cy < 0 || cx + sx > mLayout.getCountX() || cy + sy > mLayout.getCountY()) {
            return;
        }
        if (cx == mCellX && cy == mCellY && sx == mSpanX && sy == mSpanY) {
            // Rubber band: the frame leans towards the finger a little within its cell.
            return;
        }
        mLayout.markCellsAsUnoccupiedForView(mIcon);
        boolean free = mLayout.isRegionVacant(cx, cy, sx, sy);
        mLayout.markCellsAsOccupiedForView(mIcon);
        if (!free) return;
        mCellX = cx;
        mCellY = cy;
        mSpanX = sx;
        mSpanY = sy;
        performHapticFeedback(android.view.HapticFeedbackConstants.SEGMENT_TICK);
        animateToCells();
    }

    /** Writes the new cells and size to the item and the database and re-lays the icon out. */
    private void commit() {
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) mIcon.getLayoutParams();
        if (lp.getCellX() == mCellX && lp.getCellY() == mCellY && lp.cellHSpan == mSpanX
                && lp.cellVSpan == mSpanY) {
            return;
        }
        mLayout.markCellsAsUnoccupiedForView(mIcon);
        mInfo.spanX = mSpanX;
        mInfo.spanY = mSpanY;
        lp.setCellX(mCellX);
        lp.setTmpCellX(mCellX);
        lp.setCellY(mCellY);
        lp.setTmpCellY(mCellY);
        lp.cellHSpan = mSpanX;
        lp.cellVSpan = mSpanY;
        mLayout.markCellsAsOccupiedForView(mIcon);
        mLauncher.getModelWriter().modifyItemInDatabase(mInfo, mInfo.container, mInfo.screenId,
                mCellX, mCellY, mSpanX, mSpanY);
        LoxyWideIcons.refresh(mIcon);
        mIcon.requestLayout();
        LoxyWideIcons.pop(mIcon);
    }

    // ------------------------------------------------------------------ floating view
    @Override
    protected void handleClose(boolean animate) {
        mIsOpen = false;
        if (getParent() instanceof ViewGroup parent) parent.removeView(this);
    }

    @Override
    protected boolean isOfType(int type) {
        return (type & TYPE_WIDGET_RESIZE_FRAME) != 0;
    }

    @Override
    public boolean canInterceptEventsInSystemGestureRegion() {
        return true;
    }
}
