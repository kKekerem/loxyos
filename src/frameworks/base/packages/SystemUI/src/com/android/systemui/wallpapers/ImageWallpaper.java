/*
 * Copyright (C) 2009 The Android Open Source Project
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

package com.android.systemui.wallpapers;

import static android.app.WallpaperManager.FLAG_LOCK;
import static android.app.WallpaperManager.FLAG_SYSTEM;
import static android.app.WallpaperManager.SetWallpaperFlags;

import android.annotation.Nullable;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.hardware.display.DisplayManager.DisplayListener;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Trace;
import android.service.wallpaper.WallpaperService;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;

import androidx.annotation.NonNull;

import com.android.internal.annotations.VisibleForTesting;
import com.android.systemui.dagger.qualifiers.LongRunning;
import com.android.systemui.settings.UserTracker;
import com.android.systemui.util.concurrency.DelayableExecutor;
import com.android.systemui.utils.windowmanager.WindowManagerProvider;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.List;

import javax.inject.Inject;

/**
 * Default built-in wallpaper that simply shows a static image.
 */
@SuppressWarnings({"UnusedDeclaration"})
public class ImageWallpaper extends WallpaperService {

    private static final String TAG = ImageWallpaper.class.getSimpleName();
    private static final boolean DEBUG = false;

    // keep track of the number of pages of the launcher for local color extraction purposes
    private volatile int mPages = 1;
    private boolean mPagesComputed = false;

    private final UserTracker mUserTracker;
    private final WindowManagerProvider mWindowManagerProvider;

    // used to handle WallpaperService messages (e.g. DO_ATTACH, MSG_UPDATE_SURFACE)
    // and to receive WallpaperService callbacks (e.g. onCreateEngine, onSurfaceRedrawNeeded)
    private HandlerThread mWorker;

    // used for most tasks (call canvas.drawBitmap, load/unload the bitmap)
    @LongRunning
    private final DelayableExecutor mLongExecutor;

    // wait at least this duration before unloading the bitmap
    private static final int DELAY_UNLOAD_BITMAP = 2000;

    @Inject
    public ImageWallpaper(@LongRunning DelayableExecutor longExecutor, UserTracker userTracker,
            WindowManagerProvider windowManagerProvider) {
        super();
        mLongExecutor = longExecutor;
        mUserTracker = userTracker;
        mWindowManagerProvider = windowManagerProvider;
    }

    @Override
    public Looper onProvideEngineLooper() {
        // Receive messages on mWorker thread instead of SystemUI's main handler.
        // All other wallpapers have their own process, and they can receive messages on their own
        // main handler without any delay. But since ImageWallpaper lives in SystemUI, performance
        // of the image wallpaper could be negatively affected when SystemUI's main handler is busy.
        return mWorker != null ? mWorker.getLooper() : super.onProvideEngineLooper();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWorker = new HandlerThread(TAG);
        mWorker.start();
    }

    @Override
    public Engine onCreateEngine() {
        return new CanvasEngine();
    }

    class CanvasEngine extends WallpaperService.Engine implements DisplayListener {
        private WallpaperManager mWallpaperManager;
        private final ImageWallpaperColorExtractor mColorExtractor;
        private SurfaceHolder mSurfaceHolder;
        private boolean mDrawn = false;
        @VisibleForTesting
        static final int MIN_SURFACE_WIDTH = 128;
        @VisibleForTesting
        static final int MIN_SURFACE_HEIGHT = 128;
        private Bitmap mBitmap;
        private boolean mWideColorGamut = false;

        /*
         * Counter to unload the bitmap as soon as possible.
         * Before any bitmap operation, this is incremented.
         * After an operation completion, this is decremented (synchronously),
         * and if the count is 0, unload the bitmap
         */
        private int mBitmapUsages = 0;

        /**
         * Main lock for long operations (loading the bitmap or processing colors).
         */
        private final Object mLock = new Object();

        /**
         * Lock for SurfaceHolder operations. Should only be acquired after the main lock.
         */
        private final Object mSurfaceLock = new Object();

        CanvasEngine() {
            super();
            setFixedSizeAllowed(true);
            setShowForAllUsers(true);
            mColorExtractor = new ImageWallpaperColorExtractor(
                    mLongExecutor,
                    mLock,
                    new ImageWallpaperColorExtractor.ImageWallpaperColorExtractorCallback() {

                        @Override
                        public void onColorsProcessed() {
                            CanvasEngine.this.notifyColorsChanged();
                        }

                        @Override
                        public void onColorsProcessed(List<RectF> regions,
                                List<WallpaperColors> colors) {
                            CanvasEngine.this.onColorsProcessed(regions, colors);
                        }

                        @Override
                        public void onMiniBitmapUpdated() {
                            CanvasEngine.this.onMiniBitmapUpdated();
                        }

                        @Override
                        public void onActivated() {
                            setOffsetNotificationsEnabled(true);
                        }

                        @Override
                        public void onDeactivated() {
                            setOffsetNotificationsEnabled(false);
                        }
                    });

            // if the number of pages is already computed, transmit it to the color extractor
            if (mPagesComputed) {
                mColorExtractor.onPageChanged(mPages);
            }
        }

        @Override
        public void onCreate(SurfaceHolder surfaceHolder) {
            Trace.beginSection("ImageWallpaper.CanvasEngine#onCreate");
            if (DEBUG) {
                Log.d(TAG, "onCreate");
            }
            mWallpaperManager = getDisplayContext().getSystemService(WallpaperManager.class);
            mSurfaceHolder = surfaceHolder;
            Rect dimensions = mWallpaperManager.peekBitmapDimensionsAsUser(getSourceFlag(), true,
                    mUserTracker.getUserId());
            int width = Math.max(MIN_SURFACE_WIDTH, dimensions.width());
            int height = Math.max(MIN_SURFACE_HEIGHT, dimensions.height());
            mSurfaceHolder.setFixedSize(width, height);

            getDisplayContext().getSystemService(DisplayManager.class)
                    .registerDisplayListener(this, null);
            getDisplaySizeAndUpdateColorExtractor();
            loxyRegisterObserver();
            com.loxy.common.LoxyWallPace.watch(mLoxyPaced, true);
            Trace.endSection();
        }

        @Override
        public void onDestroy() {
            mLoxyVisible = false;
            com.loxy.common.LoxyWallPace.watch(mLoxyPaced, false);
            mLoxyHandler.post(() -> loxyStop(true));
            mLoxyThread.quitSafely();
            Context context = getDisplayContext();
            if (context != null) {
                DisplayManager displayManager = context.getSystemService(DisplayManager.class);
                if (displayManager != null) displayManager.unregisterDisplayListener(this);
            }
            mColorExtractor.cleanUp();
        }

        @Override
        public boolean shouldZoomOutWallpaper() {
            return true;
        }

        // ------------------------------------------------------------------ Loxy weather
        // Rain / rain on the window / snow / fog over the still wallpaper, home and lock screen (Settings > Loxy UI >
        // Wallpaper > Weather, loxy_wall_effect). While an effect is on, a screen-sized copy of
        // the picture is kept and redrawn with the particles on every frame the wallpaper is
        // visible; with no effect the wallpaper stays a single still frame as in AOSP.
        //
        // 22 Dec (item 306): the springs, the sensor and every frame live on their own thread.
        // On SystemUI's main thread the picture stopped whenever the status bar, the shade or a
        // notification had work to do, which looked like a choppy slide. Only the thread below
        // touches the loop state; the other threads set the volatile inputs and post to it.
        private volatile com.loxy.drawing.weather.WeatherPainter mLoxyWeather;
        private volatile Bitmap mLoxyFrame;
        private volatile boolean mLoxyVisible;
        private volatile boolean mLoxyLoading;
        private long mLoxyLastFrame;
        /** Seconds the weather has been running; it stands still while nobody sees it. */
        private float mLoxyTime;
        /** Pixels of the surface in a dp of the screen. */
        private float mLoxyUnit = 1f;
        private final android.graphics.RectF mLoxyArea = new android.graphics.RectF();
        private android.database.ContentObserver mLoxyObserver;
        private final android.os.Handler mLoxyMain =
                new android.os.Handler(Looper.getMainLooper());
        private final android.os.HandlerThread mLoxyThread = new android.os.HandlerThread(
                "LoxyWallpaper", android.os.Process.THREAD_PRIORITY_DISPLAY);
        private final android.os.Handler mLoxyHandler;
        {
            mLoxyThread.start();
            mLoxyHandler = new android.os.Handler(mLoxyThread.getLooper());
        }
        /** Without a filter the picture could only move by whole pixels: the slide ticked. */
        private final android.graphics.Paint mLoxyPaint =
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        private final android.view.Choreographer.FrameCallback mLoxyTick = this::loxyDoFrame;

        // ------------------------------------------------------------------ Loxy tilt
        // User, 11 Nov: tilting the phone left / right moves the still wallpaper too (the tilt
        // parallax only existed in the Loxy parallax live wallpaper). The picture is drawn a
        // little zoomed and slides behind the screen with a spring; the game rotation vector
        // (gyro + accelerometer) is listened to only while the wallpaper is visible.
        private static final String LOXY_TILT_KEY = "loxy_wall_tilt";
        private static final String LOXY_EFFECT_KEY = "loxy_wall_effect";
        /** Zoom over the screen so the edges never show while the picture slides. */
        private static final float LOXY_TILT_ZOOM = 1.07f;
        /** Smallest tilt target change (in units of the full slide) that moves the picture. */
        private static final float LOXY_TILT_DEAD_BAND = 0.012f;
        /** Fog drifts slowly: every other vsync is enough. Whatever falls gets every one. */
        private static final long LOXY_FOG_FRAME_DELAY_MS = 16L;
        /**
         * Wallpaper zoom-out above which the weather and tilt pause (the shade is moving or an
         * app opens / closes). This engine runs in SystemUI and shares its RenderThread: each
         * wallpaper frame waited for a buffer there and delayed the shade's frames (perfetto,
         * 12 Nov). The picture holds its last frame meanwhile.
         */
        private static final float LOXY_ZOOM_PAUSE = 0.001f;
        private volatile float mLoxyZoom;
        /** Tilt (rad) that moves the picture by its full range. */
        private static final float LOXY_TILT_MAX_ANGLE = 0.30f;
        /**
         * Spring of the slide: critically damped, it follows the hand without overshooting the
         * sensor's noise. Solved exactly for each step, so a late frame lands where the picture
         * belongs instead of falling behind.
         */
        private static final float LOXY_TILT_STIFFNESS = 180f;
        /** 100 Hz: the 50 Hz "game" rate beat against the 60 Hz display. */
        private static final int LOXY_TILT_PERIOD_US = 10_000;
        private android.hardware.SensorManager mLoxySensors;
        private boolean mLoxyTiltListening;
        private float mLoxyRefPitch = Float.NaN;
        private float mLoxyRefRoll = Float.NaN;
        /** Target and current offset (-1..1 of the range) and velocity, x and y. */
        private final float[] mLoxyTiltTarget = new float[2];
        private final float[] mLoxyTiltPos = new float[2];
        private final float[] mLoxyTiltVel = new float[2];
        private final float[] mLoxyRot = new float[9];
        private final float[] mLoxyOri = new float[3];
        private final android.hardware.SensorEventListener mLoxyTiltListener =
                new android.hardware.SensorEventListener() {
            @Override
            public void onSensorChanged(android.hardware.SensorEvent e) {
                android.hardware.SensorManager.getRotationMatrixFromVector(mLoxyRot, e.values);
                android.hardware.SensorManager.getOrientation(mLoxyRot, mLoxyOri);
                float pitch = mLoxyOri[1];
                float roll = mLoxyOri[2];
                if (Float.isNaN(mLoxyRefPitch)) {
                    mLoxyRefPitch = pitch;
                    mLoxyRefRoll = roll;
                }
                // The reference slowly follows the hand: any way of holding it is "centre".
                mLoxyRefPitch += (pitch - mLoxyRefPitch) * 0.015f;
                mLoxyRefRoll += (roll - mLoxyRefRoll) * 0.015f;
                float tx = clampUnit((roll - mLoxyRefRoll) / LOXY_TILT_MAX_ANGLE);
                float ty = clampUnit((pitch - mLoxyRefPitch) / LOXY_TILT_MAX_ANGLE);
                // Loxy (12 Nov): a dead band below ~half a pixel of slide. Sensor noise and the
                // slow reference drift kept the spring moving, so the wallpaper redrew ~30 times
                // a second on a still phone (perfetto, 12 Nov).
                if (Math.abs(tx - mLoxyTiltTarget[0]) < LOXY_TILT_DEAD_BAND
                        && Math.abs(ty - mLoxyTiltTarget[1]) < LOXY_TILT_DEAD_BAND) {
                    return;
                }
                mLoxyTiltTarget[0] = tx;
                mLoxyTiltTarget[1] = ty;
                if (mLoxyVisible && mLoxyFrame != null && mLoxyZoom <= LOXY_ZOOM_PAUSE) {
                    android.view.Choreographer.getInstance().removeFrameCallback(mLoxyTick);
                    android.view.Choreographer.getInstance().postFrameCallback(mLoxyTick);
                }
            }

            @Override
            public void onAccuracyChanged(android.hardware.Sensor sensor, int accuracy) { }
        };

        private float clampUnit(float v) {
            return Math.max(-1f, Math.min(1f, v));
        }

        private boolean loxyTiltOn() {
            Context c = getDisplayContext();
            if (c == null) return false;
            return android.provider.Settings.Secure.getIntForUser(c.getContentResolver(),
                    LOXY_TILT_KEY, 1, mUserTracker.getUserId()) != 0;
        }

        /** Something animates the still wallpaper: weather and / or tilt. */
        private boolean loxyAnimated() {
            return com.loxy.drawing.weather.WeatherPainter.isActive(loxyEffect()) || loxyTiltOn()
                    || mLoxyParty != 0L;
        }

        // ------------------------------------------------------------------ Loxy: New Year's fireworks
        // Item 403.9: once, in the first hour of the year, as soon as the wallpaper is seen; at midnight itself if it is
        // being looked at. In the wallpaper and not over it, so that the glass clock bends their light.

        /** When they began (elapsed real time), 0 = there are none. */
        private volatile long mLoxyParty;
        private com.loxy.drawing.weather.FireworkPainter mLoxyFireworks;
        /** How bright the picture is, 0..1: over a bright one the night has to be deeper. */
        private float mLoxyBright;
        private final Runnable mLoxyMidnight = this::loxyParty;

        /** Begins the fireworks if they are due, or waits for midnight while somebody looks. */
        private void loxyParty() {
            mLoxyHandler.removeCallbacks(mLoxyMidnight);
            final Context c = getDisplayContext();
            if (c == null || !mLoxyVisible || mLoxyParty != 0L) return;
            // nobody watches the AOD: they wait until the phone is picked up
            if (!c.getSystemService(android.os.PowerManager.class).isInteractive()) return;
            final android.content.ContentResolver cr = c.getContentResolver();
            final int user = mUserTracker.getUserId();
            final long now = System.currentTimeMillis();
            final String seen = android.provider.Settings.Secure.getStringForUser(cr,
                    com.loxy.common.LoxyKeys.MOMENTS_YEAR, user);
            // asked for from the settings: whatever day it is
            final boolean asked = "show".equals(seen);
            if (!asked) {
                if (android.provider.Settings.Secure.getIntForUser(cr,
                        com.loxy.common.LoxyKeys.MOMENTS, 1, user) == 0) return;
                final long wait = com.loxy.common.LoxyDays.untilNewYear(now);
                if (wait >= 0L) mLoxyHandler.postDelayed(mLoxyMidnight, wait + 200L);
                if (!com.loxy.common.LoxyDays.newYear(now)
                        || String.valueOf(com.loxy.common.LoxyDays.year(now)).equals(seen)) return;
            }
            // remembered before it begins: the lock screen's and the home screen's wallpaper do not both play it
            android.provider.Settings.Secure.putStringForUser(cr, com.loxy.common.LoxyKeys.MOMENTS_YEAR,
                    String.valueOf(com.loxy.common.LoxyDays.year(now)), user);
            if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return;
            mLoxyFireworks = new com.loxy.drawing.weather.FireworkPainter();
            mLoxyParty = android.os.SystemClock.elapsedRealtime();
        }

        /** Seconds since the first rocket, -1 = no fireworks (any more). */
        private float loxyPartyTime() {
            if (mLoxyParty == 0L) return -1f;
            final float t = (android.os.SystemClock.elapsedRealtime() - mLoxyParty) / 1000f;
            if (t <= com.loxy.drawing.weather.FireworkPainter.LENGTH) return t;
            mLoxyParty = 0L;
            mLoxyFireworks = null;
            // the picture lies still again
            if (!loxyAnimated()) mLoxyHandler.post(() -> loxyStop(false));
            return -1f;
        }

        private void loxyTiltListen(boolean on) {
            if (on == mLoxyTiltListening) return;
            if (mLoxySensors == null) {
                Context c = getDisplayContext();
                if (c == null) return;
                mLoxySensors = c.getSystemService(android.hardware.SensorManager.class);
                if (mLoxySensors == null) return;
            }
            android.hardware.Sensor rv = mLoxySensors.getDefaultSensor(
                    android.hardware.Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (rv == null) return;
            if (on) {
                mLoxyRefPitch = Float.NaN;
                mLoxyTiltListening = mLoxySensors.registerListener(mLoxyTiltListener, rv,
                        LOXY_TILT_PERIOD_US, mLoxyHandler);
            } else {
                mLoxySensors.unregisterListener(mLoxyTiltListener);
                mLoxyTiltListening = false;
                mLoxyTiltTarget[0] = mLoxyTiltTarget[1] = 0f;
            }
        }

        /** Advances the slide springs; true while they still move. */
        private boolean loxyTiltStep(float dt) {
            boolean moving = false;
            final float w = (float) Math.sqrt(LOXY_TILT_STIFFNESS);
            final float decay = (float) Math.exp(-w * dt);
            for (int i = 0; i < 2; i++) {
                final float a = mLoxyTiltPos[i] - mLoxyTiltTarget[i];
                final float b = mLoxyTiltVel[i] + w * a;
                mLoxyTiltPos[i] = mLoxyTiltTarget[i] + (a + b * dt) * decay;
                mLoxyTiltVel[i] = (b - w * (a + b * dt)) * decay;
                if (Math.abs(mLoxyTiltVel[i]) > 0.002f
                        || Math.abs(mLoxyTiltTarget[i] - mLoxyTiltPos[i]) > 0.002f) {
                    moving = true;
                }
            }
            return moving;
        }

        private String loxyEffect() {
            Context c = getDisplayContext();
            if (c == null) return com.loxy.drawing.weather.WeatherPainter.NONE;
            if (android.provider.Settings.Secure.getIntForUser(c.getContentResolver(),
                    "loxy_quality_tier", 0, mUserTracker.getUserId()) >= 3) {
                return com.loxy.drawing.weather.WeatherPainter.NONE; // weak GPU: no animation
            }
            String e = android.provider.Settings.Secure.getStringForUser(c.getContentResolver(),
                    LOXY_EFFECT_KEY, mUserTracker.getUserId());
            return e == null ? com.loxy.drawing.weather.WeatherPainter.NONE : e;
        }

        private void loxyRegisterObserver() {
            Context c = getDisplayContext();
            if (c == null) return;
            mLoxyObserver = new android.database.ContentObserver(mLoxyHandler) {
                @Override
                public void onChange(boolean selfChange) {
                    loxyParty();
                    if (loxyAnimated()) {
                        loxyUpdateLoop();
                    } else {
                        loxyStop(false);
                    }
                }
            };
            c.getContentResolver().registerContentObserver(
                    android.provider.Settings.Secure.getUriFor(
                            LOXY_EFFECT_KEY), false, mLoxyObserver);
            c.getContentResolver().registerContentObserver(
                    android.provider.Settings.Secure.getUriFor(LOXY_TILT_KEY), false,
                    mLoxyObserver);
            c.getContentResolver().registerContentObserver(
                    android.provider.Settings.Secure.getUriFor(
                            com.loxy.common.LoxyKeys.MOMENTS_YEAR), false, mLoxyObserver);
        }

        /** Called with mSurfaceLock held, right after the picture was drawn. */
        private void loxyCaptureFrame(Bitmap bitmap, Rect dest) {
            mLoxyLoading = false;
            if (!loxyAnimated()) return;
            if (bitmap == null || bitmap.isRecycled() || dest.isEmpty()) return;
            try {
                Context c = getDisplayContext();
                int dw = c.getResources().getDisplayMetrics().widthPixels;
                int dh = c.getResources().getDisplayMetrics().heightPixels;
                // At least the screen's height in pixels: the visible part keeps about its
                // on-screen size (1.25 x the width alone stretched ~623 px over 1080).
                float k = Math.min(1f, Math.max(dw * 1.25f / dest.width(),
                        dh / (float) dest.height()));
                int w = Math.max(1, Math.round(dest.width() * k));
                int h = Math.max(1, Math.round(dest.height() * k));
                Bitmap copy = Bitmap.createScaledBitmap(bitmap, w, h, true);
                if (copy == bitmap) copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
                if (mLoxyFrame != null) mLoxyFrame.recycle();
                mLoxyFrame = copy;
                mLoxyDensity = c.getResources().getDisplayMetrics().density;
                mLoxyScreenWidth = dw;
                mLoxyScreenHeight = dh;
                mLoxyBright = loxyBright(copy);
                if (com.loxy.drawing.weather.WeatherPainter.isActive(loxyEffect())) loxyWeather(copy);
                else mLoxyWeather = null;
                if (dest.width() > copy.getWidth() * 1.05f) {
                    // Loxy (12 Nov): animate on a surface of the copy's size. The picture-sized
                    // surface (2341 x 3129 here) was redrawn up to 60 times a second and, being
                    // scaled, composited on the GPU every frame: SystemUI's RenderThread waited
                    // ~28 ms per frame for a buffer (perfetto, shade pull on the lock screen).
                    final int sw = copy.getWidth();
                    final int sh = copy.getHeight();
                    mLoxyMain.post(() -> {
                        if (mSurfaceHolder != null && loxyAnimated()) {
                            mLoxyAnimatedSize = true;
                            mSurfaceHolder.setFixedSize(sw, sh);
                        }
                    });
                }
            } catch (RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "Loxy weather: no frame copy", e);
                mLoxyFrame = null;
            }
            mLoxyHandler.post(this::loxyUpdateLoop);
        }

        private float mLoxyDensity = 1f;
        private int mLoxyScreenWidth = 1;
        private int mLoxyScreenHeight = 1;

        private static float loxyBright(Bitmap b) {
            final Bitmap small = Bitmap.createScaledBitmap(b, 12, 24, true);
            float sum = 0f;
            for (int y = 0; y < 24; y++) {
                for (int x = 0; x < 12; x++) sum += android.graphics.Color.luminance(small.getPixel(x, y));
            }
            if (small != b) small.recycle();
            return Math.min(1f, sum / (12 * 24) * 1.4f);
        }

        /** The painter for {@code frame}: it looks at the picture once, so only when weather is on. */
        private com.loxy.drawing.weather.WeatherPainter loxyWeather(Bitmap frame) {
            com.loxy.drawing.weather.WeatherPainter weather = new com.loxy.drawing.weather.WeatherPainter();
            weather.setPicture(frame);
            mLoxyWeather = weather;
            return weather;
        }

        /** The surface was shrunk for the animation (see loxyCaptureFrame). */
        private volatile boolean mLoxyAnimatedSize;

        /** Back to the picture-sized surface of a still wallpaper. */
        private void loxyRestoreSurfaceSize() {
            if (!mLoxyAnimatedSize || mSurfaceHolder == null || mWallpaperManager == null) return;
            mLoxyAnimatedSize = false;
            Rect dimensions = mWallpaperManager.peekBitmapDimensionsAsUser(getSourceFlag(), true,
                    mUserTracker.getUserId());
            mLoxyMain.post(() -> {
                if (mSurfaceHolder == null) return;
                mSurfaceHolder.setFixedSize(Math.max(MIN_SURFACE_WIDTH, dimensions.width()),
                        Math.max(MIN_SURFACE_HEIGHT, dimensions.height()));
            });
        }

        private void loxyUpdateLoop() {
            loxyParty();
            String effect = loxyEffect();
            boolean weather = com.loxy.drawing.weather.WeatherPainter.isActive(effect);
            boolean tilt = loxyTiltOn();
            loxyTiltListen(mLoxyVisible && tilt);
            if (!mLoxyVisible || (!weather && !tilt && mLoxyParty == 0L)) {
                android.view.Choreographer.getInstance().removeFrameCallback(mLoxyTick);
                return;
            }
            if (mLoxyFrame == null) {
                if (mLoxyLoading) return;
                mLoxyLoading = true;
                // The picture was unloaded after the first draw: load and draw it again, the
                // copy is taken in drawFrameOnCanvas.
                mLongExecutor.execute(() -> {
                    synchronized (mLock) {
                        mDrawn = false;
                        drawFrameInternal();
                    }
                });
                return;
            }
            mLoxyLastFrame = 0;
            android.view.Choreographer.getInstance().removeFrameCallback(mLoxyTick);
            android.view.Choreographer.getInstance().postFrameCallback(mLoxyTick);
        }

        private final android.graphics.RectF mLoxySeen = new android.graphics.RectF();

        /** The part of the surface that the screen shows when the picture is centred on it. */
        private void loxySeen(Rect dest) {
            final float k = Math.max(mLoxyScreenWidth / (float) dest.width(),
                    mLoxyScreenHeight / (float) dest.height());
            final float w = mLoxyScreenWidth / k / 2f;
            final float h = mLoxyScreenHeight / k / 2f;
            mLoxySeen.set(dest.exactCenterX() - w, dest.exactCenterY() - h,
                    dest.exactCenterX() + w, dest.exactCenterY() + h);
        }

        private int mLoxyDay;

        /** The picture is drawn through the weather's light: no second full screen of blending (356.4). */
        private void loxyDay(int color) {
            if (color == mLoxyDay) return;
            mLoxyDay = color;
            mLoxyPaint.setColorFilter(color == 0 ? null : new android.graphics.PorterDuffColorFilter(
                    color, android.graphics.PorterDuff.Mode.SRC_ATOP));
        }

        private void loxyDoFrame(long now) {
            if (!mLoxyVisible || mLoxyFrame == null) return;
            final int pace = com.loxy.common.LoxyWallPace.now();
            if (mLoxyZoom > LOXY_ZOOM_PAUSE || pace == com.loxy.common.LoxyWallPace.STILL) {
                mLoxyLastFrame = 0;
                return;
            }
            final String effect = loxyEffect();
            boolean weather = com.loxy.drawing.weather.WeatherPainter.isActive(effect);
            final float party = loxyPartyTime();
            float dt = mLoxyLastFrame == 0 ? 1f / 60f
                    : Math.min(0.1f, (now - mLoxyLastFrame) / 1e9f);
            mLoxyLastFrame = now;
            synchronized (mSurfaceLock) {
                final Bitmap frame = mLoxyFrame;
                if (mSurfaceHolder == null || frame == null) return;
                Surface surface = mSurfaceHolder.getSurface();
                Canvas canvas = null;
                try {
                    canvas = surface.lockHardwareCanvas();
                    Rect dest = mSurfaceHolder.getSurfaceFrame();
                    boolean tilt = mLoxyTiltListening;
                    boolean moving = tilt && loxyTiltStep(dt);
                    int save = canvas.save();
                    if (tilt) {
                        // Zoomed around the centre, shifted by the tilt within the zoom margin.
                        float rangeX = dest.width() * (LOXY_TILT_ZOOM - 1f) / 2f;
                        float rangeY = dest.height() * (LOXY_TILT_ZOOM - 1f) / 2f;
                        canvas.translate(mLoxyTiltPos[0] * rangeX, mLoxyTiltPos[1] * rangeY);
                        canvas.scale(LOXY_TILT_ZOOM, LOXY_TILT_ZOOM, dest.exactCenterX(),
                                dest.exactCenterY());
                        // The clock lays the picture's subject over its numerals (bulgu 331).
                        if (loxyOnLock()) {
                            com.loxy.common.LoxyWallMotion.tilt(
                                    mLoxyTiltPos[0] * (LOXY_TILT_ZOOM - 1f) / 2f,
                                    mLoxyTiltPos[1] * (LOXY_TILT_ZOOM - 1f) / 2f, LOXY_TILT_ZOOM);
                        }
                    } else if (loxyOnLock()) {
                        com.loxy.common.LoxyWallMotion.tilt(0f, 0f, 1f);
                    }
                    if (loxyOnLock()) {
                        com.loxy.common.LoxyWallMotion.surface(dest.width(), dest.height());
                    }
                    com.loxy.drawing.weather.WeatherPainter painter = weather ? mLoxyWeather : null;
                    if (weather && painter == null) painter = loxyWeather(frame);
                    loxyDay(painter == null ? 0 : painter.day(effect));
                    if (painter == null || !painter.covers(effect)) {
                        canvas.drawBitmap(frame, null, dest, mLoxyPaint);
                    }
                    if (weather) {
                        // Inside the tilt transform: the drops / flakes and the depth mask that
                        // keeps them on the objects move with the picture. Drawn after the
                        // restore, the rain stayed where the object had been (user, 12 Nov).
                        mLoxyTime += dt;
                        mLoxyArea.set(dest);
                        mLoxyUnit = mLoxyDensity / Math.max(1e-3f,
                                Math.max(mLoxyScreenWidth / (float) dest.width(),
                                        mLoxyScreenHeight / (float) dest.height()));
                        painter.setLean(tilt ? mLoxyTiltPos[0] : 0f);
                        painter.draw(canvas, mLoxyArea, mLoxyArea, effect, mLoxyTime, mLoxyUnit, true);
                    }
                    if (party >= 0f) {
                        mLoxyArea.set(dest);
                        final float unit = mLoxyDensity / Math.max(1e-3f,
                                Math.max(mLoxyScreenWidth / (float) dest.width(),
                                        mLoxyScreenHeight / (float) dest.height()));
                        canvas.drawColor(mLoxyFireworks.night(party, mLoxyBright),
                                android.graphics.BlendMode.MULTIPLY);
                        // the screen's part of the picture: the sides of a wide one are not seen
                        loxySeen(dest);
                        mLoxyFireworks.draw(canvas, mLoxySeen, party, unit, tilt ? mLoxyTiltPos[0] : 0f);
                    }
                    canvas.restoreToCount(save);
                    if (!weather && !moving && party < 0f) {
                        // At rest: no frames until the next sensor change.
                        mLoxyLastFrame = 0;
                        return;
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "Loxy weather frame failed", e);
                    return;
                } finally {
                    if (canvas != null) surface.unlockCanvasAndPost(canvas);
                }
            }
            if (pace != com.loxy.common.LoxyWallPace.HALF
                    && (!com.loxy.drawing.weather.WeatherPainter.FOG.equals(effect)
                    || (mLoxyTiltListening && loxyTiltMoving()))) {
                android.view.Choreographer.getInstance().postFrameCallback(mLoxyTick);
            } else {
                android.view.Choreographer.getInstance().postFrameCallbackDelayed(mLoxyTick,
                        LOXY_FOG_FRAME_DELAY_MS);
            }
        }

        /** Whether the tilt spring has not settled yet (no step taken). */
        private boolean loxyTiltMoving() {
            for (int i = 0; i < 2; i++) {
                if (Math.abs(mLoxyTiltVel[i]) > 0.002f
                        || Math.abs(mLoxyTiltTarget[i] - mLoxyTiltPos[i]) > 0.002f) {
                    return true;
                }
            }
            return false;
        }

        /** This engine shows the lock screen wallpaper (the glass clock samples it). */
        private boolean loxyOnLock() {
            return (getWallpaperFlags() & android.app.WallpaperManager.FLAG_LOCK) != 0;
        }

        /** Stops the weather; {@code destroying} = the engine goes away, else redraw still. */
        private void loxyStop(boolean destroying) {
            android.view.Choreographer.getInstance().removeFrameCallback(mLoxyTick);
            // The picture is drawn at rest again (item 117).
            if (loxyOnLock()) com.loxy.common.LoxyWallMotion.tilt(0f, 0f, 1f);
            loxyTiltListen(false);
            if (destroying && mLoxyObserver != null) {
                Context c = getDisplayContext();
                if (c != null) c.getContentResolver().unregisterContentObserver(mLoxyObserver);
                mLoxyObserver = null;
            }
            final boolean hadFrame;
            synchronized (mSurfaceLock) {
                hadFrame = mLoxyFrame != null;
                if (hadFrame) {
                    mLoxyFrame.recycle();
                    mLoxyFrame = null;
                }
                mLoxyWeather = null;
            }
            if (!destroying) loxyRestoreSurfaceSize();
            if (hadFrame && !destroying) {
                mLongExecutor.execute(() -> {
                    synchronized (mLock) {
                        mDrawn = false;
                        drawFrameInternal();
                    }
                });
            }
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            mLoxyVisible = visible;
            mLoxyHandler.post(this::loxyUpdateLoop);
        }

        /** Item 356.10: the home screen says how fast the weather may run while its windows and pages move. */
        @Override
        public android.os.Bundle onCommand(String action, int x, int y, int z, android.os.Bundle extras,
                boolean resultRequested) {
            if (com.loxy.common.LoxyWallPace.COMMAND.equals(action)) {
                com.loxy.common.LoxyWallPace.set(com.loxy.common.LoxyWallPace.HOME, x);
                return null;
            }
            return super.onCommand(action, x, y, z, extras, resultRequested);
        }

        /** The pace changed, on any thread: a loop that stopped goes on, a running one sees it at its next frame. */
        private final Runnable mLoxyPaced = () -> {
            if (com.loxy.common.LoxyWallPace.now() != com.loxy.common.LoxyWallPace.STILL) {
                mLoxyHandler.post(this::loxyUpdateLoop);
            }
        };

        @Override
        public void onZoomChanged(float zoom) {
            boolean wasPaused = mLoxyZoom > LOXY_ZOOM_PAUSE;
            mLoxyZoom = zoom;
            boolean paused = zoom > LOXY_ZOOM_PAUSE;
            if (paused == wasPaused) return;
            // A running loop stops by itself at the next frame (see loxyDoFrame).
            if (!paused) mLoxyHandler.post(this::loxyUpdateLoop);
        }

        @Override
        public boolean shouldWaitForEngineShown() {
            return true;
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            if (DEBUG) {
                Log.d(TAG, "onSurfaceChanged: width=" + width + ", height=" + height);
            }
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            if (DEBUG) {
                Log.i(TAG, "onSurfaceDestroyed");
            }
            synchronized (mSurfaceLock) {
                mSurfaceHolder = null;
            }
        }

        @Override
        public void onSurfaceCreated(SurfaceHolder holder) {
            if (DEBUG) {
                Log.i(TAG, "onSurfaceCreated");
            }
        }

        @Override
        public void onSurfaceRedrawNeeded(SurfaceHolder holder) {
            if (DEBUG) {
                Log.d(TAG, "onSurfaceRedrawNeeded");
            }
            drawFrame();
        }

        private void drawFrame() {
            mLongExecutor.execute(this::drawFrameSynchronized);
        }

        private void drawFrameSynchronized() {
            synchronized (mLock) {
                if (mDrawn) return;
                drawFrameInternal();
            }
        }

        private void drawFrameInternal() {
            // load the wallpaper if not already done
            if (!isBitmapLoaded()) {
                loadWallpaperAndDrawFrameInternal();
            } else {
                synchronized (mSurfaceLock) {
                    if (mSurfaceHolder == null) {
                        Log.i(TAG, "Surface released before the image could be drawn");
                        return;
                    }
                    mBitmapUsages++;
                    drawFrameOnCanvas(mBitmap);
                    reportEngineShown(false);
                    unloadBitmapIfNotUsedInternal();
                }
            }
        }

        @VisibleForTesting
        void drawFrameOnCanvas(Bitmap bitmap) {
            Trace.beginSection("ImageWallpaper.CanvasEngine#drawFrame");
            Surface surface = mSurfaceHolder.getSurface();
            Canvas canvas = null;
            try {
                canvas = mWideColorGamut
                        ? surface.lockHardwareWideColorGamutCanvas()
                        : surface.lockHardwareCanvas();
            } catch (IllegalStateException e) {
                Log.w(TAG, "Unable to lock canvas", e);
            }
            if (canvas != null) {
                Rect dest = mSurfaceHolder.getSurfaceFrame();
                try {
                    canvas.drawBitmap(bitmap, null, dest, null);
                    mDrawn = true;
                    if (loxyOnLock()) {
                        com.loxy.common.LoxyWallMotion.surface(dest.width(), dest.height());
                    }
                } finally {
                    surface.unlockCanvasAndPost(canvas);
                }
                loxyCaptureFrame(bitmap, dest);
            }
            Trace.endSection();
        }

        @VisibleForTesting
        boolean isBitmapLoaded() {
            return mBitmap != null && !mBitmap.isRecycled();
        }

        private void unloadBitmapIfNotUsed() {
            mLongExecutor.execute(this::unloadBitmapIfNotUsedSynchronized);
        }

        private void unloadBitmapIfNotUsedSynchronized() {
            synchronized (mLock) {
                unloadBitmapIfNotUsedInternal();
            }
        }

        private void unloadBitmapIfNotUsedInternal() {
            mBitmapUsages -= 1;
            if (mBitmapUsages <= 0) {
                mBitmapUsages = 0;
                unloadBitmapInternal();
            }
        }

        private void unloadBitmapInternal() {
            Trace.beginSection("ImageWallpaper.CanvasEngine#unloadBitmap");
            if (mBitmap != null) {
                mBitmap.recycle();
            }
            mBitmap = null;
            synchronized (mSurfaceLock) {
                if (mSurfaceHolder != null) mSurfaceHolder.getSurface().hwuiDestroy();
            }
            mWallpaperManager.forgetLoadedWallpaper();
            Trace.endSection();
        }

        private void loadWallpaperAndDrawFrameInternal() {
            Trace.beginSection("WPMS.ImageWallpaper.CanvasEngine#loadWallpaper");
            boolean loadSuccess = false;
            Bitmap bitmap;
            try {
                Trace.beginSection("WPMS.getBitmapAsUser");
                bitmap = mWallpaperManager.getBitmapAsUser(
                        mUserTracker.getUserId(), false, getSourceFlag(), true);
                if (bitmap != null
                        && bitmap.getByteCount() > RecordingCanvas.MAX_BITMAP_SIZE) {
                    throw new RuntimeException("Wallpaper is too large to draw!");
                }
            } catch (RuntimeException | OutOfMemoryError exception) {

                // Note that if we do fail at this, and the default wallpaper can't
                // be loaded, we will go into a cycle. Don't do a build where the
                // default wallpaper can't be loaded.
                Log.w(TAG, "Unable to load wallpaper!", exception);
                Trace.beginSection("WPMS.clearWallpaper");
                mWallpaperManager.clearWallpaper(getWallpaperFlags(), mUserTracker.getUserId());
                Trace.endSection();

                try {
                    Trace.beginSection("WPMS.getBitmapAsUser_defaultWallpaper");
                    bitmap = mWallpaperManager.getBitmapAsUser(
                            mUserTracker.getUserId(), false, getSourceFlag(), true);
                } catch (RuntimeException | OutOfMemoryError e) {
                    Log.w(TAG, "Unable to load default wallpaper!", e);
                    bitmap = null;
                } finally {
                    Trace.endSection();
                }
            } finally {
                Trace.endSection();
            }

            if (bitmap == null) {
                Log.w(TAG, "Could not load bitmap");
            } else if (bitmap.isRecycled()) {
                Log.e(TAG, "Attempt to load a recycled bitmap");
            } else if (mBitmap == bitmap) {
                Log.e(TAG, "Loaded a bitmap that was already loaded");
            } else {
                // at this point, loading is done correctly.
                loadSuccess = true;
                // recycle the previously loaded bitmap
                if (mBitmap != null) {
                    Trace.beginSection("WPMS.mBitmap.recycle");
                    mBitmap.recycle();
                    Trace.endSection();
                }
                mBitmap = bitmap;
                Trace.beginSection("WPMS.wallpaperSupportsWcg");
                mWideColorGamut = mWallpaperManager.wallpaperSupportsWcg(getSourceFlag());
                Trace.endSection();

                // +2 usages for the color extraction and the delayed unload.
                mBitmapUsages += 2;
                Trace.beginSection("WPMS.recomputeColorExtractorMiniBitmap");
                recomputeColorExtractorMiniBitmap();
                Trace.endSection();
                Trace.beginSection("WPMS.drawFrameInternal");
                drawFrameInternal();
                Trace.endSection();

                /*
                 * after loading, the bitmap will be unloaded after all these conditions:
                 *   - the frame is redrawn
                 *   - the mini bitmap from color extractor is recomputed
                 *   - the DELAY_UNLOAD_BITMAP has passed
                 */
                mLongExecutor.executeDelayed(
                        this::unloadBitmapIfNotUsedSynchronized, DELAY_UNLOAD_BITMAP);
            }
            // even if the bitmap cannot be loaded, call reportEngineShown
            if (!loadSuccess) reportEngineShown(false);
            Trace.endSection();
        }

        private void onColorsProcessed(List<RectF> regions, List<WallpaperColors> colors) {
            try {
                notifyLocalColorsChanged(regions, colors);
            } catch (RuntimeException e) {
                Log.e(TAG, e.getMessage(), e);
            }
        }

        /**
         * Helper to return the flag from where the source bitmap is from.
         * Similar to {@link #getWallpaperFlags()}, but returns (FLAG_SYSTEM) instead of
         * (FLAG_LOCK | FLAG_SYSTEM) if this engine is used for both lock screen & home screen.
         */
        private @SetWallpaperFlags int getSourceFlag() {
            return getWallpaperFlags() == FLAG_LOCK ? FLAG_LOCK : FLAG_SYSTEM;
        }

        @VisibleForTesting
        void recomputeColorExtractorMiniBitmap() {
            mColorExtractor.onBitmapChanged(mBitmap);
        }

        @VisibleForTesting
        void onMiniBitmapUpdated() {
            unloadBitmapIfNotUsed();
        }

        @Override
        public @Nullable WallpaperColors onComputeColors() {
            return mColorExtractor.onComputeColors();
        }

        @Override
        public @Nullable WallpaperColors computeColorsWithDim(float dimAmount) {
            return mColorExtractor.onComputeColorsWithDim(dimAmount);
        }

        @Override
        public boolean supportsLocalColorExtraction() {
            return true;
        }

        @Override
        public void addLocalColorsAreas(@NonNull List<RectF> regions) {
            // this call will activate the offset notifications
            // if no colors were being processed before
            mColorExtractor.addLocalColorsAreas(regions);
        }

        @Override
        public void removeLocalColorsAreas(@NonNull List<RectF> regions) {
            // this call will deactivate the offset notifications
            // if we are no longer processing colors
            mColorExtractor.removeLocalColorAreas(regions);
        }

        @Override
        public void onOffsetsChanged(float xOffset, float yOffset,
                float xOffsetStep, float yOffsetStep,
                int xPixelOffset, int yPixelOffset) {
            final int pages;
            if (xOffsetStep > 0 && xOffsetStep <= 1) {
                pages = Math.round(1 / xOffsetStep) + 1;
            } else {
                pages = 1;
            }
            if (pages != mPages || !mPagesComputed) {
                mPages = pages;
                mPagesComputed = true;
                mColorExtractor.onPageChanged(mPages);
            }
        }

        @Override
        public void onDimAmountChanged(float dimAmount) {
            mColorExtractor.onDimAmountChanged(dimAmount);
        }

        @Override
        public void onDisplayAdded(int displayId) {

        }

        @Override
        public void onDisplayRemoved(int displayId) {

        }

        @Override
        public void onDisplayChanged(int displayId) {
            Trace.beginSection("ImageWallpaper.CanvasEngine#onDisplayChanged");
            try {
                // changes the display in the color extractor
                // the new display dimensions will be used in the next color computation
                if (displayId == getDisplayContext().getDisplayId()) {
                    getDisplaySizeAndUpdateColorExtractor();
                    // waking from the AOD, where the wallpaper stays "visible", says nothing else
                    if (mLoxyVisible && com.loxy.common.LoxyDays.newYear(System.currentTimeMillis())) {
                        mLoxyHandler.post(this::loxyUpdateLoop);
                    }
                }
            } finally {
                Trace.endSection();
            }
        }

        private void getDisplaySizeAndUpdateColorExtractor() {
            Rect window = mWindowManagerProvider.getWindowManager(getDisplayContext())
                    .getCurrentWindowMetrics()
                    .getBounds();
            mColorExtractor.setDisplayDimensions(window.width(), window.height());
        }

        @Override
        protected void dump(String prefix, FileDescriptor fd, PrintWriter out, String[] args) {
            super.dump(prefix, fd, out, args);
            out.print(prefix); out.print("Engine="); out.println(this);
            out.print(prefix); out.print("valid surface=");
            out.println(getSurfaceHolder() != null && getSurfaceHolder().getSurface() != null
                    ? getSurfaceHolder().getSurface().isValid()
                    : "null");

            out.print(prefix); out.print("surface frame=");
            out.println(getSurfaceHolder() != null ? getSurfaceHolder().getSurfaceFrame() : "null");

            out.print(prefix); out.print("bitmap=");
            out.println(mBitmap == null ? "null"
                    : mBitmap.isRecycled() ? "recycled"
                    : mBitmap.getWidth() + "x" + mBitmap.getHeight());

            mColorExtractor.dump(prefix, fd, out, args);
        }
    }
}
