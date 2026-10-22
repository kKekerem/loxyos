/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.util.Executors;
import com.loxy.common.LoxyGlassShader;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The one blurred wallpaper texture shared by every glass icon of the clear modes
 * (LOXY_SIMGE_VE_ANIMASYON_SARTNAMESI.md §1.4, "Cam modlarında arka plan"). The home wallpaper
 * is centre cropped to the screen, scaled down and blurred once with the dual-pass Kawase blur
 * (the constitution forbids Gaussian blurs); every icon samples it at its own screen position
 * through {@link #sample}. The texture is rebuilt when the wallpaper or loxy_icon_frost changes,
 * never per icon.
 *
 * <p>Reading the wallpaper bitmap needs READ_WALLPAPER_INTERNAL (signature|privileged). Without
 * it, or with a live wallpaper, the texture is an acrylic gradient of the wallpaper colours
 * (public {@link WallpaperColors}), so the clear modes stay usable.
 */
public final class LoxyWallpaperBackdrop {

    private static final String TAG = "LoxyBackdrop";
    private static final String PERMISSION = "android.permission.READ_WALLPAPER_INTERNAL";

    /** Texture width as a share of the screen width before the blur. */
    private static final float TEXTURE_SCALE = 1f / 6f;

    private static volatile LoxyWallpaperBackdrop sInstance;

    /** Returns the process wide instance (created on first use). */
    @NonNull
    public static LoxyWallpaperBackdrop get(@NonNull Context context) {
        LoxyWallpaperBackdrop b = sInstance;
        if (b == null) {
            synchronized (LoxyWallpaperBackdrop.class) {
                b = sInstance;
                if (b == null) {
                    Context app = context.getApplicationContext();
                    b = new LoxyWallpaperBackdrop(app != null ? app : context);
                    sInstance = b;
                }
            }
        }
        return b;
    }

    /** Immutable state of one built texture. */
    private static final class Texture {
        final Bitmap bitmap;
        final int screenW;
        final int screenH;
        final int average;

        Texture(Bitmap bitmap, int screenW, int screenH, int average) {
            this.bitmap = bitmap;
            this.screenW = screenW;
            this.screenH = screenH;
            this.average = average;
        }
    }

    private final Context mContext;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Runnable> mListeners = new CopyOnWriteArrayList<>();

    private volatile Texture mTexture;
    /** Frost of the texture that is built or being built, -1 = none. */
    private float mRequestedFrost = -1f;
    /** Incremented by every rebuild request; a finished build of an older one is dropped. */
    private int mGeneration;

    private LoxyWallpaperBackdrop(Context context) {
        mContext = context;
        try {
            WallpaperManager wm = context.getSystemService(WallpaperManager.class);
            if (wm != null) {
                // Fires when the wallpaper changes (its colours are recomputed).
                wm.addOnColorsChangedListener((colors, which) -> {
                    if ((which & WallpaperManager.FLAG_SYSTEM) != 0) {
                        invalidate();
                    }
                }, mMain);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to listen for wallpaper changes", e);
        }
    }

    /** Called on the main thread after a new texture is ready. */
    public void addListener(@NonNull Runnable listener) {
        mListeners.addIfAbsent(listener);
    }

    public void removeListener(@NonNull Runnable listener) {
        mListeners.remove(listener);
    }

    /**
     * Makes sure a texture for {@code frost} (0..1) exists or is being built. Cheap when it
     * already does; call it from the drawing code.
     */
    public void ensure(float frost) {
        synchronized (this) {
            if (Math.abs(mRequestedFrost - frost) < 0.005f) {
                return;
            }
            mRequestedFrost = frost;
            scheduleBuildLocked(frost);
        }
    }

    /** Drops the texture and rebuilds it (wallpaper changed). */
    public void invalidate() {
        synchronized (this) {
            if (mRequestedFrost < 0f) {
                return;
            }
            scheduleBuildLocked(mRequestedFrost);
        }
    }

    private void scheduleBuildLocked(float frost) {
        final int generation = ++mGeneration;
        Executors.UI_HELPER_EXECUTOR.execute(() -> {
            Texture t = null;
            try {
                t = build(frost);
            } catch (RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "Unable to build the glass backdrop", e);
            }
            final Texture built = t;
            mMain.post(() -> {
                synchronized (LoxyWallpaperBackdrop.this) {
                    if (generation != mGeneration) {
                        return;
                    }
                }
                if (built == null) {
                    return;
                }
                mTexture = built;
                for (Runnable r : mListeners) {
                    r.run();
                }
            });
        });
    }

    /** True once a texture is available. */
    public boolean isReady() {
        return mTexture != null;
    }

    /** Average colour of the texture (opaque acrylic of the weak GPU fallback). */
    public int averageColor() {
        Texture t = mTexture;
        return t == null ? 0xFF6E6E73 : t.average;
    }

    /** Per icon sampling state: its own shader of the shared texture. */
    public static final class Sampler {
        @Nullable BitmapShader mShader;
        @Nullable Texture mTexture;
        final Matrix mMatrix = new Matrix();
    }

    /**
     * The shared texture placed for one icon: {@code originX / originY} is the screen position
     * of the icon's content square and {@code scale} screen px per content px.
     *
     * @return the shader to pass to the glass program, or null while no texture exists
     */
    @Nullable
    public BitmapShader sample(@NonNull Sampler sampler, float originX, float originY,
            float scale) {
        Texture t = mTexture;
        if (t == null || scale <= 0f) {
            return null;
        }
        if (sampler.mShader == null || sampler.mTexture != t) {
            BitmapShader shader = new BitmapShader(t.bitmap, Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP);
            shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            sampler.mShader = shader;
            sampler.mTexture = t;
        }
        // Texture px -> screen px -> content px.
        float k = t.bitmap.getWidth() / (float) t.screenW;
        Matrix m = sampler.mMatrix;
        m.setScale(1f / (k * scale), 1f / (k * scale));
        m.postTranslate(-originX / scale, -originY / scale);
        sampler.mShader.setLocalMatrix(m);
        return sampler.mShader;
    }

    // ---------------------------------------------------------------------------- building

    private Texture build(float frost) {
        DisplayMetrics dm = mContext.getResources().getDisplayMetrics();
        int screenW = Math.max(1, dm.widthPixels);
        int screenH = Math.max(1, dm.heightPixels);
        int tw = Math.max(16, Math.round(screenW * TEXTURE_SCALE));
        int th = Math.max(16, Math.round(screenH * TEXTURE_SCALE));

        Bitmap small = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(small);
        if (!drawWallpaper(c, tw, th)) {
            drawColorsFallback(c, tw, th);
        }
        c.setBitmap(null);

        Bitmap blurred = LoxyGlassShader.kawaseBlur(small,
                LoxyGlassShader.kawaseIterations(frost), 1f + 1.5f * frost);
        small.recycle();
        int average = LoxyGlassIconRenderer.averageColor(blurred);
        Bitmap hw = blurred.copy(Bitmap.Config.HARDWARE, false);
        if (hw != null) {
            blurred.recycle();
        } else {
            hw = blurred;
        }
        return new Texture(hw, screenW, screenH, average);
    }

    /** Draws the centre crop of the static home wallpaper; false when it is not readable. */
    private boolean drawWallpaper(Canvas c, int tw, int th) {
        if (mContext.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        WallpaperManager wm = mContext.getSystemService(WallpaperManager.class);
        if (wm == null || wm.getWallpaperInfo() != null) {
            // Live wallpapers have no bitmap that matches what is on screen.
            return false;
        }
        Bitmap wall;
        try {
            wall = wm.getBitmap(false, WallpaperManager.FLAG_SYSTEM);
        } catch (RuntimeException e) {
            Log.w(TAG, "Wallpaper bitmap unavailable", e);
            return false;
        }
        if (wall == null || wall.getWidth() <= 0 || wall.getHeight() <= 0) {
            return false;
        }
        // Centre crop to the screen aspect ratio.
        float target = tw / (float) th;
        float source = wall.getWidth() / (float) wall.getHeight();
        Rect src = new Rect(0, 0, wall.getWidth(), wall.getHeight());
        if (source > target) {
            int w = Math.round(wall.getHeight() * target);
            src.left = (wall.getWidth() - w) / 2;
            src.right = src.left + w;
        } else {
            int h = Math.round(wall.getWidth() / target);
            src.top = (wall.getHeight() - h) / 2;
            src.bottom = src.top + h;
        }
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(wall, src, new Rect(0, 0, tw, th), p);
        return true;
    }

    /** Acrylic gradient of the wallpaper colours. */
    private void drawColorsFallback(Canvas c, int tw, int th) {
        int top = 0xFF8E8E93;
        int middle = 0xFF6E6E73;
        int bottom = 0xFF48484A;
        try {
            WallpaperManager wm = mContext.getSystemService(WallpaperManager.class);
            WallpaperColors colors = wm == null ? null
                    : wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (colors != null) {
                top = colors.getPrimaryColor().toArgb();
                Color secondary = colors.getSecondaryColor();
                Color tertiary = colors.getTertiaryColor();
                middle = secondary != null ? secondary.toArgb() : top;
                bottom = tertiary != null ? tertiary.toArgb() : middle;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Wallpaper colours unavailable", e);
        }
        Paint p = new Paint();
        p.setShader(new LinearGradient(0f, 0f, tw * 0.35f, th,
                new int[] {top | 0xFF000000, middle | 0xFF000000, bottom | 0xFF000000},
                new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, tw, th, p);
    }
}
