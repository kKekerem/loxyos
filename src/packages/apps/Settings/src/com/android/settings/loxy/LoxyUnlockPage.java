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

/** Kilit ekranı ve AOD > Hareket: what of it this phone has. */
final class LoxyUnlockPage {
    private LoxyUnlockPage() {}

    /** After the page was read from its XML. */
    static void update(PreferenceFragmentCompat page) {
        Context c = page.getContext();
        if (!Utils.hasFaceHardware(c)) LoxyPicks.show(page.getPreferenceScreen(), LoxyKeys.FACE_ANIM, false);
        Preference finger = page.findPreference(LoxyKeys.FP_ANIM);
        if (!(finger instanceof ListPreference)) return;
        if (!Utils.hasFingerprintHardware(c)) {
            LoxyPicks.show(page.getPreferenceScreen(), LoxyKeys.FP_ANIM, false);
            return;
        }
        // where nothing (or a kind that no longer exists) is stored, the sensor's place decides
        ListPreference list = (ListPreference) finger;
        String now = FingerPainter.Companion.kind(LoxyKeys.getString(c.getContentResolver(), LoxyKeys.FP_ANIM, ""), sensorBehind(c));
        list.setPersistent(false);
        list.setValue(now);
        list.setPersistent(true);
    }

    /** True when the finger goes on the back of the phone (or its place is not known). */
    private static boolean sensorBehind(Context c) {
        FingerprintManager fpm = c.getSystemService(FingerprintManager.class);
        List<FingerprintSensorPropertiesInternal> all = fpm != null ? fpm.getSensorPropertiesInternal() : null;
        if (all == null || all.isEmpty()) return true;
        return !all.get(0).isAnyUdfpsType() && !all.get(0).isAnySidefpsType();
    }
}
