/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.allapps;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.launcher3.DeviceProfile;
import com.android.launcher3.loxy.LoxyLauncherStyle;
import com.android.launcher3.views.ActivityContext;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxySpringValue;

/**
 * Loxy paged app drawer (loxy_drawer_layout = paged): turns the AOSP apps grid into horizontal
 * pages (rows x columns), snaps page by page with the LTD baseline spring and draws the page
 * dots. Turning it off restores the AOSP vertical grid.
 */
final class LoxyDrawerPager extends RecyclerView.ItemDecoration
        implements View.OnLayoutChangeListener {

    private static final int MIN_ROWS = 2;
    private static final int MAX_ROWS = 8;

    private final AllAppsRecyclerView mRv;
    private final AlphabeticalAppsList mApps;
    private final BaseAllAppsAdapter mAdapter;
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mDotSize;
    private final float mDotGap;
    private final int mIndicatorSpace;

    private boolean mRequested;
    private boolean mActive;
    private boolean mDetached;
    private boolean mRefreshPosted;
    private int mRows;
    private int mCellWidth;
    private boolean mSpringRunning;
    private LoxySpringValue mSpring;

    private final Runnable mRefresh = () -> {
        mRefreshPosted = false;
        refresh();
    };

    private final RecyclerView.OnFlingListener mFling = new RecyclerView.OnFlingListener() {
        @Override
        public boolean onFling(int velocityX, int velocityY) {
            if (!mActive) {
                return false;
            }
            int pageWidth = pageWidth();
            if (pageWidth <= 0) {
                return false;
            }
            float f = currentOffset() / (float) pageWidth;
            int target = velocityX > 0 ? (int) Math.floor(f) + 1 : (int) Math.ceil(f) - 1;
            animateToPage(target, velocityX);
            return true;
        }
    };

    private final RecyclerView.OnScrollListener mScroll = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
            if (!mActive) {
                return;
            }
            if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                stopSpring();
            } else if (newState == RecyclerView.SCROLL_STATE_IDLE && !mSpringRunning) {
                int pageWidth = pageWidth();
                if (pageWidth > 0) {
                    animateToPage(Math.round(currentOffset() / (float) pageWidth), 0f);
                }
            }
        }
    };

    private final RecyclerView.AdapterDataObserver mDataObserver =
            new RecyclerView.AdapterDataObserver() {
                @Override
                public void onChanged() {
                    checkConsistency();
                }

                @Override
                public void onItemRangeInserted(int positionStart, int itemCount) {
                    checkConsistency();
                }

                @Override
                public void onItemRangeRemoved(int positionStart, int itemCount) {
                    checkConsistency();
                }
            };

    LoxyDrawerPager(@NonNull AllAppsRecyclerView rv, @NonNull AlphabeticalAppsList apps,
            @NonNull BaseAllAppsAdapter adapter) {
        mRv = rv;
        mApps = apps;
        mAdapter = adapter;
        mDotSize = LoxyDesign.dp(rv.getContext(), LoxyLauncherStyle.PAGE_DOT_DP);
        mDotGap = LoxyDesign.dp(rv.getContext(), LoxyLauncherStyle.PAGE_DOT_GAP_DP);
        mIndicatorSpace = LoxyDesign.dpi(rv.getContext(), 28f);
        mDotPaint.setStyle(Paint.Style.FILL);
        rv.addOnLayoutChangeListener(this);
        adapter.registerAdapterDataObserver(mDataObserver);
    }

    /** Requests (or cancels) the paged layout; applied as soon as the list is laid out. */
    void setRequested(boolean paged) {
        mRequested = paged;
        postRefresh();
    }

    /** Releases every hook; the list goes back to the AOSP vertical grid. */
    void detach() {
        mRequested = false;
        refresh();
        mDetached = true;
        mRv.removeOnLayoutChangeListener(this);
        mRv.removeCallbacks(mRefresh);
        try {
            mAdapter.unregisterAdapterDataObserver(mDataObserver);
        } catch (IllegalStateException e) {
            // Not registered.
        }
    }

    private void postRefresh() {
        if (!mRefreshPosted && !mDetached) {
            mRefreshPosted = true;
            mRv.post(mRefresh);
        }
    }

    private void checkConsistency() {
        if (mActive && !mApps.isLoxyPaged()) {
            // The list could not be paged (e.g. a private space became visible).
            postRefresh();
        }
    }

    @Override
    public void onLayoutChange(View v, int left, int top, int right, int bottom, int oldLeft,
            int oldTop, int oldRight, int oldBottom) {
        if (mRequested && (right - left != oldRight - oldLeft
                || bottom - top != oldBottom - oldTop || !mActive)) {
            postRefresh();
        }
    }

    private void refresh() {
        if (mDetached) {
            return;
        }
        boolean want = mRequested && mAdapter instanceof AllAppsGridAdapter
                && mApps.canLoxyPage()
                && mRv.getWidth() > 0 && mRv.getHeight() > 0;
        if (want) {
            DeviceProfile dp = ActivityContext.lookupContext(mRv.getContext()).getDeviceProfile();
            int cols = dp.getAllAppsProfile().getNumShownAllAppsColumns();
            int cellHeight = dp.getAllAppsProfile().getCellHeightPx();
            int total = mRv.getHeight() - mRv.getPaddingTop() - mRv.getPaddingBottom();
            int width = mRv.getWidth() - mRv.getPaddingLeft() - mRv.getPaddingRight();
            if (cols <= 0 || cellHeight <= 0 || total <= 0 || width <= 0) {
                return;
            }
            int rows = Math.max(MIN_ROWS,
                    Math.min(MAX_ROWS, (total - mIndicatorSpace) / cellHeight));
            // Icons sit at the top of each row slot; keep the last one above the page dots.
            while (rows > MIN_ROWS
                    && (rows - 1) * (total / (float) rows) + cellHeight
                            > total - mIndicatorSpace) {
                rows--;
            }
            int cellWidth = width / cols;
            if (!mActive) {
                mActive = true;
                mRv.addItemDecoration(this);
                mRv.addOnScrollListener(mScroll);
                if (mRv.getOnFlingListener() == null) {
                    mRv.setOnFlingListener(mFling);
                }
            }
            if (rows != mRows || cellWidth != mCellWidth || !mAdapter.isLoxyPaged()
                    || !mApps.isLoxyPaged()) {
                mRows = rows;
                mCellWidth = cellWidth;
                stopSpring();
                mAdapter.setLoxyPaging(rows, cellWidth);
                mApps.setLoxyPageRows(rows);
                mAdapter.notifyDataSetChanged();
                mRv.scrollToPosition(0);
            }
        } else if (mActive || mAdapter.isLoxyPaged()) {
            mActive = false;
            mRows = 0;
            mCellWidth = 0;
            stopSpring();
            mRv.removeItemDecoration(this);
            mRv.removeOnScrollListener(mScroll);
            if (mRv.getOnFlingListener() == mFling) {
                mRv.setOnFlingListener(null);
            }
            mAdapter.setLoxyPaging(0, 0);
            mApps.setLoxyPageRows(0);
            mAdapter.notifyDataSetChanged();
            mRv.scrollToPosition(0);
        }
    }

    private int pageWidth() {
        return mCellWidth * Math.max(1,
                ActivityContext.lookupContext(mRv.getContext()).getDeviceProfile()
                        .getAllAppsProfile().getNumShownAllAppsColumns());
    }

    private int pageCount() {
        int perPage = mRows * Math.max(1, pageWidth() / Math.max(1, mCellWidth));
        if (perPage <= 0) {
            return 0;
        }
        return (mApps.getAdapterItems().size() + perPage - 1) / perPage;
    }

    /** Current horizontal scroll in px (exact: every column has the same width). */
    private int currentOffset() {
        if (!(mRv.getLayoutManager() instanceof LinearLayoutManager lm) || mRows <= 0) {
            return 0;
        }
        int pos = lm.findFirstVisibleItemPosition();
        if (pos == RecyclerView.NO_POSITION) {
            return 0;
        }
        View v = lm.findViewByPosition(pos);
        if (v == null) {
            return 0;
        }
        int column = pos / mRows;
        return column * mCellWidth - (lm.getDecoratedLeft(v) - mRv.getPaddingLeft());
    }

    private void animateToPage(int page, float velocity) {
        int pages = pageCount();
        if (pages <= 0) {
            return;
        }
        int target = Math.max(0, Math.min(pages - 1, page)) * pageWidth();
        stopSpring();
        mSpringRunning = true;
        mSpring = new LoxySpringValue(currentOffset(), LoxyLauncherStyle.RELEASE_SPRING,
                (value, v, settled) -> {
                    int dx = Math.round(value) - currentOffset();
                    if (dx != 0) {
                        mRv.scrollBy(dx, 0);
                    }
                    if (settled) {
                        mSpringRunning = false;
                    }
                });
        mSpring.animateTo(target);
        if (velocity != 0f) {
            mSpring.kick(velocity);
        }
    }

    private void stopSpring() {
        if (mSpring != null) {
            mSpring.stop();
            mSpring = null;
        }
        mSpringRunning = false;
    }

    @Override
    public void onDrawOver(@NonNull Canvas c, @NonNull RecyclerView parent,
            @NonNull RecyclerView.State state) {
        if (!mActive) {
            return;
        }
        int pages = pageCount();
        int pageWidth = pageWidth();
        if (pages <= 1 || pageWidth <= 0) {
            return;
        }
        int current = Math.max(0, Math.min(pages - 1,
                Math.round(currentOffset() / (float) pageWidth)));
        float total = pages * mDotSize + (pages - 1) * mDotGap;
        float x = (parent.getWidth() - total) / 2f + mDotSize / 2f;
        float y = parent.getHeight() - parent.getPaddingBottom() - mIndicatorSpace / 2f;
        int active = LoxyLauncherStyle.pageDotActive(parent.getContext());
        int inactive = LoxyLauncherStyle.pageDotInactive(parent.getContext());
        for (int i = 0; i < pages; i++) {
            mDotPaint.setColor(i == current ? active : inactive);
            c.drawCircle(x, y, mDotSize / 2f, mDotPaint);
            x += mDotSize + mDotGap;
        }
    }
}
