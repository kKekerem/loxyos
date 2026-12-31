/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.icons.BitmapInfo;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.icons.FastBitmapDrawableDelegate;
import com.android.launcher3.icons.FastBitmapDrawableDelegate.DelegateFactory;
import com.android.launcher3.icons.IconShape;
import com.loxy.common.LoxyDesign;
import com.loxy.common.LoxyGlassShader;
import com.loxy.common.LoxySpringValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Live (draw time) Loxy glass icon: the clear modes and a tilt above zero
 * (LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §1.4). The layers of the icon stay apart and are drawn
 * with the shared AGSL glass program every time the icon is recorded:
 * <ul>
 *   <li>the body of a clear icon is the system's glass, one object for all clear icons of a page
 *       ({@link LoxyIconGlass}): the icon draws its glyph alone. Away from a page's glass it stands
 *       on a thin plain plate;</li>
 *   <li>the tilt moves the foreground over the background (parallax) and turns the edge light
 *       (shimmer) with two springs driven by the accelerometer;</li>
 *   <li>the live glass values (light, refraction, frost...) apply without rebuilding the icon
 *       cache: a style change only redraws these icons.</li>
 * </ul>
 * Weak GPUs (quality tier 2+) and devices without RuntimeShader draw the Canvas fallback: no
 * refraction, dispersion or tilt.
 */
public final class LoxyLayeredIconDrawable {

    private static final String TAG = "LoxyLayeredIcon";

    /** Spring of the tilt parallax {stiffness, damping ratio}: soft, slightly under damped. */
    private static final float[] TILT_SPRING = {220f, 0.78f};
    /** Foreground travel at full tilt, share of the content size. */
    private static final float TILT_TRAVEL = 0.05f;
    /**
     * Smallest tilt change that moves the springs (0.04 = ~0.3 px of travel on a home icon).
     * Accelerometer noise moved the target ~0.02 every sample, so the springs never settled and
     * the home screen redrew at 60 fps whenever it was visible; the launcher RenderThread then
     * waited 11 ms per frame for a buffer and app launch frames came late (12 Nov, 17th build).
     */
    private static final float TILT_DEADBAND = 0.04f;
    /** Low pass of the accelerometer before the dead band (share of each new sample). */
    private static final float TILT_SMOOTHING = 0.3f;
    /** Light rotation at full tilt (radians). */
    private static final float TILT_SHIMMER = 0.55f;

    private LoxyLayeredIconDrawable() { }

    /** Starts the shared live state (style observer, backdrop listener). Idempotent. */
    public static void ensureLiveUpdates(@NonNull Context context) {
        LiveState.get(context);
    }

    /** No window is in flight any more: the icons take the light they missed meanwhile. */
    static void onFlightsOver() {
        LiveState s = LiveState.peek();
        if (s != null && s.mMissed) s.invalidateVisible();
    }

    /** What the glass of the clear icons is dyed with in the look in use; 0 = no clear look. */
    static int clearTint() {
        LiveState s = LiveState.peek();
        LoxyIconStyle.Resolved r = s == null ? null : s.resolved();
        return r == null || !r.style.params.isClearMode() ? 0
                : LoxyDesign.withAlpha(r.clearTint | 0xFF000000, r.clearTintAmount);
    }

    /**
     * The glyph of the clear icon {@code host} shows: on the wallpaper as the wallpaper needs it, on a sheet of the
     * launcher's own (the app list, an open folder) as the theme does.
     */
    static int clearInk(@NonNull FastBitmapDrawable host, @NonNull LoxyIconStyle.Resolved r) {
        if (LoxyGlassShader.MODE_CLEAR_LIGHT.equals(r.style.params.mode)
                && host.getCallback() instanceof com.android.launcher3.BubbleTextView v) {
            int where = v.getIconDisplay();
            if (where != com.android.launcher3.BubbleTextView.DISPLAY_WORKSPACE
                    && where != com.android.launcher3.BubbleTextView.DISPLAY_TASKBAR) {
                return r.night ? Color.WHITE : LoxyIconStyle.CLEAR_INK_DARK;
            }
        }
        return r.clearInk;
    }

    /** What a live face is drawn in on a clear plate, see {@link #clearInk(FastBitmapDrawable, LoxyIconStyle.Resolved)}. */
    static int clearInk(@NonNull FastBitmapDrawable host) {
        LiveState s = LiveState.peek();
        LoxyIconStyle.Resolved r = s == null ? null : s.resolved();
        return r == null ? Color.WHITE : clearInk(host, r);
    }

    // ------------------------------------------------------------------ factory

    /** Delegate factory stored in the icon's BitmapInfo; keeps no per-view state. */
    static final class Factory implements DelegateFactory {
        private final LoxyGlassIconRenderer.Layers mLayers;
        private final LoxyGlassIconRenderer.ShapeSpec mShape;

        Factory(@NonNull LoxyGlassIconRenderer.Layers layers,
                @NonNull LoxyGlassIconRenderer.ShapeSpec shape) {
            mLayers = layers;
            mShape = shape;
        }

        @NonNull
        @Override
        public FastBitmapDrawableDelegate newDelegate(@NonNull BitmapInfo bitmapInfo,
                @NonNull IconShape iconShape, @NonNull Paint paint,
                @NonNull FastBitmapDrawable host) {
            LiveState state = LiveState.peek();
            if (state == null) {
                // The controller always starts the live state first; be safe anyway.
                return FastBitmapDrawableDelegate.SimpleDrawableDelegate.INSTANCE;
            }
            return new Delegate(state, mLayers, mShape, host);
        }
    }

    // ------------------------------------------------------------------ delegate

    /** Draws one live glass icon. */
    static final class Delegate implements FastBitmapDrawableDelegate, LoxyIconGlass.Body {
        private final LiveState mState;
        private final LoxyGlassIconRenderer.Layers mLayers;
        private final LoxyGlassIconRenderer.ShapeSpec mShape;
        private final FastBitmapDrawable mHost;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        @Nullable private LoxyGlassIconRenderer.LayerShaders mShaders;
        @Nullable private Path mShapePath;
        private int mAlpha = 255;
        private boolean mVisible;
        @Nullable private ColorFilter mFilter;

        Delegate(LiveState state, LoxyGlassIconRenderer.Layers layers,
                LoxyGlassIconRenderer.ShapeSpec shape, FastBitmapDrawable host) {
            mState = state;
            mLayers = layers;
            mShape = shape;
            mHost = host;
            state.register(this);
        }

        void invalidate() {
            mHost.invalidateSelf();
        }

        boolean isVisible() {
            return mVisible;
        }

        @Override
        public void drawContent(@NonNull BitmapInfo info, @NonNull IconShape iconShape,
                @NonNull Canvas canvas, @NonNull Rect bounds, @NonNull Paint paint) {
            if (bounds.isEmpty()) {
                return;
            }
            LoxyIconStyle.Resolved r = mState.resolved();
            LoxyGlassShader.Params p = r.style.params;
            int size = mLayers.size;
            float area = LoxyGlassIconRenderer.AREA;

            boolean clear = p.isClearMode();
            if (!clear) canvas.drawBitmap(iconShape.shadowLayer, null, bounds, paint);

            float tilt = p.tiltEffective();
            float fgDx = 0f;
            float fgDy = 0f;
            float shimmer = 0f;
            if (tilt > 0f) {
                fgDx = mState.tiltX() * tilt * TILT_TRAVEL * size;
                fgDy = mState.tiltY() * tilt * TILT_TRAVEL * size;
                shimmer = mState.tiltX() * tilt * TILT_SHIMMER;
            }

            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.scale(bounds.width() / (float) size, bounds.height() / (float) size);
            canvas.scale(area, area, size / 2f, size / 2f);
            if (!clear && !p.flat() && LoxyGlassShader.isSupported() && !p.lowTier()) {
                drawWithShader(canvas, r, p, size, bounds.width() * area, shimmer, fgDx, fgDy);
            } else {
                if (mShapePath == null) {
                    mShapePath = mShape.pathFor(size);
                }
                if (clear) {
                    LoxyGlassIconRenderer.drawClear(canvas, mLayers, r, p, mShapePath,
                            !LoxyIconGlass.holds(hostView()), clearInk(mHost, r), fgDx, fgDy, mAlpha, mFilter);
                } else {
                    LoxyGlassIconRenderer.drawFallback(canvas, mLayers, r, p, mShapePath, fgDx, fgDy,
                            mAlpha);
                }
            }
            canvas.restoreToCount(save);
        }

        @TargetApi(Build.VERSION_CODES.TIRAMISU)
        private void drawWithShader(Canvas canvas, LoxyIconStyle.Resolved r,
                LoxyGlassShader.Params p, int size, float drawnPx, float shimmer, float fgDx,
                float fgDy) {
            if (mShaders == null) {
                mShaders = new LoxyGlassIconRenderer.LayerShaders(mLayers);
            }
            mPaint.setAlpha(mAlpha);
            LoxyGlassShader.Program program = mState.program();
            float pxSize = size / Math.max(1f, drawnPx);
            LoxyGlassIconRenderer.drawShader(canvas, program, mPaint, mLayers, mShaders, r, p,
                    mShape, pxSize, shimmer, fgDx, fgDy);
        }

        @Nullable
        private View hostView() {
            Object cb = mHost.getCallback();
            return cb instanceof View ? (View) cb : null;
        }

        @Override
        public boolean hasGlassBody() {
            return mState.resolved().style.params.isClearMode();
        }

        @Override
        public void setAlpha(int alpha) {
            mAlpha = alpha;
        }

        @Override
        public void updateFilter(@Nullable ColorFilter filter) {
            mFilter = filter;
            mPaint.setColorFilter(filter);
        }

        @Override
        public void onVisibilityChanged(boolean isVisible) {
            if (mVisible != isVisible) {
                mVisible = isVisible;
                mState.onVisibilityChanged();
            }
        }

        @Override
        public boolean isThemed() {
            return mState.resolved().style.params.usesGlyph();
        }

        @Override
        public int getIconColor(@NonNull BitmapInfo info) {
            LoxyGlassShader.Params p = mState.resolved().style.params;
            if (p.isClearMode()) {
                return clearInk(mHost, mState.resolved());
            }
            return Color.alpha(mLayers.fgAverage) != 0 && p.usesGlyph() ? mLayers.fgAverage
                    : FastBitmapDrawableDelegate.super.getIconColor(info);
        }
    }

    // ------------------------------------------------------------------ shared live state

    /**
     * Process wide state of the live icons: the current style (live values), the shared
     * program, the tilt springs and the registry used for redraws.
     */
    static final class LiveState implements SensorEventListener {
        private static volatile LiveState sInstance;

        static LiveState get(Context context) {
            LiveState s = sInstance;
            if (s == null) {
                synchronized (LiveState.class) {
                    s = sInstance;
                    if (s == null) {
                        Context app = context.getApplicationContext();
                        s = new LiveState(app != null ? app : context);
                        sInstance = s;
                    }
                }
            }
            return s;
        }

        @Nullable
        static LiveState peek() {
            return sInstance;
        }

        private final Context mContext;
        private final Handler mMain = new Handler(Looper.getMainLooper());
        /** Every live delegate, weakly held. Main thread only. */
        private final Set<Delegate> mDelegates =
                Collections.newSetFromMap(new WeakHashMap<>());
        private volatile LoxyIconStyle.Resolved mResolved;
        @Nullable private LoxyGlassShader.Program mProgram;

        private final LoxySpringValue mTiltX;
        private final LoxySpringValue mTiltY;
        private boolean mSensorOn;
        private float mBaseX = Float.NaN;
        private float mBaseY = Float.NaN;

        private LiveState(Context context) {
            mContext = context;
            mResolved = LoxyIconStyle.read(context.getContentResolver()).resolve(context);
            LoxySpringValue.Listener redraw = (value, velocity, settled) -> invalidateVisible();
            mTiltX = new LoxySpringValue(0f, TILT_SPRING, redraw);
            mTiltY = new LoxySpringValue(0f, TILT_SPRING, redraw);
            LoxyLauncherSettings.get(context).addListener(key -> {
                if (LoxyIconStyle.isStyleKey(key)
                        || com.loxy.common.LoxyKeys.ACCENT_COLOR.equals(key)
                        || com.loxy.common.LoxyKeys.THEME_MODE.equals(key)) {
                    refreshStyle();
                }
            });
            // the clear icons are light or dark with the wallpaper
            mMain.post(() -> {
                try {
                    com.android.launcher3.util.WallpaperColorHints.get(context).registerOnColorHintsChangedListener(
                            hints -> {
                                refreshStyle();
                                LoxyLiveIcons.invalidateColors();
                            });
                } catch (RuntimeException e) {
                    Log.w(TAG, "The wallpaper's colours are not followed", e);
                }
            });
        }

        LoxyIconStyle.Resolved resolved() {
            return mResolved;
        }

        float tiltX() {
            return mTiltX.value();
        }

        float tiltY() {
            return mTiltY.value();
        }

        @TargetApi(Build.VERSION_CODES.TIRAMISU)
        LoxyGlassShader.Program program() {
            if (mProgram == null) {
                mProgram = new LoxyGlassShader.Program();
            }
            return mProgram;
        }

        /** Re-reads the style (live values) and redraws every live icon. */
        void refreshStyle() {
            try {
                mResolved = LoxyIconStyle.read(mContext.getContentResolver()).resolve(mContext);
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to read the icon style", e);
            }
            updateSensor();
            invalidateAll();
        }

        void register(Delegate d) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                mDelegates.add(d);
            } else {
                mMain.post(() -> mDelegates.add(d));
            }
        }

        void onVisibilityChanged() {
            updateSensor();
        }

        private void invalidateAll() {
            for (Delegate d : new ArrayList<>(mDelegates)) {
                d.invalidate();
            }
        }

        /** The light moved while a window was in flight (item 356.8). */
        private boolean mMissed;

        private void invalidateVisible() {
            // Behind a flying window the home screen is one picture. Redrawn for the light, it
            // cost every icon and every name in each frame of the opening.
            mMissed = LoxyLiveIcons.isStill();
            if (mMissed) return;
            for (Delegate d : new ArrayList<>(mDelegates)) {
                if (d.isVisible()) {
                    d.invalidate();
                }
            }
        }

        private boolean anyVisible() {
            for (Delegate d : mDelegates) {
                if (d.isVisible()) {
                    return true;
                }
            }
            return false;
        }

        /** The accelerometer runs only while a tilting live icon is on screen. */
        private void updateSensor() {
            boolean want = mResolved.style.params.tiltEffective() > 0f && anyVisible();
            if (want == mSensorOn) {
                return;
            }
            SensorManager sm = mContext.getSystemService(SensorManager.class);
            Sensor accel = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (want && accel != null) {
                mBaseX = Float.NaN;
                mBaseY = Float.NaN;
                mSensorOn = sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI,
                        mMain);
            } else if (!want && sm != null) {
                sm.unregisterListener(this);
                mSensorOn = false;
                mTiltX.animateTo(0f);
                mTiltY.animateTo(0f);
            }
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            float rx = event.values[0] / SensorManager.GRAVITY_EARTH;
            float ry = event.values[1] / SensorManager.GRAVITY_EARTH;
            if (Float.isNaN(mBaseX)) {
                mBaseX = rx;
                mBaseY = ry;
                mGx = rx;
                mGy = ry;
                mTargetX = 0f;
                mTargetY = 0f;
            }
            mGx += (rx - mGx) * TILT_SMOOTHING;
            mGy += (ry - mGy) * TILT_SMOOTHING;
            // The rest pose follows slowly, so any holding angle settles back to the centre.
            mBaseX += (mGx - mBaseX) * 0.02f;
            mBaseY += (mGy - mBaseY) * 0.02f;
            float tx = clamp((mBaseX - mGx) * 2.5f);
            float ty = clamp((mGy - mBaseY) * 2.5f);
            // Only a visible change moves the springs; they settle and the icons stop redrawing.
            if (Math.abs(tx - mTargetX) >= TILT_DEADBAND) {
                mTargetX = Math.abs(tx) < TILT_DEADBAND ? 0f : tx;
                mTiltX.animateTo(mTargetX);
            }
            if (Math.abs(ty - mTargetY) >= TILT_DEADBAND) {
                mTargetY = Math.abs(ty) < TILT_DEADBAND ? 0f : ty;
                mTiltY.animateTo(mTargetY);
            }
        }

        /** Smoothed gravity and the last spring targets (dead band reference). */
        private float mGx;
        private float mGy;
        private float mTargetX;
        private float mTargetY;

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }

        private static float clamp(float v) {
            return Math.max(-1f, Math.min(1f, v));
        }
    }
}
