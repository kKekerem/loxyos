/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.R;
import com.android.launcher3.ShortcutAndWidgetContainer;
import com.android.launcher3.celllayout.DelegatedCellDrawing;
import com.android.launcher3.folder.FolderIcon;
import com.android.launcher3.folder.PreviewBackground;
import com.android.launcher3.graphics.ShapeDelegate;
import com.android.launcher3.graphics.ThemeManager;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.util.SafeCloseable;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyMaterial;
import com.loxy.common.LoxySpringValue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Item 332: the bodies of the clear icons and of the folder icons of a home page (or the dock) are the system's glass
 * object, not a drawing of glass. A window has room for twelve glass layers, so an icon cannot have one of its own: a
 * page has one for its clear icons (place "simge") and one for its folders (place "klasor"), each made of copies of the
 * icon's shape. The copies follow their icons every frame: pressed, moved aside, dragged over, faded. What an icon draws
 * is then its glyph alone ({@link #holds}); away from the page (the drawer, an open folder, under the finger) it stands
 * on a thin plain plate, because glass never lies on glass.
 */
public final class LoxyIconGlass implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {

    /** An icon's drawing that can leave its body to the glass. */
    public interface Body {
        boolean hasGlassBody();
    }

    private static final String ICONS = "simge";
    private static final String FOLDERS = "klasor";
    /** LoxyMaterial.PIECE_FLOATS: scale centre x, y; move x, y; scale; opacity. */
    private static final int FLOATS = 6;
    /** An icon's glass going (it is lifted, it flies away) and coming back. */
    private static final float[] FADE = {900f, 1f};
    /** A page that left the screen keeps its glass this long: swiping back and forth does not build it again. */
    private static final long LINGER_MS = 700L;

    private static int sPlain;

    /** Until closed, icons are drawn with a body of their own wherever they are (a picture is taken of one). */
    @NonNull
    public static SafeCloseable plain() {
        sPlain++;
        return () -> sPlain--;
    }

    public static boolean isPlain() {
        return sPlain > 0;
    }

    /** Whether the glass of its page is the body of the icon shown by [v]. */
    static boolean holds(@Nullable View v) {
        return v != null && sPlain == 0 && v.getTag(R.id.loxy_on_glass) == Boolean.TRUE;
    }

    /** Gives [page] its glass. [drawings]: the folder backgrounds the page draws itself while something is dragged. */
    public static void on(@NonNull CellLayout page, @NonNull List<DelegatedCellDrawing> drawings) {
        if (LoxySystemGlass.supported()) new LoxyIconGlass(page, drawings);
    }

    private final CellLayout mPage;
    private final List<DelegatedCellDrawing> mDrawings;
    private final Layer mIcons;
    private final Layer mFolders;
    private final Rect mTmp = new Rect();
    private final float[] mPoint = new float[2];
    private final float[] mPlace = new float[4];
    private final int[] mCell = new int[2];
    @Nullable private ViewTreeObserver mWatched;
    private boolean mSeen;

    private final LoxyLauncherSettings.Listener mSettings = key -> choose();
    private final Runnable mLeave = () -> {
        if (!mSeen) drop();
    };

    private LoxyIconGlass(CellLayout page, List<DelegatedCellDrawing> drawings) {
        mPage = page;
        mDrawings = drawings;
        mIcons = new Layer(ICONS);
        mFolders = new Layer(FOLDERS);
        page.addView(mFolders.view, 0);
        page.addView(mIcons.view, 0);
        page.addOnAttachStateChangeListener(this);
        if (page.isAttachedToWindow()) onViewAttachedToWindow(page);
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View v) {
        LoxyLauncherSettings.get(mPage.getContext()).addListener(mSettings);
        mWatched = mPage.getViewTreeObserver();
        mWatched.addOnPreDrawListener(this);
        choose();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View v) {
        LoxyLauncherSettings.get(mPage.getContext()).removeListener(mSettings);
        if (mWatched != null && mWatched.isAlive()) mWatched.removeOnPreDrawListener(this);
        mWatched = null;
        mPage.removeCallbacks(mLeave);
        mSeen = false;
        drop();
    }

    /** What the user chose in Loxy UI: which of the two are glass at all. */
    private void choose() {
        mIcons.wanted = LoxySystemGlass.placeOn(mPage, ICONS);
        mFolders.wanted = LoxySystemGlass.placeOn(mPage, FOLDERS)
                && LoxyLauncherSettings.get(mPage.getContext()).getMaterial(LoxyMaterial.FOLDER).isGlass();
        mPage.invalidate();
    }

    private void drop() {
        mIcons.drop();
        mFolders.drop();
    }

    @Override
    public boolean onPreDraw() {
        boolean seen = mPage.isShown() && mPage.getWidth() > 0 && mPage.getGlobalVisibleRect(mTmp);
        if (seen != mSeen) {
            mSeen = seen;
            mPage.removeCallbacks(mLeave);
            if (!seen) mPage.postDelayed(mLeave, LINGER_MS);
        }
        if (seen) follow();
        return true;
    }

    /** Every body at the place its icon has in this frame. */
    private void follow() {
        ShortcutAndWidgetContainer box = mPage.getShortcutsAndWidgets();
        mIcons.begin();
        mFolders.begin();
        float boxAlpha = box.getVisibility() == View.VISIBLE ? box.getAlpha() : 0f;
        for (int i = 0; i < box.getChildCount(); i++) {
            View v = box.getChildAt(i);
            boolean there = v.getVisibility() == View.VISIBLE;
            if (v instanceof BubbleTextView b) {
                FastBitmapDrawable icon = b.getIcon();
                if (icon == null || !(icon.getDelegate() instanceof Body body) || !body.hasGlassBody()) continue;
                b.getIconBounds(mTmp);
                place(box, v, mTmp.exactCenterX(), mTmp.exactCenterY());
                mIcons.add(v, null, Math.round(mTmp.width() * LoxyGlassIconRenderer.AREA), mPoint[0], mPoint[1],
                        v.getScaleX() * box.getScaleX() * icon.getAnimatedScale(), boxAlpha * v.getAlpha(),
                        there && b.isLoxyIconVisible());
            } else if (v instanceof FolderIcon f) {
                PreviewBackground g = f.getFolderBackground();
                // over the page while something is held above it: the loop below has it
                if (g == null || mDrawings.contains(g)) continue;
                g.getLoxyPlace(mPlace);
                place(box, v, mPlace[0], mPlace[1]);
                mFolders.add(v, g, Math.round(mPlace[3]), mPoint[0], mPoint[1],
                        v.getScaleX() * box.getScaleX() * mPlace[2], boxAlpha * v.getAlpha(),
                        there && f.getIconVisible());
            }
        }
        for (int i = 0; i < mDrawings.size(); i++) {
            if (!(mDrawings.get(i) instanceof PreviewBackground g)) continue;
            g.getLoxyPlace(mPlace);
            mCell[0] = 0;
            mCell[1] = 0;
            if (g.mDelegateCellX >= 0 && g.mDelegateCellY >= 0) {
                mPage.cellToPoint(g.mDelegateCellX, g.mDelegateCellY, mCell);
            }
            mFolders.add(null, g, Math.round(mPlace[3]), mCell[0] + mPlace[0], mCell[1] + mPlace[1], mPlace[2],
                    boxAlpha, true);
        }
        mIcons.end();
        mFolders.end();
    }

    /** [x], [y] of [v] in the page, into {@link #mPoint}. */
    private void place(View box, View v, float x, float y) {
        mPoint[0] = x;
        mPoint[1] = y;
        Matrix m = v.getMatrix();
        if (!m.isIdentity()) m.mapPoints(mPoint);
        mPoint[0] += v.getLeft();
        mPoint[1] += v.getTop();
        m = box.getMatrix();
        if (!m.isIdentity()) m.mapPoints(mPoint);
        mPoint[0] += box.getLeft();
        mPoint[1] += box.getTop();
    }

    // ------------------------------------------------------------------ one glass

    private static final class Item {
        View view;
        @Nullable PreviewBackground ground;
        boolean there;
        @Nullable LoxySpringValue fade;
        int stamp;
        float x;
        float y;
        float scale;
        float alpha;
        int turn;

        float shown() {
            return fade != null ? fade.value() : there ? 1f : 0f;
        }
    }

    /** One layer of glass: all bodies of one kind on the page. */
    private final class Layer {
        final View view;
        private final String mName;
        boolean wanted;
        private boolean mOn;
        private boolean mShowing;
        /** By the icon view, or by the background a page draws itself. */
        private final Map<Object, Item> mItems = new HashMap<>();
        private final ArrayList<Item> mOrder = new ArrayList<>();
        private int mTurn;
        private boolean mChanged;

        private final ArrayList<Integer> mSizes = new ArrayList<>();
        private Path[] mStamps = new Path[0];
        @Nullable private ShapeDelegate mShape;
        private int[] mWhich = new int[0];
        private float[] mState = new float[0];
        private int mTint;

        Layer(String name) {
            mName = name;
            view = new View(mPage.getContext());
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            view.setVisibility(View.GONE);
        }

        void begin() {
            mTurn++;
            mOrder.clear();
        }

        void add(@Nullable View v, @Nullable PreviewBackground ground, int side, float x, float y, float scale,
                float alpha, boolean there) {
            if (!wanted || side <= 0) return;
            Object key = v != null ? v : ground;
            Item it = mItems.get(key);
            if (it == null) {
                it = new Item();
                it.view = v;
                it.there = there;
                mItems.put(key, it);
                mChanged = true;
            } else if (it.there != there) {
                it.there = there;
                // a folder's own glass takes over at the very same place; an icon's fades under what flies away
                if (ground == null) fade(it, there);
            }
            if (it.ground != ground) {
                if (it.ground != null) it.ground.setLoxyOnGlass(false);
                it.ground = ground;
                mChanged = true;
            }
            it.turn = mTurn;
            it.stamp = stamp(side);
            it.x = x;
            it.y = y;
            it.scale = scale;
            it.alpha = alpha;
            mOrder.add(it);
        }

        private void fade(Item it, boolean there) {
            if (it.fade == null) {
                // the glass is told directly: drawing the page again for it would cost the flight a frame
                it.fade = new LoxySpringValue(there ? 0f : 1f, FADE, (value, velocity, settled) -> {
                    if (mOn) send();
                });
            }
            it.fade.animateTo(there ? 1f : 0f);
        }

        /** The stamp of an icon body [side] px wide. */
        private int stamp(int side) {
            ThemeManager theme = ThemeManager.INSTANCE.get(mPage.getContext());
            ShapeDelegate shape = FOLDERS.equals(mName) ? theme.getFolderShape() : theme.getIconShape();
            if (shape != mShape) {
                mShape = shape;
                mSizes.clear();
                mStamps = new Path[0];
            }
            int i = mSizes.indexOf(side);
            if (i >= 0) return i;
            Path p = path(shape, side);
            mSizes.add(side);
            mStamps = Arrays.copyOf(mStamps, mStamps.length + 1);
            mStamps[mStamps.length - 1] = p;
            return mStamps.length - 1;
        }

        void end() {
            for (Iterator<Item> i = mItems.values().iterator(); i.hasNext(); ) {
                Item it = i.next();
                if (it.turn == mTurn) continue;
                i.remove();
                release(it);
                mChanged = true;
            }
            if (mOrder.isEmpty()) {
                drop();
                return;
            }
            fit();
            if (!mOn) {
                mOn = true;
                // the shapes first: without them the outline, the whole page, would be glass for a frame
                LoxySystemGlass.setStamps(view, mStamps, null, null);
                LoxySystemGlass.setPlace(view, mName);
                view.setVisibility(View.VISIBLE);
            }
            int tint = ICONS.equals(mName) ? LoxyLayeredIconDrawable.clearTint() : 0;
            if (tint != mTint) {
                mTint = tint;
                LoxySystemGlass.setTint(view, tint);
            }
            boolean now = send();
            if (now != mShowing || mChanged) {
                mShowing = now;
                mChanged = false;
                for (int i = 0; i < mOrder.size(); i++) tell(mOrder.get(i), now);
            }
        }

        /** The glass over the rows that have bodies: its pictures are as large as it is. */
        private void fit() {
            int row = Math.max(1, mPage.getCellHeight() / 2);
            float top = Float.MAX_VALUE;
            float bottom = -Float.MAX_VALUE;
            for (int i = 0; i < mOrder.size(); i++) {
                Item it = mOrder.get(i);
                float half = mSizes.get(it.stamp) * Math.max(1.2f, it.scale) / 2f + 2f;
                top = Math.min(top, it.y - half);
                bottom = Math.max(bottom, it.y + half);
            }
            int t = Math.max(0, (int) Math.floor(top / row) * row);
            int b = Math.min(mPage.getHeight(), (int) Math.ceil(bottom / row) * row);
            if (!mChanged && view.getHeight() > 0) {
                // only larger while things move: a new size is a new picture
                t = Math.min(t, view.getTop());
                b = Math.max(b, Math.min(mPage.getHeight(), view.getBottom()));
            }
            if (b <= t) b = Math.min(mPage.getHeight(), t + 1);
            if (view.getLeft() != 0 || view.getTop() != t || view.getRight() != mPage.getWidth()
                    || view.getBottom() != b) {
                view.layout(0, t, mPage.getWidth(), b);
            }
        }

        private boolean send() {
            int n = mOrder.size();
            if (mWhich.length != n) {
                mWhich = new int[n];
                mState = new float[n * FLOATS];
            }
            for (int i = 0; i < n; i++) {
                Item it = mOrder.get(i);
                mWhich[i] = it.stamp;
                int o = i * FLOATS;
                mState[o] = 0f;
                mState[o + 1] = 0f;
                mState[o + 2] = it.x;
                mState[o + 3] = it.y - view.getTop();
                mState[o + 4] = it.scale;
                mState[o + 5] = Math.max(0f, Math.min(1f, it.alpha * it.shown()));
            }
            return LoxySystemGlass.setStamps(view, mStamps, mWhich, mState);
        }

        private void tell(Item it, boolean on) {
            if (it.ground != null) it.ground.setLoxyOnGlass(on);
            if (it.view == null) return;
            Object tag = on ? Boolean.TRUE : null;
            if (it.view.getTag(R.id.loxy_on_glass) == tag) return;
            it.view.setTag(R.id.loxy_on_glass, tag);
            if (it.view instanceof BubbleTextView b && b.getIcon() != null) b.getIcon().invalidateSelf();
            it.view.invalidate();
        }

        private void release(Item it) {
            if (it.fade != null) it.fade.stop();
            tell(it, false);
        }

        void drop() {
            if (!mOn && mItems.isEmpty()) return;
            for (Item it : mItems.values()) release(it);
            mItems.clear();
            mOrder.clear();
            mShowing = false;
            mChanged = true;
            if (mOn) {
                mOn = false;
                view.setVisibility(View.GONE);
                LoxySystemGlass.setPlace(view, null);
            }
        }
    }

    /** The same path object for the same shape and size: the system keeps a glass shape by its path. */
    private static final Map<ShapeDelegate, Map<Integer, Path>> sPaths = new HashMap<>();

    /** The shape of an icon's (a folder's) body [side] px wide, around 0, 0. */
    static Path bodyPath(android.content.Context c, boolean folder, int side) {
        ThemeManager theme = ThemeManager.INSTANCE.get(c);
        return path(folder ? theme.getFolderShape() : theme.getIconShape(), side);
    }

    private static Path path(ShapeDelegate shape, int side) {
        // the icons' shape and the folders'; those of an earlier look go
        if (sPaths.size() > 3 && !sPaths.containsKey(shape)) sPaths.clear();
        return sPaths.computeIfAbsent(shape, s -> new HashMap<>()).computeIfAbsent(side, s -> {
            Path p = shape.getPath(s);
            Matrix m = new Matrix();
            m.setTranslate(-s / 2f, -s / 2f);
            p.transform(m);
            return p;
        });
    }
}
