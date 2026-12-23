/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.settings.SettingsEnums;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.android.internal.widget.LockPatternUtils;
import com.android.settings.R;
import com.android.settings.Utils;
import com.android.settings.core.InstrumentedFragment;
import com.android.settings.security.ScreenLockPreferenceDetailsUtils;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.loxy.common.LoxyDesign;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Loxy UI > Güvenlik: how the phone unlocks (how unlocking looks: loxy_page_unlock).
 * <ul>
 *   <li>Screen lock (PIN / pattern / password): the AOSP chooser.</li>
 *   <li>Fingerprint: only with fingerprint hardware; the AOSP enrollment and settings.</li>
 *   <li>Face: with a face HAL the AOSP face settings; without one the Loxy 2D camera face unlock
 *       (LoxyServices trust agent), behind a clear risk warning.</li>
 * </ul>
 */
public class LoxySecurityFragment extends InstrumentedFragment {
    private static final String SERVICES = "com.loxy.services";
    private static final ComponentName FACE_AGENT = new ComponentName(SERVICES,
            "com.loxy.services.face.LoxyFaceTrustAgent");
    private static final ComponentName FACE_ENROLL = new ComponentName(SERVICES,
            "com.loxy.services.face.FaceEnrollActivity");
    private static final String FACE_DELETE = "com.loxy.services.face.action.DELETE";
    // LoxyServices FaceStore keys.
    private static final String KEY_FACE_ENABLED = "loxy_face2d_enabled";
    private static final String KEY_FACE_ENROLLED = "loxy_face2d_enrolled";
    private static final String KEY_FACE_BYPASS = "loxy_face2d_bypass";
    private static final String KEY_FACE_THRESHOLD = "loxy_face2d_threshold";
    /** Set when this page turned the system's Active Unlock requests on (so it turns them off). */
    private static final String KEY_FACE_ACTIVE_UNLOCK = "loxy_face2d_active_unlock";
    private static final int THRESHOLD_NORMAL = 68;
    private static final int THRESHOLD_STRICT = 76;
    private static final String[] FACE_MODELS = {
        "/product/etc/loxy/face_detector.tflite", "/product/etc/loxy/mobilefacenet.tflite"};
    private static final int REQ_ENROLL = 41;

    private Context mM3;
    private ContentResolver mCr;
    private int mUserId;
    private LockPatternUtils mLockUtils;
    private LinearLayout mMethods;
    @Override
    public int getMetricsCategory() {
        return SettingsEnums.PAGE_UNKNOWN;
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle saved) {
        Context ctx = inflater.getContext();
        mCr = ctx.getContentResolver();
        mUserId = UserHandle.myUserId();
        mLockUtils = new LockPatternUtils(ctx);
        mM3 = new ContextThemeWrapper(ctx,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 32));
        scroll.addView(col);

        col.addView(LoxyEditorUi.header(ctx, "Kilit açma yöntemleri"));
        mMethods = new LinearLayout(ctx);
        mMethods.setOrientation(LinearLayout.VERTICAL);
        col.addView(mMethods);
        return scroll;
    }

    @Override
    public void onResume() {
        super.onResume();
        Context ctx = getContext();
        if (ctx != null && mMethods != null) buildMethods(ctx);
    }

    // ------------------------------------------------------------------ hardware
    private boolean hasFaceHal(Context ctx) {
        return Utils.hasFaceHardware(ctx);
    }

    /** The 2D face unlock exists only without a face HAL, with a front camera and its models. */
    private boolean hasCameraFace(Context ctx) {
        if (hasFaceHal(ctx)) return false;
        if (!ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FRONT)) {
            return false;
        }
        for (String m : FACE_MODELS) if (!new File(m).canRead()) return false;
        try {
            ctx.getPackageManager().getServiceInfo(FACE_AGENT, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ methods
    private void buildMethods(Context ctx) {
        mMethods.removeAllViews();
        List<View> rows = new ArrayList<>();

        // User, 11 Nov: no setting twice. Screen lock, fingerprint and a hardware face unlock
        // are on Android's own Device unlock page (this page is opened from there); only the
        // Loxy camera face unlock lives here.
        if (!hasFaceHal(ctx) && hasCameraFace(ctx)) {
            rows.addAll(cameraFaceRows(ctx));
        }
        for (int i = 0; i < rows.size(); i++) {
            View r = rows.get(i);
            LoxyEditorUi.card(r, LoxyEditorUi.position(i, rows.size()));
            mMethods.addView(r, cardParams(ctx));
        }
    }

    private List<View> cameraFaceRows(Context ctx) {
        List<View> rows = new ArrayList<>();
        int enrolled = Settings.Secure.getInt(mCr, KEY_FACE_ENROLLED, 0);
        boolean on = enrolled > 0 && Settings.Secure.getInt(mCr, KEY_FACE_ENABLED, 0) == 1;
        if (enrolled <= 0) {
            rows.add(row(ctx, R.drawable.ic_face_header, "Yüz tanıma (kamera)",
                    "Ön kamerayla yüzünü tanıyınca kilidi açar · kurulmadı",
                    v -> warnThen(ctx, () -> enroll(ctx))));
            return rows;
        }
        android.widget.Switch sw = new android.widget.Switch(mM3);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, checked) -> {
            if (checked == faceEnabled()) return;
            if (checked) {
                b.setChecked(false); // only after the warning is accepted
                warnThen(ctx, () -> {
                    setFaceEnabled(ctx, true);
                    buildMethods(ctx);
                });
            } else {
                setFaceEnabled(ctx, false);
                buildMethods(ctx);
            }
        });
        LinearLayout main = LoxyEditorUi.row(ctx, icon(ctx, R.drawable.ic_face_header),
                "Yüz tanıma (kamera)", on ? "Açık · fotoğrafla da açılabilir"
                        : "Kapalı · yüz kayıtlı", sw);
        main.setOnClickListener(v -> sw.toggle());
        rows.add(main);
        if (!on) {
            rows.add(row(ctx, 0, "Yüzü sil", "Kayıtlı yüz verisi silinir",
                    v -> confirmDelete(ctx)));
            return rows;
        }

        android.widget.Switch bypass = new android.widget.Switch(mM3);
        bypass.setChecked(Settings.Secure.getInt(mCr, KEY_FACE_BYPASS, 1) == 1);
        bypass.setOnCheckedChangeListener((b, checked) ->
                Settings.Secure.putInt(mCr, KEY_FACE_BYPASS, checked ? 1 : 0));
        LinearLayout bypassRow = LoxyEditorUi.row(ctx, null, "Doğrudan ana ekrana geç",
                "Kapalıysa kilit ekranı açılır, yukarı kaydırınca girersin", bypass);
        bypassRow.setOnClickListener(v -> bypass.toggle());
        rows.add(bypassRow);

        // item 263: THE system segmented control
        com.android.internal.loxy.LoxySegment strict = new com.android.internal.loxy.LoxySegment(mM3).setItems("Normal", "Sıkı");
        int t = Settings.Secure.getInt(mCr, KEY_FACE_THRESHOLD, THRESHOLD_NORMAL);
        strict.setSelectedIndex(t >= THRESHOLD_STRICT ? 1 : 0, false);
        strict.setOnSelectedListener((s, i) -> Settings.Secure.putInt(mCr, KEY_FACE_THRESHOLD,
                i == 1 ? THRESHOLD_STRICT : THRESHOLD_NORMAL));
        rows.add(LoxyEditorUi.row(ctx, null, "Eşleşme",
                "Sıkı: benzer yüzleri daha zor kabul eder, ışık kötüyse geç açar", strict));

        rows.add(row(ctx, 0, "Yüzü yeniden tanıt", "Yeni bir kayıt eskisinin yerini alır",
                v -> enroll(ctx)));
        rows.add(row(ctx, 0, "Yüzü sil", "Yüz tanıma kapanır, kayıtlı yüz verisi silinir",
                v -> confirmDelete(ctx)));
        return rows;
    }

    private boolean faceEnabled() {
        return Settings.Secure.getInt(mCr, KEY_FACE_ENABLED, 0) == 1
                && Settings.Secure.getInt(mCr, KEY_FACE_ENROLLED, 0) > 0;
    }

    /** The risk of a 2D face unlock, before it is set up or turned on. */
    private void warnThen(Context ctx, Runnable accepted) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Kamera ile yüz tanıma güvenli değildir")
                .setMessage("Bu telefonda derinlik ölçen bir yüz tanıma donanımı yok. Loxy yüz "
                        + "tanıması yalnızca ön kameranın düz görüntüsünü kullanır:\n\n"
                        + "• Yüzünün bir fotoğrafı ya da videosu telefonu açabilir.\n"
                        + "• Sana çok benzeyen biri (ör. ikizin) açabilir.\n"
                        + "• PIN, desen, şifre ve parmak izinden daha az güvenlidir; banka "
                        + "uygulamaları ve ödemeler için kullanılmaz.\n\n"
                        + "Telefon yeniden başlatıldığında, 8 saat boyunca kilidi açılmadığında "
                        + "ve en geç 24 saatte bir PIN, desen ya da şifre yine istenir.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Riski anladım", (d, w) -> {
                    if (!mLockUtils.isSecure(mUserId)) {
                        needLock(ctx);
                        return;
                    }
                    accepted.run();
                })
                .show();
    }

    private void needLock(Context ctx) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Önce ekran kilidi gerekli")
                .setMessage("Yüz tanıma, yedek olarak PIN, desen ya da şifre ister.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Ekran kilidi ayarla", (d, w) ->
                        new ScreenLockPreferenceDetailsUtils(ctx)
                                .openChooseLockGenericFragment(getMetricsCategory()))
                .show();
    }

    private void enroll(Context ctx) {
        try {
            startActivityForResult(new Intent().setComponent(FACE_ENROLL), REQ_ENROLL);
        } catch (RuntimeException e) {
            android.widget.Toast.makeText(ctx, "Yüz kaydı açılamadı",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Context ctx = getContext();
        if (requestCode == REQ_ENROLL && resultCode == Activity.RESULT_OK && ctx != null) {
            // The risk was accepted before the enrollment: turn it on now.
            setFaceEnabled(ctx, true);
        }
    }

    private void confirmDelete(Context ctx) {
        new MaterialAlertDialogBuilder(mM3)
                .setTitle("Yüz silinsin mi?")
                .setMessage("Kayıtlı yüz verisi silinir ve kamera ile yüz tanıma kapanır.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Sil", (d, w) -> {
                    setFaceEnabled(ctx, false);
                    ctx.sendBroadcast(new Intent(FACE_DELETE).setPackage(SERVICES));
                    Settings.Secure.putInt(mCr, KEY_FACE_ENROLLED, 0);
                    buildMethods(ctx);
                })
                .show();
    }

    /**
     * Turns the 2D face unlock on / off: the trust agent in the enabled list, its own switch and
     * the system's Active Unlock requests (wake, swipe up) that start a look on the lock screen.
     */
    private void setFaceEnabled(Context ctx, boolean on) {
        List<ComponentName> agents = mLockUtils.getEnabledTrustAgents(mUserId);
        List<ComponentName> list = agents != null ? new ArrayList<>(agents) : new ArrayList<>();
        list.remove(FACE_AGENT);
        if (on) list.add(FACE_AGENT);
        mLockUtils.setEnabledTrustAgents(list, mUserId);
        Settings.Secure.putInt(mCr, KEY_FACE_ENABLED, on ? 1 : 0);
        if (on) {
            if (Settings.Secure.getInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_WAKE, 0) == 0
                    || Settings.Secure.getInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_UNLOCK_INTENT,
                    0) == 0) {
                Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_WAKE, 1);
                Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_UNLOCK_INTENT, 1);
                Settings.Secure.putInt(mCr, KEY_FACE_ACTIVE_UNLOCK, 1);
            }
        } else if (Settings.Secure.getInt(mCr, KEY_FACE_ACTIVE_UNLOCK, 0) == 1) {
            Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_WAKE, 0);
            Settings.Secure.putInt(mCr, Settings.Secure.ACTIVE_UNLOCK_ON_UNLOCK_INTENT, 0);
            Settings.Secure.putInt(mCr, KEY_FACE_ACTIVE_UNLOCK, 0);
        }
    }

    // ------------------------------------------------------------------ rows
    private LinearLayout row(Context ctx, int iconRes, CharSequence title, CharSequence summary,
            View.OnClickListener l) {
        LinearLayout r = LoxyEditorUi.row(ctx, iconRes != 0 ? icon(ctx, iconRes) : null, title,
                summary, null);
        r.setOnClickListener(l);
        return r;
    }

    private Drawable icon(Context ctx, int res) {
        Drawable d = ctx.getDrawable(res);
        if (d != null) {
            d = d.mutate();
            d.setTint(LoxyDesign.accent(ctx));
        }
        return d;
    }

    private LinearLayout.LayoutParams cardParams(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = LoxyEditorUi.dp(ctx, LoxyDesign.PAGE_MARGIN);
        lp.setMargins(m, 0, m, LoxyEditorUi.dp(ctx, 2));
        return lp;
    }
}
