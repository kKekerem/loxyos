/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.settings.SettingsEnums;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import com.android.internal.widget.LockPatternUtils;
import com.android.settings.Utils;
import com.android.settings.core.InstrumentedFragment;
import com.android.settings.security.ScreenLockPreferenceDetailsUtils;
import com.loxy.common.LoxyDesign;
import com.loxy.parca.ParcaBolum;
import com.loxy.parca.ParcaSatir;
import com.loxy.parca.ParcaSembol;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Loxy UI > Güvenlik: how the phone unlocks (how unlocking looks: loxy_page_aod, tab "Hareket").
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

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, LoxyEditorUi.dp(ctx, 8), 0, LoxyEditorUi.dp(ctx, 32));
        scroll.addView(col);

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
        // User, 11 Nov: no setting twice. Screen lock, fingerprint and a hardware face unlock
        // are on Android's own Device unlock page (this page is opened from there); only the
        // Loxy camera face unlock lives here.
        if (hasFaceHal(ctx) || !hasCameraFace(ctx)) return;
        boolean enrolled = Settings.Secure.getInt(mCr, KEY_FACE_ENROLLED, 0) > 0;
        boolean on = enrolled && Settings.Secure.getInt(mCr, KEY_FACE_ENABLED, 0) == 1;

        ParcaBolum face = section(ctx).dipnot("Yalnız ön kameranın düz görüntüsüne bakar: yüzünün bir fotoğrafı da "
                + "telefonu açabilir. PIN, desen, şifre ve parmak izi daha güvenlidir.");
        ParcaSatir main = face.satir("Yüz tanıma").sembol(ParcaSembol.YUZ_TANIMA);
        if (!enrolled) {
            main.aksesuar(ParcaSatir.Aksesuar.OK).deger("Kurulmadı");
            main.setOnClickListener(v -> warnThen(ctx, () -> enroll(ctx)));
            mMethods.addView(face);
            return;
        }
        main.aksesuar(ParcaSatir.Aksesuar.ANAHTAR);
        main.anahtar().setChecked(on, false);
        main.anahtar().setDinleyici((s, checked) -> {
            if (checked == faceEnabled()) return;
            if (checked) {
                s.setChecked(false); // only after the warning is accepted
                warnThen(ctx, () -> {
                    setFaceEnabled(ctx, true);
                    buildMethods(ctx);
                });
            } else {
                setFaceEnabled(ctx, false);
                buildMethods(ctx);
            }
        });
        mMethods.addView(face);

        if (on) {
            ParcaBolum how = section(ctx).baslik("Açılınca")
                    .dipnot("Kapalıyken yüzün tanınınca kilit ekranında kalırsın, yukarı kaydırınca girersin.");
            ParcaSatir bypass = how.satir("Doğrudan ana ekrana geç").aksesuar(ParcaSatir.Aksesuar.ANAHTAR);
            bypass.anahtar().setChecked(Settings.Secure.getInt(mCr, KEY_FACE_BYPASS, 1) == 1, false);
            bypass.anahtar().setDinleyici((s, checked) ->
                    Settings.Secure.putInt(mCr, KEY_FACE_BYPASS, checked ? 1 : 0));
            mMethods.addView(how);

            ParcaBolum match = section(ctx).baslik("Eşleşme")
                    .dipnot("Sıkı seçilirse benzer yüzleri daha zor kabul eder, ışık kötüyse geç açar.");
            match.satir("Normal");
            match.satir("Sıkı");
            match.tekSecim(Settings.Secure.getInt(mCr, KEY_FACE_THRESHOLD, THRESHOLD_NORMAL) >= THRESHOLD_STRICT ? 1 : 0,
                    (s, i) -> Settings.Secure.putInt(mCr, KEY_FACE_THRESHOLD, i == 1 ? THRESHOLD_STRICT : THRESHOLD_NORMAL));
            mMethods.addView(match);
        }

        ParcaBolum data = section(ctx).dipnot("Kayıtlı yüz verisi bu telefonda durur. Yeni kayıt eskisinin yerini alır.");
        if (on) data.satir("Yüzü yeniden tanıt").setOnClickListener(v -> enroll(ctx));
        data.satir("Yüzü sil").yikici(true).setOnClickListener(v -> confirmDelete(ctx));
        mMethods.addView(data);
    }

    private static ParcaBolum section(Context ctx) {
        return new ParcaBolum(ctx).koyu(LoxyDesign.theme(ctx) != LoxyDesign.THEME_LIGHT);
    }

    private boolean faceEnabled() {
        return Settings.Secure.getInt(mCr, KEY_FACE_ENABLED, 0) == 1
                && Settings.Secure.getInt(mCr, KEY_FACE_ENROLLED, 0) > 0;
    }

    /** The risk of a 2D face unlock, before it is set up or turned on. */
    private void warnThen(Context ctx, Runnable accepted) {
        new AlertDialog.Builder(ctx)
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
        new AlertDialog.Builder(ctx)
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
        new AlertDialog.Builder(ctx)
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
}
