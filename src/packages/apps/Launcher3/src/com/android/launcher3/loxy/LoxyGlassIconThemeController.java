/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.BadgeProvider;
import com.android.launcher3.graphics.ShapeDelegate;
import com.android.launcher3.icons.BaseIconFactory;
import com.android.launcher3.icons.BitmapInfo;
import com.android.launcher3.icons.ClockDrawableWrapper;
import com.android.launcher3.icons.FastBitmapDrawable;
import com.android.launcher3.icons.FastBitmapDrawableDelegate;
import com.android.launcher3.icons.FastBitmapDrawableDelegate.DelegateFactory;
import com.android.launcher3.icons.IconShape;
import com.android.launcher3.icons.IconThemeController;
import com.android.launcher3.icons.SourceHint;
import com.android.launcher3.icons.ThemedBitmap;
import com.android.launcher3.icons.mono.ColorList;
import com.android.launcher3.icons.mono.MonoIconThemeController;
import com.loxy.common.LoxyGlassShader;

import kotlin.jvm.functions.Function1;

/**
 * Icon theme of the Loxy glass renderer (loxy_icon_mode and the glass keys, see
 * {@link LoxyIconStyle}). It plugs into the AOSP icon theme path: {@code ThemeManager} creates
 * it, the icon factory asks it for a {@link ThemedBitmap} of every adaptive icon and the icon
 * cache stores {@link ThemedBitmap#serialize()} next to the icon. The theme id carries the
 * parameter hash of everything baked into the icons, so a change rebuilds the cache.
 *
 * <ul>
 *   <li>Static modes (default with the glass coat, dark, tinted, duo, trio) are baked once into
 *       a bitmap of the icon bounds.</li>
 *   <li>Clear modes and a tilt above zero keep the layers apart and draw live
 *       ({@link LoxyLayeredIconDrawable}): the clear modes sample the shared blurred wallpaper
 *       at the icon position, the tilt moves the foreground with springs.</li>
 * </ul>
 * Every failure falls back to the app's own icon ({@link ThemedBitmap#NOT_SUPPORTED}).
 */
public final class LoxyGlassIconThemeController implements IconThemeController {

    private static final String TAG = "LoxyGlassIcon";

    private final Context mContext;
    private final LoxyIconStyle.Resolved mResolved;
    private final LoxyGlassIconRenderer.ShapeSpec mShape;
    private final String mThemeId;
    /** Per-app plate / glyph colours of the flat modes (Loxy İkon Stüdyosu). */
    private final java.util.Map<String, int[]> mAppColors;
    /** Animated clocks keep their hands: themed with the mode colours, not baked. */
    @Nullable
    private final MonoIconThemeController mClockController;

    private LoxyGlassIconThemeController(Context context, LoxyIconStyle.Resolved resolved,
            LoxyGlassIconRenderer.ShapeSpec shape, String themeId) {
        mContext = context;
        mResolved = resolved;
        mShape = shape;
        mThemeId = themeId;
        mAppColors = resolved.style.appColors(context);
        mClockController = clockController(resolved);
    }

    /**
     * Theme id (icon cache key part) for the style: the mode, every baked value, the palette
     * colours, the theme and the icon shape mask.
     */
    @NonNull
    public static String themeIdFor(@NonNull Context context, @NonNull LoxyIconStyle style,
            @Nullable String iconMask) {
        LoxyIconStyle.Resolved resolved = style.resolve(context);
        int mask = iconMask == null ? 0 : iconMask.hashCode();
        int apps = style.appColors == null ? 0 : style.appColors.hashCode();
        return "loxy-glass-v1|" + resolved.bakeKey() + "|shape:" + Integer.toHexString(mask)
                + "|apps:" + Integer.toHexString(apps);
    }

    /** Creates the controller; {@code shape} is the launcher icon shape (null = G2 squircle). */
    @NonNull
    public static LoxyGlassIconThemeController create(@NonNull Context context,
            @NonNull LoxyIconStyle style, @Nullable ShapeDelegate shape,
            @NonNull String themeId) {
        LoxyLayeredIconDrawable.ensureLiveUpdates(context);
        return new LoxyGlassIconThemeController(context.getApplicationContext(),
                style.resolve(context), LoxyGlassIconRenderer.ShapeSpec.from(shape), themeId);
    }

    @NonNull
    @Override
    public String getThemeID() {
        return mThemeId;
    }

    @NonNull
    @Override
    public BadgeProvider getBadgeProvider() {
        return BadgeProvider.DefaultBadgeProvider.INSTANCE;
    }

    @NonNull
    @Override
    public ThemedBitmap createThemedBitmap(@NonNull AdaptiveIconDrawable icon,
            @NonNull BitmapInfo info, @NonNull BaseIconFactory factory,
            @Nullable SourceHint sourceHint) {
        try {
            if (info.getDelegateFactory() instanceof ClockDrawableWrapper.ClockAnimationInfo) {
                return mClockController != null
                        ? mClockController.createThemedBitmap(icon, info, factory, sourceHint)
                        : ThemedBitmap.NOT_SUPPORTED;
            }
            int size = factory.iconBitmapSize;
            LoxyIconStyle.Resolved resolved = forApp(sourceHint);
            LoxyGlassIconRenderer.Layers layers = LoxyGlassIconRenderer.buildLayers(mContext,
                    icon, size, resolved, mShape, sourceHint, factory.fullResIconDpi);
            if (resolved.style.isDrawTime()) {
                return new Layered(layers.toHardware(), mShape);
            }
            Bitmap baked = LoxyGlassIconRenderer.bake(layers, resolved, mShape);
            int iconColor = iconColor(layers);
            recycle(layers);
            return new Baked(baked, isGlyphMode(), iconColor);
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "Glass icon failed, keeping the app icon", e);
            return ThemedBitmap.NOT_SUPPORTED;
        }
    }

    @NonNull
    @Override
    public ThemedBitmap decode(@NonNull byte[] bytes, @NonNull BitmapInfo info,
            @NonNull BaseIconFactory factory, @NonNull SourceHint sourceHint) {
        LoxyGlassIconRenderer.Unpacked u = LoxyGlassIconRenderer.unpack(bytes);
        if (u == null) {
            return ThemedBitmap.NOT_SUPPORTED;
        }
        try {
            if (u.kind == LoxyGlassIconRenderer.KIND_BAKED && u.bitmaps.length == 1
                    && u.bitmaps[0] != null) {
                return new Baked(u.bitmaps[0], u.meta1 != 0, u.meta0);
            }
            if (u.kind == LoxyGlassIconRenderer.KIND_LAYERED && u.bitmaps.length == 3
                    && u.bitmaps[1] != null && u.bitmaps[2] != null) {
                Bitmap fg = u.bitmaps[1];
                return new Layered(new LoxyGlassIconRenderer.Layers(fg.getWidth(), u.bitmaps[0],
                        fg, u.bitmaps[2], u.meta0, u.meta1 != 0), mShape);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to restore a glass icon", e);
        }
        return ThemedBitmap.NOT_SUPPORTED;
    }

    /**
     * No adaptive surface effect for the Loxy modes: the launch / close animations draw the same
     * static icon that the home screen shows, so the icon never changes look mid flight.
     */
    @Nullable
    @Override
    public AdaptiveIconDrawable createThemedAdaptiveIcon(@NonNull Context context,
            @NonNull AdaptiveIconDrawable originalIcon, @Nullable BitmapInfo info) {
        if (info != null && info.getThemedBitmap() == ThemedBitmap.NOT_SUPPORTED) {
            return originalIcon;
        }
        return null;
    }

    /** The look of one app: its own colours from the İkon Stüdyosu, if it has any. */
    @NonNull
    private LoxyIconStyle.Resolved forApp(@Nullable SourceHint hint) {
        if (mAppColors.isEmpty() || hint == null || hint.getKey() == null
                || hint.getKey().componentName == null) {
            return mResolved;
        }
        int[] c = mAppColors.get(hint.getKey().componentName.getPackageName());
        return c == null ? mResolved : mResolved.withColors(c[0], c[1]);
    }

    private final java.util.HashMap<String, DelegateFactory> mPlates = new java.util.HashMap<>();

    /**
     * The empty plate of an app's icon in this look, as under every other icon: what the live clock and calendar
     * ({@link LoxyLiveIconFactory}) stand on. {@code own}: the plate's colour where the look keeps the app's.
     */
    @NonNull
    synchronized DelegateFactory livePlate(@Nullable String pkg, int own, int size) {
        String key = pkg + "@" + own + "@" + size;
        DelegateFactory plate = mPlates.get(key);
        if (plate != null) return plate;
        int[] c = pkg == null ? null : mAppColors.get(pkg);
        LoxyIconStyle.Resolved r = c == null ? mResolved : mResolved.withColors(c[0], c[1]);
        LoxyGlassShader.Params p = r.style.params;
        int color = p.isClearMode() ? 0 : LoxyGlassShader.MODE_DEFAULT.equals(p.mode) ? own : r.bg;
        LoxyGlassIconRenderer.Layers layers = LoxyGlassShader.MODE_TONES.equals(p.mode)
                ? LoxyGlassIconRenderer.tonesPlateLayers(size, color)
                : LoxyGlassIconRenderer.plateLayers(size, color);
        if (r.style.isDrawTime()) {
            plate = new LoxyLayeredIconDrawable.Factory(layers.toHardware(), mShape);
        } else {
            plate = new BakedInfo(new Baked(LoxyGlassIconRenderer.bake(layers, r, mShape), isGlyphMode(), 0));
            recycle(layers);
        }
        mPlates.put(key, plate);
        return plate;
    }

    private boolean isGlyphMode() {
        return !LoxyGlassShader.MODE_DEFAULT.equals(mResolved.style.mode());
    }

    private int iconColor(LoxyGlassIconRenderer.Layers layers) {
        switch (mResolved.style.mode()) {
            case LoxyGlassShader.MODE_TINTED:
            case LoxyGlassShader.MODE_DUO:
            case LoxyGlassShader.MODE_TRIO:
            case LoxyGlassShader.MODE_PIXEL:
                return mResolved.glyph;
            case LoxyGlassShader.MODE_TONES:
                return mResolved.bg;
            case LoxyGlassShader.MODE_DARK:
                return layers.fgAverage;
            default:
                return Color.TRANSPARENT;
        }
    }

    private static void recycle(LoxyGlassIconRenderer.Layers l) {
        if (l.bg != null) {
            l.bg.recycle();
        }
        l.fg.recycle();
        l.shadow.recycle();
    }

    @Nullable
    private static MonoIconThemeController clockController(LoxyIconStyle.Resolved r) {
        final int bg;
        final int fg;
        switch (r.style.mode()) {
            case LoxyGlassShader.MODE_TINTED:
            case LoxyGlassShader.MODE_DUO:
            case LoxyGlassShader.MODE_TRIO:
            case LoxyGlassShader.MODE_PIXEL:
            case LoxyGlassShader.MODE_TONES:
                bg = r.bg | 0xFF000000;
                fg = r.glyph | 0xFF000000;
                break;
            case LoxyGlassShader.MODE_CLEAR_LIGHT:
            case LoxyGlassShader.MODE_CLEAR_DARK:
                bg = LoxyGlassIconRenderer.blend(Color.DKGRAY, r.clearTint, r.clearTintAmount);
                fg = Color.WHITE;
                break;
            default:
                return null;
        }
        final ColorList colors = new ColorList(bg, fg, bg, bg, fg);
        Function1<Context, ColorList> provider = ctx -> colors;
        return new MonoIconThemeController(false, provider);
    }

    // ------------------------------------------------------------------ static (baked) icons

    /** A static mode baked into one bitmap of the icon bounds. */
    static final class Baked implements ThemedBitmap {
        final Bitmap baked;
        final boolean themed;
        final int iconColor;

        Baked(Bitmap baked, boolean themed, int iconColor) {
            this.baked = baked;
            this.themed = themed;
            this.iconColor = iconColor;
        }

        @NonNull
        @Override
        public DelegateFactory newDelegateFactory(@NonNull BitmapInfo info,
                @NonNull Context context) {
            return new BakedInfo(this);
        }

        @NonNull
        @Override
        public byte[] serialize() {
            return LoxyGlassIconRenderer.pack(LoxyGlassIconRenderer.KIND_BAKED, iconColor,
                    themed ? 1 : 0, baked);
        }
    }

    static final class BakedInfo implements DelegateFactory {
        private final Baked mBaked;

        BakedInfo(Baked baked) {
            mBaked = baked;
        }

        @NonNull
        @Override
        public FastBitmapDrawableDelegate newDelegate(@NonNull BitmapInfo bitmapInfo,
                @NonNull IconShape iconShape, @NonNull Paint paint,
                @NonNull FastBitmapDrawable host) {
            return new BakedDelegate(mBaked);
        }
    }

    /** Draws the AOSP shape shadow and the baked icon. */
    static final class BakedDelegate implements FastBitmapDrawableDelegate {
        private final Baked mBaked;

        BakedDelegate(Baked baked) {
            mBaked = baked;
        }

        @Override
        public void drawContent(@NonNull BitmapInfo info, @NonNull IconShape iconShape,
                @NonNull Canvas canvas, @NonNull Rect bounds, @NonNull Paint paint) {
            canvas.drawBitmap(iconShape.shadowLayer, null, bounds, paint);
            canvas.drawBitmap(mBaked.baked, null, bounds, paint);
        }

        @Override
        public boolean isThemed() {
            return mBaked.themed;
        }

        @Override
        public int getIconColor(@NonNull BitmapInfo info) {
            return Color.alpha(mBaked.iconColor) != 0 ? mBaked.iconColor
                    : FastBitmapDrawableDelegate.super.getIconColor(info);
        }
    }

    // ------------------------------------------------------------------ live (layered) icons

    /** Clear modes / tilt: the layers are kept apart and drawn live. */
    static final class Layered implements ThemedBitmap {
        final LoxyGlassIconRenderer.Layers layers;
        final LoxyGlassIconRenderer.ShapeSpec shape;

        Layered(LoxyGlassIconRenderer.Layers layers, LoxyGlassIconRenderer.ShapeSpec shape) {
            this.layers = layers;
            this.shape = shape;
        }

        @NonNull
        @Override
        public DelegateFactory newDelegateFactory(@NonNull BitmapInfo info,
                @NonNull Context context) {
            return new LoxyLayeredIconDrawable.Factory(layers, shape);
        }

        @NonNull
        @Override
        public byte[] serialize() {
            return LoxyGlassIconRenderer.pack(LoxyGlassIconRenderer.KIND_LAYERED,
                    layers.fgAverage, layers.darkBase ? 1 : 0, layers.bg, layers.fg,
                    layers.shadow);
        }
    }
}
