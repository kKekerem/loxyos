/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import static com.android.launcher3.LauncherSettings.Favorites.ITEM_TYPE_APPLICATION;
import static com.android.launcher3.util.Executors.MAIN_EXECUTOR;
import static com.android.launcher3.util.Executors.UI_HELPER_EXECUTOR;

import android.annotation.SuppressLint;
import android.app.WindowConfiguration;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.InsettableFrameLayout;
import com.android.launcher3.Launcher;
import com.android.launcher3.display.DisplayController;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.quickstep.RecentsModel;
import com.android.quickstep.util.GroupTask;
import com.android.quickstep.util.SingleTask;
import com.android.systemui.shared.recents.model.Task;
import com.android.systemui.shared.recents.model.ThumbnailData;
import com.android.systemui.shared.system.ActivityManagerWrapper;
import com.loxy.drawing.window.WindowFrame;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Item 393: the page an app was left on, which the launcher grows out of the tapped icon by itself while the system still
 * gets the app's window ready. The window then comes up over the very same page. A locked app shows nothing beforehand.
 */
@SuppressLint("ViewConstructor")
final class LoxyLastPage extends View {

    private static final String TAG = "LoxyLastPage";

    private final Paint mPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF mScreen;
    private final Matrix mMatrix = new Matrix();
    private final float[] mValues = new float[9];
    private final Rect mCrop = new Rect();
    private final int[] mRoot = new int[2];
    private final float mIconWidth;
    private float mRadius;
    @Nullable private Bitmap mPicture;

    private LoxyLastPage(Launcher launcher, Bitmap picture, RectF screen, float iconWidth) {
        super(launcher);
        mPicture = picture;
        mScreen = new RectF(screen);
        mIconWidth = iconWidth;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // what is touched here is the app, not the icons that lie under it
        setClickable(true);
        setSoundEffectsEnabled(false);
        setPivotX(0f);
        setPivotY(0f);
        setAlpha(0f);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(mCrop, mRadius);
            }
        });
        setClipToOutline(true);
    }

    /** Lays {@code picture} over {@code icon}, the view that flies. */
    static LoxyLastPage over(Launcher launcher, View icon, Bitmap picture, RectF screen, float iconWidth) {
        ViewGroup root = (ViewGroup) icon.getParent();
        if (root == null) return null;
        LoxyLastPage page = new LoxyLastPage(launcher, picture, screen, iconWidth);
        int w = Math.round(screen.width());
        int h = Math.round(screen.height());
        InsettableFrameLayout.LayoutParams lp = new InsettableFrameLayout.LayoutParams(w, h);
        lp.ignoreInsets = true;
        root.addView(page, root.indexOfChild(icon) + 1, lp);
        root.getLocationOnScreen(page.mRoot);
        page.layout(0, 0, w, h);
        return page;
    }

    /** The page as the window of {@code f} would show it. */
    void place(WindowFrame f, float alpha) {
        float least = f.scale(mScreen.width(), mScreen.height(), mIconWidth, 0f);
        float s = LoxyWindows.picture(f.window, mScreen, least, 0f, mMatrix, mCrop);
        mMatrix.getValues(mValues);
        setScaleX(s);
        setScaleY(s);
        setTranslationX(mValues[Matrix.MTRANS_X] - mRoot[0]);
        setTranslationY(mValues[Matrix.MTRANS_Y] - mRoot[1]);
        mRadius = f.radius / s;
        invalidateOutline();
        setAlpha(alpha);
        setVisibility(alpha > 0f ? VISIBLE : INVISIBLE);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (mPicture != null) canvas.drawBitmap(mPicture, null, mScreen, mPaint);
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    void remove() {
        if (getParent() instanceof ViewGroup root) root.removeView(this);
        Bitmap old = mPicture;
        mPicture = null;
        if (old != null) post(old::recycle);
    }

    /** Looks up the page {@code item} was left on; {@code then} runs on the main thread, and only if there is one. */
    static void find(@NonNull Launcher launcher, @NonNull ItemInfo item, @NonNull RectF screen,
            @NonNull Consumer<Bitmap> then) {
        ComponentName app = item.getTargetComponent();
        if (app == null || item.itemType != ITEM_TYPE_APPLICATION
                || (item instanceof ItemInfoWithIcon icon && icon.isAppLockEnabled())) {
            return;
        }
        final int user = item.user.getIdentifier();
        final int rotation = DisplayController.INSTANCE.get(launcher).getInfo().rotation;
        final float shape = screen.width() / screen.height();
        Predicate<GroupTask> same = g -> g instanceof SingleTask one && opens(one.getTask(), app, user);
        Consumer<List<GroupTask>> found = tasks -> {
            Task last = null;
            for (GroupTask g : tasks) {
                Task t = ((SingleTask) g).getTask();
                if (last == null || t.key.lastActiveTime > last.key.lastActiveTime) last = t;
            }
            if (last == null) return;
            final int id = last.key.id;
            UI_HELPER_EXECUTOR.execute(() -> {
                ThumbnailData page = ActivityManagerWrapper.getInstance().getTaskThumbnail(id, false);
                Bitmap picture = page.getThumbnail();
                if (picture == null) return;
                boolean fits = page.isRealSnapshot && !page.isTranslucent() && page.rotation == rotation
                        && page.windowingMode == WindowConfiguration.WINDOWING_MODE_FULLSCREEN
                        && page.letterboxInsets.equals(new Rect())
                        && Math.abs(picture.getWidth() / (float) picture.getHeight() - shape) < 0.01f;
                if (fits) {
                    MAIN_EXECUTOR.execute(() -> then.accept(picture));
                } else {
                    picture.recycle();
                }
            });
        };
        try {
            RecentsModel.INSTANCE.get(launcher).getTasks(same, found);
        } catch (RuntimeException e) {
            Log.w(TAG, "no page beforehand", e);
        }
    }

    /** Whether a tap on {@code app} brings {@code task} back. */
    private static boolean opens(Task task, ComponentName app, int user) {
        return task != null && !task.isLocked && !task.isAppLockEnabled && task.key.userId == user
                && app.equals(task.key.baseIntent.getComponent());
    }
}
