/*
 * Copyright (C) 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.taskbar;

import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;

import static com.android.launcher3.EncryptionType.ENCRYPTED;
import static com.android.launcher3.LauncherPrefs.nonRestorableItem;
import static com.android.launcher3.taskbar.Utilities.getShapedTaskbarRadius;
import static com.android.launcher3.util.Executors.getTaskbarUiThread;
import static com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_NAV_BAR_HIDDEN;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.TaskInfo;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Outline;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewOutlineProvider;

import androidx.annotation.AnyThread;
import androidx.annotation.Nullable;

import com.android.launcher3.ConstantItem;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Flags;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.R;
import com.android.launcher3.anim.AnimatedFloat;
import com.android.launcher3.anim.RevealOutlineAnimation;
import com.android.launcher3.anim.RoundedRectRevealOutlineProvider;
import com.android.launcher3.loxy.LoxyLauncherSettings;
import com.android.launcher3.util.Executors;
import com.android.launcher3.util.MultiValueAlpha;
import com.android.quickstep.NavHandle;
import com.android.quickstep.TopTaskTracker;
import com.android.systemui.shared.system.QuickStepContract.SystemUiStateFlags;
import com.android.systemui.shared.system.TaskStackChangeListener;
import com.android.systemui.shared.system.TaskStackChangeListeners;
import com.android.wm.shell.shared.handles.RegionSamplingHelper;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyKeys;
import com.loxy.common.LoxySpringValue;

import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.util.Objects;

/**
 * Handles properties/data collection, then passes the results to our stashed handle View to render.
 */
public class StashedHandleViewController implements TaskbarControllers.LoggableTaskbarController,
        NavHandle {

    public static final int ALPHA_INDEX_STASHED = 0;
    public static final int ALPHA_INDEX_HOME_DISABLED = 1;
    public static final int ALPHA_INDEX_ASSISTANT_INVOKED = 2;
    public static final int ALPHA_INDEX_HIDDEN_WHILE_DREAMING = 3;
    public static final int ALPHA_INDEX_NUDGED = 4;
    public static final int ALPHA_INDEX_ALL_SET_TRANSITION = 5;
    public static final int ALPHA_INDEX_CUEBAR_HIDDEN = 6;
    private static final int NUM_ALPHA_CHANNELS = 7;

    // Values for long press animations, picked to most closely match navbar spec.
    private static final float SCALE_TOUCH_ANIMATION_SHRINK = 0.85f;
    private static final float SCALE_TOUCH_ANIMATION_EXPAND = 1.18f;

    /**
     * The SharedPreferences key for whether the stashed handle region is dark.
     */
    private static final String SHARED_PREFS_STASHED_HANDLE_REGION_DARK_KEY =
            "stashed_handle_region_is_dark";

    private static final ConstantItem<Boolean> STASHED_HANDLE_REGION_IS_DARK =
            nonRestorableItem(SHARED_PREFS_STASHED_HANDLE_REGION_DARK_KEY, false, ENCRYPTED);

    private final WeakReference<TaskbarActivityContext> mActivityRef;
    private final LauncherPrefs mPrefs;
    private final StashedHandleView mStashedHandleView;
    private int mStashedHandleWidth;
    private final int mStashedHandleHeight;
    @Nullable
    private RegionSamplingHelper mRegionSamplingHelper;
    private final MultiValueAlpha mTaskbarStashedHandleAlpha;
    private final AnimatedFloat mTaskbarStashedHandleHintScale = new AnimatedFloat(
            this::updateStashedHandleHintScale);

    // Initialized in init.
    private TaskbarControllers mControllers;
    private int mTaskbarSize;

    // The bounds we want to clip to in the settled state when showing the stashed handle.
    private final Rect mStashedHandleBounds = new Rect();
    private float mStashedHandleRadius;

    // When the reveal animation is cancelled, we can assume it's about to create a new animation,
    // which should start off at the same point the cancelled one left off.
    private float mStartProgressForNextRevealAnim;
    private boolean mWasLastRevealAnimReversed;

    // States that affect whether region sampling is enabled or not
    private boolean mIsStashed;
    private boolean mIsLumaSamplingEnabled;
    private boolean mIsAppTransitionPending;
    private boolean mTaskbarHidden;

    private float mTranslationYForSwipe;
    private float mTranslationYForStash;
    private TaskStackChangeListener mTaskStackChangeListener;

    // Loxy: gesture handle style (loxy_nav_pill), phone gesture navigation only. The handle keeps
    // the AOSP adaptive light / dark colour; only its drawn size and visibility change, with
    // springs. "hidden" only fades the drawing (transition alpha): the view stays VISIBLE so the
    // reported insets, the gesture area and the long press keep working.
    /** "wide" (default): like the iPhone home indicator; share of the short side, thickness (dp). */
    private static final float LOXY_WIDE_WIDTH_FRACTION = 0.412f;
    private static final float LOXY_WIDE_HEIGHT_DP = 5.5f;
    /** "thin": handle height (dp), the AOSP width is kept. */
    private static final float LOXY_THIN_HEIGHT_DP = 2.5f;
    /** "long": handle width (dp), clamped to the screen width minus the page margins. */
    private static final float LOXY_LONG_WIDTH_DP = 300f;
    /** Drawn handle size (px), animated by {@link #mLoxyWidthSpring} / {@link #mLoxyHeightSpring}. */
    private int mLoxyHandleWidth;
    private int mLoxyHandleHeight;
    @Nullable
    private LoxySpringValue mLoxyWidthSpring;
    @Nullable
    private LoxySpringValue mLoxyHeightSpring;
    @Nullable
    private LoxySpringValue mLoxyAlphaSpring;
    @Nullable
    private LoxyLauncherSettings mLoxySettings;
    private String mLoxyPill = LoxyLauncherSettings.NAV_PILL_AOSP;
    private boolean mLoxyPillHidden;
    private boolean mLoxyDestroyed;

    // Loxy (item 305): the handle is held by the finger. A gesture that starts on it pulls it up
    // and sideways with a rubber band; on release a spring throws it back with the finger's speed.
    /** Room (dp) the phone gesture window keeps above the handle's own strip for the pull. */
    static final float LOXY_PULL_HEADROOM_DP = 16f;
    /** The rubber band's far ends (dp): the handle nears them but never reaches them. */
    private static final float LOXY_PULL_MAX_X_DP = 34f;
    private static final float LOXY_PULL_MAX_Y_DP = 17f;
    /** Share of the finger's first movement that the handle follows. */
    private static final float LOXY_PULL_GAIN = 0.42f;
    /** {stiffness, damping} while the finger is down (close behind it) and after it lets go. */
    private static final float[] LOXY_PULL_FOLLOW = {3600f, 1f};
    private static final float[] LOXY_PULL_RELEASE = {330f, 0.62f};
    @Nullable
    private LoxySpringValue mLoxyPullX;
    @Nullable
    private LoxySpringValue mLoxyPullY;
    /** Settings are delivered on the main thread; the taskbar may run on its own looper. */
    private final LoxyLauncherSettings.Listener mLoxyListener = key -> {
        if (LoxyKeys.NAV_PILL.equals(key)) {
            getTaskbarUiThread().execute(() -> applyLoxyPill(true /* animate */));
        }
    };

    public StashedHandleViewController(TaskbarActivityContext activity,
            StashedHandleView stashedHandleView) {
        mActivityRef = new WeakReference<>(activity);
        mPrefs = LauncherPrefs.get(activity);
        mStashedHandleView = stashedHandleView;
        mTaskbarStashedHandleAlpha = new MultiValueAlpha(mStashedHandleView, NUM_ALPHA_CHANNELS);
        mTaskbarStashedHandleAlpha.setUpdateVisibility(true);
        mStashedHandleView.updateHandleColor(
                mPrefs.get(STASHED_HANDLE_REGION_IS_DARK), false /* animate */);
        final Resources resources = activity.getResources();
        mStashedHandleHeight = resources.getDimensionPixelSize(
                R.dimen.taskbar_stashed_handle_height);
    }

    public void init(TaskbarControllers controllers) {
        mControllers = controllers;
        TaskbarActivityContext activity = Objects.requireNonNull(mActivityRef.get());
        DeviceProfile deviceProfile = activity.getDeviceProfile();
        Resources resources = activity.getResources();
        if (activity.isPhoneGestureNavMode() || activity.isTinyTaskbar()
                || activity.isBubbleBarOnPhone()) {
            mTaskbarSize = resources.getDimensionPixelSize(R.dimen.taskbar_phone_size);
            mStashedHandleWidth =
                    resources.getDimensionPixelSize(R.dimen.taskbar_stashed_small_screen);
        } else {
            mTaskbarSize = deviceProfile.getTaskbarProfile().getHeight();
            mStashedHandleWidth = resources
                    .getDimensionPixelSize(R.dimen.taskbar_stashed_handle_width);
        }
        int taskbarBottomMargin = deviceProfile.getTaskbarProfile().getBottomMargin();
        mStashedHandleView.getLayoutParams().height = mTaskbarSize + taskbarBottomMargin;

        mTaskbarStashedHandleAlpha.get(ALPHA_INDEX_STASHED).setValue(
                activity.isPhoneGestureNavMode() ? 1 : 0);
        mTaskbarStashedHandleHintScale.updateValue(1f);

        // Loxy: start at the stored handle style without animating, then follow it live.
        mLoxyHandleWidth = mStashedHandleWidth;
        mLoxyHandleHeight = mStashedHandleHeight;
        mLoxySettings = LoxyLauncherSettings.get(activity);
        applyLoxyPill(false /* animate */);
        mLoxySettings.addListener(mLoxyListener);

        final int stashedTaskbarHeight = mControllers.taskbarStashController.getStashedHeight();
        mStashedHandleView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                TaskbarActivityContext activity = mActivityRef.get();
                if (activity == null) {
                    return;
                }
                final int stashedCenterX = view.getWidth() / 2;
                final int stashedCenterY = view.getHeight() - stashedTaskbarHeight / 2;
                // Loxy: drawn size follows loxy_nav_pill (equals the AOSP size for "aosp").
                mStashedHandleBounds.set(
                        stashedCenterX - mLoxyHandleWidth / 2,
                        stashedCenterY - mLoxyHandleHeight / 2,
                        stashedCenterX + mLoxyHandleWidth / 2,
                        stashedCenterY + mLoxyHandleHeight / 2);
                mStashedHandleView.updateSampledRegion(mStashedHandleBounds);
                mStashedHandleRadius = Flags.enableLauncherIconShapes()
                        ? getShapedTaskbarRadius(activity)
                        : view.getHeight() / 2f;
                outline.setRoundRect(mStashedHandleBounds, mStashedHandleRadius);
            }
        });

        mStashedHandleView.addOnLayoutChangeListener((view, i, i1, i2, i3, i4, i5, i6, i7) -> {
            final int stashedCenterX = view.getWidth() / 2;
            final int stashedCenterY = view.getHeight() - stashedTaskbarHeight / 2;

            view.setPivotX(stashedCenterX);
            view.setPivotY(stashedCenterY);
            // Loxy: the "long" handle is clamped to the view width, re-target on width changes.
            if (LoxyLauncherSettings.NAV_PILL_LONG.equals(mLoxyPill) && (i2 - i) != (i6 - i4)) {
                applyLoxyPill(true /* animate */);
            }
        });
        if (activity.isPrimaryDisplay()) {
            initRegionSampler();
        }
        if (activity.isPhoneGestureNavMode()) {
            onIsStashedChanged(true);
        }
        if (!activity.isPrimaryDisplay()) {
            mTaskStackChangeListener = new TaskStackChangeListener() {
                @Override
                public void onTaskStackChanged() {
                    updateHandleColorOnConnectedDisplay();
                }
            };
            TaskStackChangeListeners.getInstance().registerTaskStackListener(
                    mTaskStackChangeListener);
        }
    }

    /**
     * Returns the stashed handle bounds.
     *
     * @param out The destination rect.
     */
    public void getStashedHandleBounds(Rect out) {
        out.set(mStashedHandleBounds);
    }

    private void initRegionSampler() {
        mRegionSamplingHelper = new RegionSamplingHelper(mStashedHandleView,
                new RegionSamplingHelper.SamplingCallback() {
                    @Override
                    public void onRegionDarknessChanged(boolean isRegionDark) {
                        mStashedHandleView.updateHandleColor(isRegionDark, true /* animate */);
                        mPrefs.put(STASHED_HANDLE_REGION_IS_DARK, isRegionDark);
                    }

                    @Override
                    public Rect getSampledRegion(View sampledView) {
                        return mStashedHandleView.getSampledRegion();
                    }
                }, Executors.UI_HELPER_EXECUTOR);
    }


    public void onDestroy() {
        mLoxyDestroyed = true;
        if (mLoxySettings != null) {
            mLoxySettings.removeListener(mLoxyListener);
        }
        if (mLoxyWidthSpring != null) {
            mLoxyWidthSpring.stop();
        }
        if (mLoxyHeightSpring != null) {
            mLoxyHeightSpring.stop();
        }
        if (mLoxyAlphaSpring != null) {
            mLoxyAlphaSpring.stop();
        }
        if (mLoxyPullX != null) {
            mLoxyPullX.stop();
            mLoxyPullY.stop();
        }
        if (mRegionSamplingHelper != null) {
            mRegionSamplingHelper.stopAndDestroy();
        }
        mRegionSamplingHelper = null;
        if (mTaskStackChangeListener != null) {
            TaskStackChangeListeners.getInstance().unregisterTaskStackListener(
                    mTaskStackChangeListener);
        }
    }

    public MultiValueAlpha getStashedHandleAlpha() {
        return mTaskbarStashedHandleAlpha;
    }

    @AnyThread
    public AnimatedFloat getStashedHandleHintScale() {
        return mTaskbarStashedHandleHintScale;
    }

    /**
     * Creates and returns a {@link RevealOutlineAnimation} Animator that updates the stashed handle
     * shape and size. When stashed, the shape is a thin rounded pill. When unstashed, the shape
     * morphs into the size of where the taskbar icons will be.
     */
    public Animator createRevealAnimToIsStashed(boolean isStashed) {
        Rect visualBounds = mControllers.taskbarViewController
                .getTransientTaskbarIconLayoutBounds();
        float startRadius = mStashedHandleRadius;

        TaskbarActivityContext activity = mActivityRef.get();
        if (activity != null && activity.isTransientTaskbar()) {
            // Account for the full visual height of the transient taskbar.
            int heightDiff = (mTaskbarSize - visualBounds.height()) / 2;
            visualBounds.top -= heightDiff;
            visualBounds.bottom += heightDiff;
            startRadius = Flags.enableLauncherIconShapes()
                    ? getShapedTaskbarRadius(activity)
                    : visualBounds.height() / 2f;
        }

        final RevealOutlineAnimation handleRevealProvider = new RoundedRectRevealOutlineProvider(
                startRadius, mStashedHandleRadius, visualBounds, mStashedHandleBounds);

        boolean isReversed = !isStashed;
        boolean changingDirection = mWasLastRevealAnimReversed != isReversed;
        mWasLastRevealAnimReversed = isReversed;
        if (changingDirection) {
            mStartProgressForNextRevealAnim = 1f - mStartProgressForNextRevealAnim;
        }

        ValueAnimator revealAnim = handleRevealProvider.createRevealAnimator(mStashedHandleView,
                isReversed, mStartProgressForNextRevealAnim);
        revealAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                mStartProgressForNextRevealAnim = ((ValueAnimator) animation).getAnimatedFraction();
            }
        });
        return revealAnim;
    }

    /** Called when taskbar is stashed or unstashed. */
    public void onIsStashedChanged(boolean isStashed) {
        mIsStashed = isStashed;
        updateSamplingState();
    }

    public void onNavigationBarLumaSamplingEnabled(int displayId, boolean enable) {
        if (DEFAULT_DISPLAY != displayId) {
            return;
        }

        mIsLumaSamplingEnabled = enable;
        updateSamplingState();
    }

    public void setIsAppTransitionPending(boolean pending) {
        mIsAppTransitionPending = pending;
        updateSamplingState();
    }

    private void updateSamplingState() {
        if (mRegionSamplingHelper == null) {
            return;
        }

        updateRegionSamplingWindowVisibility();
        if (shouldSample()) {
            mStashedHandleView.updateSampledRegion(mStashedHandleBounds);
            mRegionSamplingHelper.start(mStashedHandleView.getSampledRegion());
        } else {
            mRegionSamplingHelper.stop();
        }
    }

    private boolean shouldSample() {
        // Loxy: no need to sample the luma behind a hidden handle.
        return mIsStashed && mIsLumaSamplingEnabled && !mIsAppTransitionPending
                && !mLoxyPillHidden;
    }

    /**
     * Loxy: applies loxy_nav_pill to the handle. Only phone gesture navigation is restyled, every
     * other taskbar mode keeps the AOSP handle.
     */
    private void applyLoxyPill(boolean animate) {
        TaskbarActivityContext activity = mActivityRef.get();
        if (mLoxyDestroyed || activity == null || mLoxySettings == null) {
            return;
        }
        String pill = activity.isPhoneGestureNavMode()
                ? mLoxySettings.getNavPill() : LoxyLauncherSettings.NAV_PILL_AOSP;
        float density = activity.getResources().getDisplayMetrics().density;
        int targetWidth = mStashedHandleWidth;
        int targetHeight = mStashedHandleHeight;
        if (LoxyLauncherSettings.NAV_PILL_WIDE.equals(pill)) {
            DisplayMetrics dm = activity.getResources().getDisplayMetrics();
            targetWidth = Math.max(mStashedHandleWidth, Math.round(
                    Math.min(dm.widthPixels, dm.heightPixels) * LOXY_WIDE_WIDTH_FRACTION));
            targetHeight = Math.round(LOXY_WIDE_HEIGHT_DP * density);
        } else if (LoxyLauncherSettings.NAV_PILL_THIN.equals(pill)) {
            targetHeight = Math.max(1, Math.round(LOXY_THIN_HEIGHT_DP * density));
        } else if (LoxyLauncherSettings.NAV_PILL_LONG.equals(pill)) {
            targetWidth = getLoxyLongHandleWidth(activity, density);
        }
        boolean hidden = LoxyLauncherSettings.NAV_PILL_HIDDEN.equals(pill);
        mLoxyPill = pill;

        if (mLoxyWidthSpring == null) {
            mLoxyWidthSpring = new LoxySpringValue(mLoxyHandleWidth, LoxyDesign.SPRING,
                    (value, velocity, settled) -> onLoxyHandleSizeUpdate(
                            Math.round(value), mLoxyHandleHeight, settled));
        }
        if (mLoxyHeightSpring == null) {
            mLoxyHeightSpring = new LoxySpringValue(mLoxyHandleHeight, LoxyDesign.SPRING,
                    (value, velocity, settled) -> onLoxyHandleSizeUpdate(
                            mLoxyHandleWidth, Math.round(value), settled));
        }
        if (mLoxyAlphaSpring == null) {
            mLoxyAlphaSpring = new LoxySpringValue(1f, LoxyDesign.SPRING,
                    (value, velocity, settled) -> mStashedHandleView.setTransitionAlpha(
                            Math.max(0f, Math.min(1f, value))));
        }
        if (animate) {
            if (targetWidth != mLoxyHandleWidth) {
                mLoxyWidthSpring.animateTo(targetWidth);
            }
            if (targetHeight != mLoxyHandleHeight) {
                mLoxyHeightSpring.animateTo(targetHeight);
            }
            mLoxyAlphaSpring.animateTo(hidden ? 0f : 1f);
        } else {
            mLoxyWidthSpring.snapTo(targetWidth);
            mLoxyHeightSpring.snapTo(targetHeight);
            mLoxyAlphaSpring.snapTo(hidden ? 0f : 1f);
        }
        if (hidden != mLoxyPillHidden) {
            mLoxyPillHidden = hidden;
            updateSamplingState();
        }
    }

    /** Loxy: "long" handle width, never narrower than AOSP nor wider than the screen margins. */
    private int getLoxyLongHandleWidth(TaskbarActivityContext activity, float density) {
        int available = mStashedHandleView.getWidth();
        if (available <= 0) {
            available = activity.getDeviceProfile().getDeviceProperties().getWidthPx();
        }
        int margins = 2 * Math.round(LoxyDesign.PAGE_MARGIN * density);
        int width = Math.min(Math.round(LOXY_LONG_WIDTH_DP * density), available - margins);
        return Math.max(mStashedHandleWidth, width);
    }

    private void onLoxyHandleSizeUpdate(int width, int height, boolean settled) {
        width = Math.max(1, width);
        height = Math.max(1, height);
        if (width != mLoxyHandleWidth || height != mLoxyHandleHeight) {
            mLoxyHandleWidth = width;
            mLoxyHandleHeight = height;
            mStashedHandleView.invalidateOutline();
        }
        if (settled) {
            // Re-sample the luma below the final handle bounds.
            updateSamplingState();
        }
    }

    protected void updateStashedHandleHintScale() {
        mStashedHandleView.setScaleX(mTaskbarStashedHandleHintScale.value);
        mStashedHandleView.setScaleY(mTaskbarStashedHandleHintScale.value);
    }

    /**
     * Sets the translation of the stashed handle during the swipe up gesture.
     */
    public void setTranslationYForSwipe(float transY) {
        mTranslationYForSwipe = transY;
        updateTranslationY();
    }

    /**
     * Sets the translation of the stashed handle during the spring on stash animation.
     */
    protected void setTranslationYForStash(float transY) {
        mTranslationYForStash = transY;
        updateTranslationY();
    }

    private void updateTranslationY() {
        float pull = 0f;
        if (mLoxyPullY != null) {
            pull = mLoxyPullY.value() * mStashedHandleView.getResources().getDisplayMetrics()
                    .density;
        }
        mStashedHandleView.setTranslationY(mTranslationYForSwipe + mTranslationYForStash + pull);
    }

    /**
     * Loxy: the finger that went down on the gesture area is now ({@code dx}, {@code dy}) px away
     * from where it started. May be called on any thread.
     */
    public void loxyPullHandle(float dx, float dy) {
        getTaskbarUiThread().execute(() -> {
            TaskbarActivityContext activity = mActivityRef.get();
            if (mLoxyDestroyed || activity == null || !activity.isPhoneGestureNavMode()) {
                return;
            }
            final float density = activity.getResources().getDisplayMetrics().density;
            if (mLoxyPullX == null) {
                mLoxyPullX = new LoxySpringValue(0f, LOXY_PULL_FOLLOW,
                        (value, velocity, settled) -> mStashedHandleView.setTranslationX(
                                value * density));
                mLoxyPullY = new LoxySpringValue(0f, LOXY_PULL_FOLLOW,
                        (value, velocity, settled) -> updateTranslationY());
            }
            mLoxyPullX.setSpring(LOXY_PULL_FOLLOW);
            mLoxyPullY.setSpring(LOXY_PULL_FOLLOW);
            mLoxyPullX.animateTo(loxyRubberBand(dx / density, LOXY_PULL_MAX_X_DP));
            // Below its resting place there is only the edge of the screen.
            mLoxyPullY.animateTo(loxyRubberBand(Math.min(0f, dy / density), LOXY_PULL_MAX_Y_DP));
        });
    }

    /** Loxy: the finger left the screen; the handle springs home with the speed it had. */
    public void loxyReleaseHandle() {
        getTaskbarUiThread().execute(() -> {
            if (mLoxyDestroyed || mLoxyPullX == null) {
                return;
            }
            mLoxyPullX.setSpring(LOXY_PULL_RELEASE);
            mLoxyPullY.setSpring(LOXY_PULL_RELEASE);
            mLoxyPullX.animateTo(0f);
            mLoxyPullY.animateTo(0f);
        });
    }

    /** Follows {@code distance} at first, then ever less; approaches {@code max}. */
    private static float loxyRubberBand(float distance, float max) {
        final float pulled = Math.abs(distance) * LOXY_PULL_GAIN;
        return Math.signum(distance) * max * (1f - 1f / (pulled / max + 1f));
    }

    /**
     * Should be called when the home button is disabled, so we can hide this handle as well.
     */
    public void setIsHomeButtonDisabled(boolean homeDisabled) {
        mTaskbarStashedHandleAlpha.get(ALPHA_INDEX_HOME_DISABLED).setValue(
                homeDisabled ? 0 : 1);
    }

    public void updateStateForSysuiFlags(@SystemUiStateFlags long systemUiStateFlags) {
        mTaskbarHidden = (systemUiStateFlags & SYSUI_STATE_NAV_BAR_HIDDEN) != 0;
        updateRegionSamplingWindowVisibility();
    }

    private void updateRegionSamplingWindowVisibility() {
        if (mRegionSamplingHelper != null) {
            mRegionSamplingHelper.setWindowVisible(shouldSample() && !mTaskbarHidden);
        }
    }

    public boolean isStashedHandleVisible() {
        return mStashedHandleView.getVisibility() == View.VISIBLE;
    }

    /**
     * Updates stash handle's color for connected displays.
     * TODO: b/441128583 - Remove this when framework limitation of luma sampling is fixed.
     **/
    void updateHandleColorOnConnectedDisplay() {
        TaskbarActivityContext activity = mActivityRef.get();
        if (activity == null || activity.isPrimaryDisplay()) {
            return;
        }

        boolean isRegionDark = mPrefs.get(STASHED_HANDLE_REGION_IS_DARK);
        TopTaskTracker.CachedTaskInfo cachedTopTaskInfo =
                TopTaskTracker.INSTANCE.get(activity).getCachedTopTask(
                        /* filterOnlyVisibleRecents= */ true, activity.getDisplayId());
        TaskInfo topTaskInfo = cachedTopTaskInfo.getLegacyBaseTask();
        if (topTaskInfo != null && topTaskInfo.taskDescription != null) {
            int appearance = topTaskInfo.taskDescription.getSystemBarsAppearance();
            isRegionDark = (appearance & APPEARANCE_LIGHT_NAVIGATION_BARS)
                    != APPEARANCE_LIGHT_NAVIGATION_BARS;
        }

        mStashedHandleView.updateHandleColor(isRegionDark, /* animate= */ false);
    }

    @Override
    public void dumpLogs(String prefix, PrintWriter pw) {
        pw.println(prefix + "StashedHandleViewController:");

        pw.println(prefix + "\tisStashedHandleVisible=" + isStashedHandleVisible());
        pw.println(prefix + "\tmStashedHandleWidth=" + mStashedHandleWidth);
        pw.println(prefix + "\tmStashedHandleHeight=" + mStashedHandleHeight);
        pw.println(prefix + "\tmLoxyPill=" + mLoxyPill
                + " size=" + mLoxyHandleWidth + "x" + mLoxyHandleHeight);
        if (mRegionSamplingHelper != null) {
            mRegionSamplingHelper.dump(prefix, pw);
        }
    }

    @Override
    public void animateNavBarLongPress(boolean isTouchDown, boolean shrink, long durationMs) {
        float targetScale;
        if (isTouchDown) {
            targetScale = shrink ? SCALE_TOUCH_ANIMATION_SHRINK : SCALE_TOUCH_ANIMATION_EXPAND;
        } else {
            targetScale = 1f;
        }
        mStashedHandleView.animateScale(targetScale, durationMs);
    }

    @Override
    public boolean isNavHandleStashedTaskbar() {
        return true;
    }

    @Override
    public boolean canNavHandleBeLongPressed() {
        return isStashedHandleVisible();
    }

    @Override
    public int getNavHandleWidth(Context context) {
        // Loxy: report the drawn width (loxy_nav_pill "long" is wider than AOSP).
        return mLoxyHandleWidth > 0 ? mLoxyHandleWidth : mStashedHandleWidth;
    }

    @Override
    public Rect getBoundsOnScreen() {
        return mStashedHandleView.getSampledRegion();
    }
}
