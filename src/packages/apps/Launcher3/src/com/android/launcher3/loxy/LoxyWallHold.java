/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.loxy;

import android.app.WallpaperManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.loxy.common.LoxyWallPace;

import java.lang.ref.WeakReference;

/** Item 356.10: tells the weather over the wallpaper to wait while a window or a page of the home screen moves. */
public final class LoxyWallHold {
    /** After the last frame of a window. */
    private static final long LANDED_MS = 250;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<View> sHome = new WeakReference<>(null);
    private static boolean sWindow;
    private static boolean sPage;
    private static int sSaid;
    private static final Runnable LANDED = () -> {
        sWindow = false;
        say();
    };

    private LoxyWallHold() { }

    /** The view whose window lies on the wallpaper. */
    public static void home(@Nullable View v) {
        sHome = new WeakReference<>(v);
    }

    /** A window over the home screen moves: called with each of its frames. */
    public static void window() {
        MAIN.removeCallbacks(LANDED);
        MAIN.postDelayed(LANDED, LANDED_MS);
        if (sWindow) return;
        sWindow = true;
        say();
    }

    /** The pages of the home screen move. */
    public static void page(boolean moving) {
        if (sPage == moving) return;
        sPage = moving;
        say();
    }

    private static void say() {
        final int pace = sWindow ? LoxyWallPace.STILL : sPage ? LoxyWallPace.HALF : LoxyWallPace.FULL;
        if (pace == sSaid) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(LoxyWallHold::say);
            return;
        }
        final View home = sHome.get();
        if (home == null || home.getWindowToken() == null) return;
        sSaid = pace;
        send(home, pace);
    }

    private static void send(@NonNull View home, int pace) {
        try {
            WallpaperManager.getInstance(home.getContext())
                    .sendWallpaperCommand(home.getWindowToken(), LoxyWallPace.COMMAND, pace, 0, 0, null);
        } catch (RuntimeException e) {
            sSaid = LoxyWallPace.FULL; // no window to speak for: it is said again with the next change
        }
    }
}
