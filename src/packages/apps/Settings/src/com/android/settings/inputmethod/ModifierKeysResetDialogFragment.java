/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.settings.inputmethod;

import static android.view.WindowManager.LayoutParams.TYPE_SYSTEM_DIALOG;

import android.app.Activity;
import android.app.Dialog;
import android.app.settings.SettingsEnums;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.view.Window;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.android.settings.R;
import com.android.settings.overlay.FeatureFactory;
import com.android.settingslib.core.instrumentation.MetricsFeatureProvider;

/** Every modifier key back to its own work. The alert's own title, sentence and buttons (417.4). */
public class ModifierKeysResetDialogFragment extends DialogFragment {

    public ModifierKeysResetDialogFragment() {}

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        super.onCreateDialog(savedInstanceState);

        Activity activity = getActivity();
        MetricsFeatureProvider metrics =
                FeatureFactory.getFeatureFactory().getMetricsFeatureProvider();
        InputManager inputManager = activity.getSystemService(InputManager.class);
        AlertDialog modifierKeyResetDialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.modifier_keys_reset_title)
                .setMessage(R.string.modifier_keys_reset_message)
                .setPositiveButton(R.string.modifier_keys_reset, (dialog, which) -> {
                    metrics.action(activity, SettingsEnums.ACTION_CLEAR_REMAPPINGS);
                    inputManager.clearAllModifierKeyRemappings();
                    activity.recreate();
                })
                .setNegativeButton(R.string.modifier_keys_cancel, null)
                .create();

        final Window window = modifierKeyResetDialog.getWindow();
        window.setType(TYPE_SYSTEM_DIALOG);

        return modifierKeyResetDialog;
    }
}
