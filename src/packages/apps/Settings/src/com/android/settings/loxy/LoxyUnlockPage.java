/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;
import android.hardware.fingerprint.FingerprintManager;
import android.hardware.fingerprint.FingerprintSensorPropertiesInternal;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.android.settings.Utils;
import com.loxy.common.LoxyKeys;
import com.loxy.drawing.finger.FingerPainter;

import java.util.List;

/** Kilit ekranı ve AOD > Kilit açma animasyonları: what of it this phone has. */
final class LoxyUnlockPage {
    private LoxyUnlockPage() {}

    /** After the page, or the page of one of its choices, was built. */
    static void update(PreferenceFragmentCompat page) {
        Context c = page.getContext();
        Preference face = page.findPreference(LoxyKeys.FACE_ANIM);
        if (face != null) face.setVisible(Utils.hasFaceHardware(c));
        Preference finger = page.findPreference(LoxyKeys.FP_ANIM);
        if (!(finger instanceof ListPreference)) return;
        if (!Utils.hasFingerprintHardware(c)) {
            finger.setVisible(false);
            return;
        }
        // where nothing (or a kind that no longer exists) is stored, the sensor's place decides
        ListPreference list = (ListPreference) finger;
        String now = FingerPainter.Companion.kind(LoxyKeys.getString(c.getContentResolver(), LoxyKeys.FP_ANIM, ""), sensorBehind(c));
        list.setPersistent(false);
        list.setValue(now);
        list.setPersistent(true);
        Preference options = page.findPreference("loxy_pick");
        if (options instanceof LoxyPickOptions) ((LoxyPickOptions) options).refresh();
    }

    /** True when the finger goes on the back of the phone (or its place is not known). */
    private static boolean sensorBehind(Context c) {
        FingerprintManager fpm = c.getSystemService(FingerprintManager.class);
        List<FingerprintSensorPropertiesInternal> all = fpm != null ? fpm.getSensorPropertiesInternal() : null;
        if (all == null || all.isEmpty()) return true;
        return !all.get(0).isAnyUdfpsType() && !all.get(0).isAnySidefpsType();
    }
}
