/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.settings.biometrics;

import android.annotation.NonNull;
import android.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import android.app.Dialog;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import androidx.fragment.app.FragmentActivity;

import com.android.settings.R;
import com.android.settings.Utils;
import com.android.settings.core.instrumentation.InstrumentedDialogFragment;

/** Initializes and shows biometric error dialogs related to identity check. */
public class IdentityCheckBiometricErrorDialog extends InstrumentedDialogFragment {
    private static final String TAG = "BiometricErrorDialog";

    private static final String KEY_ERROR_CODE = "key_error_code";
    private static final String KEY_TWO_FACTOR_AUTHENTICATION = "key_two_factor_authentication";
    private static final String KEY_FINISH_ACTIVITY = "key_finish_activity";

    private String mActionIdentityCheckSettings = Settings.ACTION_SETTINGS;
    private String mIdentityCheckSettingsPackageName;
    @Nullable private BroadcastReceiver mBroadcastReceiver;
    private boolean mShouldFinishActivity = false;

    @NonNull
    @Override
    public Dialog onCreateDialog(
            @Nullable Bundle savedInstanceState) {
        final AlertDialog.Builder alertDialogBuilder = new AlertDialog.Builder(getActivity());
        final boolean isLockoutError = getArguments().getString(KEY_ERROR_CODE).equals(
                Utils.BiometricStatus.LOCKOUT.name());
        final boolean twoFactorAuthentication = getArguments().getBoolean(
                KEY_TWO_FACTOR_AUTHENTICATION);
        final String identityCheckSettingsAction = getActivity().getString(
                com.android.internal.R.string.identity_check_settings_action);
        mActionIdentityCheckSettings = identityCheckSettingsAction.isEmpty()
                ? mActionIdentityCheckSettings : identityCheckSettingsAction;
        mIdentityCheckSettingsPackageName = getActivity().getString(
                com.android.internal.R.string.identity_check_settings_package_name);
        mShouldFinishActivity = getArguments().getBoolean(
                KEY_FINISH_ACTIVITY);

        // Loxy (417.4): the alert's own title and text; the way to the setting is a button
        alertDialogBuilder.setTitle(isLockoutError
                ? R.string.identity_check_lockout_error_title
                : R.string.identity_check_general_error_title);
        alertDialogBuilder.setMessage(!isLockoutError
                ? R.string.identity_check_general_error_description_1
                : twoFactorAuthentication
                        ? R.string.identity_check_lockout_error_two_factor_auth_description_1
                        : R.string.identity_check_lockout_error_description_1);
        setPositiveButton(alertDialogBuilder, isLockoutError, twoFactorAuthentication);
        if (isLockoutError && !twoFactorAuthentication) {
            alertDialogBuilder.setNegativeButton(R.string.identity_check_biometric_error_cancel,
                    (dialog, which) -> dialog.dismiss());
        }
        alertDialogBuilder.setNeutralButton(R.string.go_to_identity_check,
                (dialog, which) -> openIdentityCheckSettings());
        if (isLockoutError) {
            mBroadcastReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (intent.getAction().equals(Intent.ACTION_SCREEN_OFF)) {
                        dismiss();
                    }
                }
            };
            getContext().registerReceiver(mBroadcastReceiver,
                    new IntentFilter(Intent.ACTION_SCREEN_OFF));
        }

        return alertDialogBuilder.create();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (mBroadcastReceiver != null) {
            getContext().unregisterReceiver(mBroadcastReceiver);
            mBroadcastReceiver = null;
        }
        if (mShouldFinishActivity && getActivity() != null) {
            getActivity().finish();
        }
    }

    /**
     * Shows an error dialog to prompt the user to resolve biometric errors for identity check.
     * @param fragmentActivity calling activity
     * @param errorCode refers to the biometric error
     * @param twoFactorAuthentication if the surface requests LSKF before identity check auth
     */
    public static void showBiometricErrorDialog(FragmentActivity fragmentActivity,
            Utils.BiometricStatus errorCode, boolean twoFactorAuthentication) {
        showBiometricErrorDialog(fragmentActivity, errorCode, twoFactorAuthentication,
                false /* finishActivityOnDismiss */);
    }

    /**
     * Shows an error dialog to prompt the user to resolve biometric errors for identity check.
     * Finishes the activity once the dialog is dismissed.
     * @param fragmentActivity calling activity
     * @param errorCode refers to the biometric error
     */
    public static void showBiometricErrorDialogAndFinishActivityOnDismiss(
            FragmentActivity fragmentActivity, Utils.BiometricStatus errorCode) {
        showBiometricErrorDialog(fragmentActivity, errorCode, true /* twoFactorAuthentication */,
                true /* finishActivityOnDismiss */);
    }

    private static void showBiometricErrorDialog(FragmentActivity fragmentActivity,
            Utils.BiometricStatus errorCode, boolean twoFactorAuthentication,
            boolean finishActivityOnDismiss) {
        final IdentityCheckBiometricErrorDialog identityCheckBiometricErrorDialog =
                new IdentityCheckBiometricErrorDialog();
        final Bundle args = new Bundle();
        args.putCharSequence(KEY_ERROR_CODE, errorCode.name());
        args.putBoolean(KEY_TWO_FACTOR_AUTHENTICATION, twoFactorAuthentication);
        args.putBoolean(KEY_FINISH_ACTIVITY, finishActivityOnDismiss);
        identityCheckBiometricErrorDialog.setArguments(args);
        identityCheckBiometricErrorDialog.show(fragmentActivity.getSupportFragmentManager(),
                IdentityCheckBiometricErrorDialog.class.getName());
    }

    private void openIdentityCheckSettings() {
        final Intent intent = new Intent(mActionIdentityCheckSettings);
        if (!TextUtils.isEmpty(mIdentityCheckSettingsPackageName)) {
            intent.setPackage(mIdentityCheckSettingsPackageName);
        }
        if (getActivity().getPackageManager().resolveActivity(intent, 0 /* flags */) != null) {
            startActivity(intent);
        } else {
            Log.e(TAG, "Identity check settings intent could not be resolved.");
        }
    }

    private void setPositiveButton(AlertDialog.Builder alertDialogBuilder, boolean lockout,
            boolean twoFactorAuthentication) {
        if (lockout) {
            if (twoFactorAuthentication) {
                alertDialogBuilder.setPositiveButton((R.string.okay),
                        (dialog, which) -> dialog.dismiss());
            } else {
                DevicePolicyManager devicePolicyManager = (DevicePolicyManager)
                        getContext().getSystemService(Context.DEVICE_POLICY_SERVICE);
                alertDialogBuilder.setPositiveButton(
                        R.string.identity_check_lockout_error_lock_screen,
                        (dialog, which) -> {
                            dialog.dismiss();
                            devicePolicyManager.lockNow();
                        });
            }
        } else {
            alertDialogBuilder.setPositiveButton(R.string.identity_check_biometric_error_ok,
                    (dialog, which) -> dialog.dismiss());
        }
    }

    @Override
    public int getMetricsCategory() {
        return 0;
    }
}
