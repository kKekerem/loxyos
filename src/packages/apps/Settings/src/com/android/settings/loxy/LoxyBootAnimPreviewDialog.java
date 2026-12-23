/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.android.settings.R;
import com.loxy.common.LoxySquircleDrawable;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Plays the phone's boot animation at its own speed: the part that repeats twice, the others once, over and over until the
 * dialog is closed. Frames are read while they play, into two bitmaps that take turns.
 */
final class LoxyBootAnimPreviewDialog {
    private LoxyBootAnimPreviewDialog() {}

    static void show(Context context) {
        File custom = new File("/data/misc/bootanim/loxy/bootanimation.zip");
        File file = custom.canRead() ? custom : new File("/product/media/bootanimation.zip");
        float d = context.getResources().getDisplayMetrics().density;

        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout frame = new FrameLayout(context);
        int pad = Math.round(10 * d);
        frame.setPadding(pad, pad, pad, pad);
        // The boot animation plays on black, so the frame is black too.
        frame.setBackground(new LoxySquircleDrawable(Color.BLACK, 36 * d));
        int h = Math.round(420 * d);
        frame.addView(image, new FrameLayout.LayoutParams(Math.round(h * 0.46f), h));

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.loxy_bootanim_preview_title)
                .setView(frame)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.show();
        new Thread(() -> play(file, frame, image, dialog), "LoxyBootAnimPreview").start();
    }

    private static void play(File file, FrameLayout frame, ImageView image, AlertDialog dialog) {
        Handler main = new Handler(Looper.getMainLooper());
        try (ZipFile zip = new ZipFile(file)) {
            List<ZipEntry> order = new ArrayList<>();
            int fps = order(zip, order);
            if (order.isEmpty()) throw new IOException("no frames in " + file);
            Bitmap[] turns = new Bitmap[2];
            long next = SystemClock.uptimeMillis();
            for (long n = 0; dialog.isShowing(); n++) {
                int turn = (int) (n % 2);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 2;
                o.inMutable = true;
                o.inBitmap = turns[turn];
                try (InputStream in = zip.getInputStream(order.get((int) (n % order.size())))) {
                    turns[turn] = decode(in, o);
                }
                Bitmap shown = turns[turn];
                next += 1000 / fps;
                long now = SystemClock.uptimeMillis();
                if (next > now) SystemClock.sleep(next - now);
                else next = now;
                main.post(() -> image.setImageBitmap(shown));
            }
        } catch (IOException | RuntimeException e) {
            // The file could not be read: say so instead of showing an empty frame.
            main.post(() -> {
                TextView why = new TextView(frame.getContext());
                why.setText(R.string.loxy_bootanim_preview_unreadable);
                why.setTextColor(Color.WHITE);
                why.setGravity(Gravity.CENTER);
                frame.addView(why, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            });
        }
    }

    private static Bitmap decode(InputStream in, BitmapFactory.Options o) throws IOException {
        byte[] data = in.readAllBytes();
        try {
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (IllegalArgumentException e) {
            o.inBitmap = null; // a frame of another size
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        }
    }

    /** All frames in the order they play; returns how many a second. */
    private static int order(ZipFile zip, List<ZipEntry> out) throws IOException {
        ZipEntry desc = zip.getEntry("desc.txt");
        if (desc == null) throw new IOException("no desc.txt");
        try (BufferedReader r = new BufferedReader(new InputStreamReader(zip.getInputStream(desc)))) {
            int fps = Math.max(1, Integer.parseInt(r.readLine().trim().split("\\s+")[2]));
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                String[] p = line.trim().split("\\s+");
                if (p.length < 4 || p[0].length() != 1) continue;
                List<ZipEntry> part = new ArrayList<>();
                for (ZipEntry e : Collections.list(zip.entries())) {
                    if (!e.isDirectory() && e.getName().startsWith(p[3] + "/")
                            && (e.getName().endsWith(".jpg") || e.getName().endsWith(".png"))) part.add(e);
                }
                if (part.isEmpty()) continue;
                part.sort((a, b) -> a.getName().compareTo(b.getName()));
                int times = "0".equals(p[1]) ? 2 : Math.min(4, Integer.parseInt(p[1]));
                for (int i = 0; i < times; i++) out.addAll(part);
                for (int i = Math.min(120, Integer.parseInt(p[2])); i > 0; i--) out.add(part.get(part.size() - 1));
            }
            return fps;
        }
    }
}
