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
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.KeyEvent;
import android.view.Window;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.android.settings.R;
import com.android.settings.overlay.FeatureFactory;
import com.android.settingslib.Utils;
import com.android.settingslib.core.instrumentation.MetricsFeatureProvider;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a modifier key should do. The alert's own title, list and buttons (417.4): the chosen key carries the accent
 * tick at its end, as in every other window with a list.
 */
public class ModifierKeysPickerDialogFragment extends DialogFragment {

    static final String DEFAULT_KEY = "default_key";
    static final String SELECTION_KEY = "delection_key";

    /** Where the action key stands in the list: some keyboards have their own sign for it. */
    private static final int ACTION_KEY = 2;

    private String mKeyDefaultName;
    private String mKeyFocus;
    private Activity mActivity;
    private MetricsFeatureProvider mMetricsFeatureProvider;

    private List<int[]> mRemappableKeyList =
            new ArrayList<>(Arrays.asList(
                    new int[]{KeyEvent.KEYCODE_CAPS_LOCK},
                    new int[]{KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT},
                    new int[]{KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT},
                    new int[]{KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT}));

    private Map<String, int[]> mRemappableKeyMap = new HashMap<>();

    public ModifierKeysPickerDialogFragment() {}

    @Override
    public void onSaveInstanceState(Bundle savedInstanceState) {
        savedInstanceState.putString(SELECTION_KEY, mKeyFocus);
        super.onSaveInstanceState(savedInstanceState);
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        super.onCreateDialog(savedInstanceState);

        mActivity = getActivity();
        FeatureFactory featureFactory = FeatureFactory.getFeatureFactory();
        mMetricsFeatureProvider = featureFactory.getMetricsFeatureProvider();
        mKeyDefaultName = getArguments().getString(DEFAULT_KEY);
        mKeyFocus = getArguments().getString(SELECTION_KEY);
        if (savedInstanceState != null) {
            mKeyFocus = savedInstanceState.getString(SELECTION_KEY);
        }
        List<String> modifierKeys = new ArrayList<String>(Arrays.asList(
                mActivity.getString(R.string.modifier_keys_caps_lock),
                mActivity.getString(R.string.modifier_keys_ctrl),
                mActivity.getString(R.string.modifier_keys_meta),
                mActivity.getString(R.string.modifier_keys_alt)));
        for (int i = 0; i < modifierKeys.size(); i++) {
            mRemappableKeyMap.put(modifierKeys.get(i), mRemappableKeyList.get(i));
        }

        // a key that has not been changed does its own work
        if (!modifierKeys.contains(mKeyFocus)) {
            mKeyFocus = mKeyDefaultName;
        }

        CharSequence[] rows = modifierKeys.toArray(new CharSequence[0]);
        rows[ACTION_KEY] = withSign(rows[ACTION_KEY], featureFactory
                .getKeyboardSettingsFeatureProvider().getActionKeyIcon(mActivity));

        AlertDialog modifierKeyDialog = new AlertDialog.Builder(mActivity)
                .setTitle(mActivity.getString(
                        R.string.modifier_keys_picker_summary, mKeyDefaultName))
                .setSingleChoiceItems(rows, modifierKeys.indexOf(mKeyFocus),
                        (dialog, which) -> mKeyFocus = modifierKeys.get(which))
                .setPositiveButton(R.string.modifier_keys_done, (dialog, which) -> remap(mKeyFocus))
                .setNegativeButton(R.string.modifier_keys_cancel, null)
                .create();

        final Window window = modifierKeyDialog.getWindow();
        window.setType(TYPE_SYSTEM_DIALOG);

        return modifierKeyDialog;
    }

    private void remap(String selectedItem) {
        InputManager inputManager = mActivity.getSystemService(InputManager.class);
        logMetricsForRemapping(selectedItem);
        if (selectedItem.equals(mKeyDefaultName)) {
            // Set keys to default.
            int[] keys = mRemappableKeyMap.get(mKeyDefaultName);
            for (int i = 0; i < keys.length; i++) {
                inputManager.remapModifierKey(keys[i], keys[i]);
            }
        } else {
            int[] fromKeys = mRemappableKeyMap.get(mKeyDefaultName);
            int[] toKeys = mRemappableKeyMap.get(selectedItem);
            // CAPS_LOCK only one key, so always choose the left key for remapping.
            if (isKeyCapsLock(mActivity, mKeyDefaultName)) {
                inputManager.remapModifierKey(fromKeys[0], toKeys[0]);
            }
            // Remap KEY_LEFT and KEY_RIGHT to CAPS_LOCK.
            if (!isKeyCapsLock(mActivity, mKeyDefaultName)
                    && isKeyCapsLock(mActivity, selectedItem)) {
                inputManager.remapModifierKey(fromKeys[0], toKeys[0]);
                inputManager.remapModifierKey(fromKeys[1], toKeys[0]);
            }
            // Auto handle left and right keys remapping.
            if (!isKeyCapsLock(mActivity, mKeyDefaultName)
                    && !isKeyCapsLock(mActivity, selectedItem)) {
                inputManager.remapModifierKey(fromKeys[0], toKeys[0]);
                inputManager.remapModifierKey(fromKeys[1], toKeys[1]);
            }
        }
        mActivity.recreate();
    }

    /** The name with the sign that stands on the keyboard's own key, when the device knows one. */
    private CharSequence withSign(CharSequence name, Drawable sign) {
        if (sign == null) {
            return name;
        }
        Drawable drawn = sign.mutate();
        int size = Math.round(mActivity.getResources().getDisplayMetrics().scaledDensity * 18);
        drawn.setBounds(0, 0, size, size);
        drawn.setTint(Utils.getColorAttrDefaultColor(mActivity, android.R.attr.textColorPrimary));
        SpannableStringBuilder words = new SpannableStringBuilder(name).append("  ");
        words.append(" ", new ImageSpan(drawn, ImageSpan.ALIGN_CENTER),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return words;
    }

    private void logMetricsForRemapping(String selectedItem) {
        if (mKeyDefaultName.equals("Caps lock")) {
            mMetricsFeatureProvider.action(
                    mActivity, SettingsEnums.ACTION_FROM_CAPS_LOCK_TO, selectedItem);
        }

        if (mKeyDefaultName.equals("Ctrl")) {
            mMetricsFeatureProvider.action(
                    mActivity, SettingsEnums.ACTION_FROM_CTRL_TO, selectedItem);
        }

        if (mKeyDefaultName.equals("Action key")) {
            mMetricsFeatureProvider.action(
                    mActivity, SettingsEnums.ACTION_FROM_ACTION_KEY_TO, selectedItem);
        }

        if (mKeyDefaultName.equals("Alt")) {
            mMetricsFeatureProvider.action(
                    mActivity, SettingsEnums.ACTION_FROM_ALT_TO, selectedItem);
        }
    }

    private static boolean isKeyCapsLock(Context context, String key) {
        return key.equals(context.getString(R.string.modifier_keys_caps_lock));
    }
}
