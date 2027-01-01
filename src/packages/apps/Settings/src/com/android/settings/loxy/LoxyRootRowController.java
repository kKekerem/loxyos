/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

import android.content.Context;

import com.android.settings.core.BasePreferenceController;
import com.loxy.common.LoxyRoot;

/** The Root row in Developer options: there only when this build has the root service. */
public class LoxyRootRowController extends BasePreferenceController {
    public LoxyRootRowController(Context context, String key) {
        super(context, key);
    }

    @Override
    public int getAvailabilityStatus() {
        return LoxyRoot.available() ? AVAILABLE : UNSUPPORTED_ON_DEVICE;
    }
}
