/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package android.view;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Rect;
import android.view.animation.AnimationUtils;
import android.widget.AbsListView;
import android.widget.ScrollView;

/**
 * Loxy (403, detail 19): a tap on the status bar brings the page back to its beginning, in every app.
 *
 * Android 17 sends the command to the window ({@link View#onScrollToTop}), but only scroll views built
 * against that version understand it. Most apps bring their own lists (RecyclerView, NestedScrollView,
 * Compose, web pages). What all of them do understand is a mouse wheel, so the page is wheeled up here:
 * a little every frame, on one critically damped spring that reads the distance left again each time.
 * A finger on the page stops it at once.
 */
final class LoxyToTop implements Runnable {

    /** The spring: 1/s. The page is at rest after about half a second, however long it was. */
    private static final float OMEGA = 12f;

    /** A frame never takes more than this many pages; a list has to fill what it passes. */
    private static final float PAGES_A_FRAME = 1.5f;

    /** A page that cannot say how far it is: this many of its heights are assumed to be left. */
    private static final float PAGES_UNKNOWN = 3f;

    /** Lists shorter than this part of the window are not "the page". */
    private static final float SMALLEST = 0.3f;

    /** Nothing goes on longer than this: ms. */
    private static final long LONGEST = 4000;

    private final View mPage;
    private final int mX;
    private final int mY;
    private final float mWheel;
    private final long mStart;
    private long mLast;
    /** px/s, positive towards the beginning. */
    private float mSpeed;
    private boolean mStopped;

    private LoxyToTop(@NonNull View page, int x, int y) {
        mPage = page;
        mX = x;
        mY = y;
        mWheel = Math.max(1f, ViewConfiguration.get(page.getContext())
                .getScaledVerticalScrollFactor());
        mStart = AnimationUtils.currentAnimationTimeMillis();
        mLast = mStart;
    }

    /** Starts the way back of the page under {@code x}; null when there is nothing to go back to. */
    @Nullable
    static LoxyToTop start(@NonNull View root, int x) {
        final Found found = new Found(x, root.getHeight() * SMALLEST);
        found.look(root);
        if (found.page == null) return null;
        final int inside = Math.max(1, Math.min(found.page.getWidth() - 1, x - found.where.left));
        final LoxyToTop way = new LoxyToTop(found.page, inside, found.page.getHeight() / 2);
        found.page.postOnAnimation(way);
        return way;
    }

    void stop() {
        mStopped = true;
        mPage.removeCallbacks(this);
    }

    @Override
    public void run() {
        final long now = AnimationUtils.currentAnimationTimeMillis();
        if (mStopped || !mPage.isAttachedToWindow() || !mPage.canScrollVertically(-1)
                || now - mStart > LONGEST) {
            mStopped = true;
            return;
        }
        final float dt = Math.max(1L, Math.min(32L, now - mLast)) / 1000f;
        mLast = now;

        // x'' = -w²x - 2wx', solved for this frame from the distance that is left right now.
        final float left = left();
        final float rise = OMEGA * left - mSpeed;
        final float fade = (float) Math.exp(-OMEGA * dt);
        float step = left - (left + rise * dt) * fade;
        mSpeed = (mSpeed + OMEGA * rise * dt) * fade;
        final float most = mPage.getHeight() * PAGES_A_FRAME;
        if (step > most) {
            step = most;
            mSpeed = most / dt;
        }
        wheel(Math.max(1f, step));
        mPage.postOnAnimation(this);
    }

    /** Pixels up to the beginning, as well as the page itself knows. */
    private float left() {
        final float height = mPage.getHeight();
        if (mPage instanceof AbsListView list) {
            final View first = list.getChildAt(0);
            if (first == null) return height * PAGES_UNKNOWN;
            final int shown = Math.max(1, list.getChildCount());
            final float each = (list.getChildAt(shown - 1).getBottom() - first.getTop())
                    / (float) shown;
            return Math.max(1f, list.getFirstVisiblePosition() * each
                    + list.getPaddingTop() - first.getTop());
        }
        final int offset = mPage.computeVerticalScrollOffset();
        return offset > 0 ? offset : height * PAGES_UNKNOWN;
    }

    private void wheel(float px) {
        final long now = android.os.SystemClock.uptimeMillis();
        final MotionEvent.PointerProperties who = new MotionEvent.PointerProperties();
        who.id = 0;
        who.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        final MotionEvent.PointerCoords where = new MotionEvent.PointerCoords();
        where.x = mX;
        where.y = mY;
        // The lists cut the pixels to a whole number: a tenth more, so that one stays one.
        where.setAxisValue(MotionEvent.AXIS_VSCROLL, (px + 0.1f) / mWheel);
        final MotionEvent event = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
                new MotionEvent.PointerProperties[] {who},
                new MotionEvent.PointerCoords[] {where},
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        // The page itself first, so that a list lying inside it does not take the wheel.
        if (!mPage.onGenericMotionEvent(event)) mPage.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    /** Looks for the page: the largest view under the finger's column that can still go up. */
    private static final class Found {
        private final int mX;
        private final float mLeast;
        private final Rect mSeen = new Rect();
        final Rect where = new Rect();
        View page;
        private long mSize;

        Found(int x, float least) {
            mX = x;
            mLeast = least;
        }

        void look(View view) {
            if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.01f
                    || view.getTransitionAlpha() <= 0.01f) {
                return;
            }
            if (view.canScrollVertically(-1) && view.getGlobalVisibleRect(mSeen)
                    && mSeen.height() >= mLeast && mX >= mSeen.left && mX < mSeen.right) {
                final long size = (long) mSeen.width() * mSeen.height();
                // The outer one wins when both are as large: it carries the inner one along.
                // One that lies underneath has to be clearly the larger one.
                if (size > mSize * 1.6f && wants(view)) {
                    mSize = size;
                    page = view;
                    final int[] corner = new int[2];
                    view.getLocationInWindow(corner);
                    where.set(corner[0], corner[1], corner[0] + view.getWidth(),
                            corner[1] + view.getHeight());
                }
            }
            if (view instanceof ViewGroup group) {
                // The topmost child first.
                for (int i = group.getChildCount() - 1; i >= 0; i--) look(group.getChildAt(i));
            }
        }

        /** An app can keep a list where it is. */
        private static boolean wants(View view) {
            if (view instanceof AbsListView list) return list.isScrollToTopEnabled();
            if (view instanceof ScrollView page) return page.isScrollToTopEnabled();
            return true;
        }
    }
}
