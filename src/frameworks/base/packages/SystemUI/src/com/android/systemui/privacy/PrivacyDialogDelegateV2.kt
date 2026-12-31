/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.privacy

import android.content.Context
import android.content.Intent
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.os.Bundle
import android.text.TextUtils
import androidx.annotation.WorkerThread
import com.android.systemui.loxy.qs.LoxyPrivacyPage
import com.android.systemui.loxy.qs.LoxyTileSheet
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dialog to show ongoing and recent app ops element.
 *
 * @param context A context to create the dialog
 * @param list list of elements to show in the dialog. The elements will show in the same order they
 *   appear in the list
 * @param manageApp a callback to start an activity for a given package name, user id, and intent
 * @param closeApp a callback to close an app for a given package name, user id
 * @param openPrivacyDashboard a callback to open the privacy dashboard
 * @see PrivacyDialogControllerV2
 */
class PrivacyDialogDelegateV2
@AssistedInject
constructor(
    @Assisted private val context: Context,
    @Assisted private val list: List<PrivacyElement>,
    @Assisted private val manageApp: (String, Int, Intent) -> Unit,
    @Assisted private val closeApp: (String, Int) -> Unit,
    @Assisted private val openPrivacyDashboard: () -> Unit,
    private val systemUIDialogFactory: SystemUIDialog.Factory,
) : SystemUIDialog.Delegate {

    private val dismissListeners = mutableListOf<WeakReference<OnDialogDismissed>>()
    private val dismissed = AtomicBoolean(false)

    /**
     * Add a listener that will be called when the dialog is dismissed.
     *
     * If the dialog has already been dismissed, the listener will be called immediately, in the
     * same thread.
     */
    fun addOnDismissListener(listener: OnDialogDismissed) {
        if (dismissed.get()) {
            listener.onDialogDismissed()
        } else {
            dismissListeners.add(WeakReference(listener))
        }
    }

    override fun createDialog(): SystemUIDialog = systemUIDialogFactory.create(this, context)

    override fun onStop(dialog: SystemUIDialog) {
        dismissed.set(true)
        val iterator = dismissListeners.iterator()
        while (iterator.hasNext()) {
            val el = iterator.next()
            iterator.remove()
            el.get()?.onDialogDismissed()
        }
    }

    // Loxy 372: the lines of every page the panel opens, with their colours
    override fun onCreate(dialog: SystemUIDialog, savedInstanceState: Bundle?) {
        val page = LoxyPrivacyPage(dialog.context, openPrivacyDashboard)
        page.show(list.map(::useOf))
        val sheet = LoxyTileSheet(dialog.context, page, dialog::dismiss, settings = null)
        sheet.title = context.getString(R.string.privacy_dialog_title)
        dialog.setTitle(R.string.privacy_dialog_title)
        dialog.setContentView(sheet)
    }

    private fun useOf(element: PrivacyElement) =
        LoxyPrivacyPage.Use(
            type = element.type,
            name = context.packageManager.getDefaultPermGroupLabel(element.permGroupName).toString(),
            usage = getUsageText(element),
            now = element.isActive,
            app = "${element.packageName}/${element.userId}",
            open = { manageApp(element.packageName, element.userId, element.navigationIntent) }.takeIf { !element.isPhoneCall },
            openSays =
                context.getString(
                    if (element.isService) R.string.privacy_dialog_manage_service
                    else R.string.privacy_dialog_manage_permissions
                ),
            close =
                { closeApp(element.packageName, element.userId) }
                    .takeIf { element.isActive && !element.isService && !element.isPhoneCall },
            closed = context.getString(R.string.privacy_dialog_close_app_message, element.applicationName),
        )

    private fun getUsageText(element: PrivacyElement) =
        if (element.isPhoneCall) {
            val phoneCallResId =
                if (element.isActive) R.string.privacy_dialog_active_call_usage
                else R.string.privacy_dialog_recent_call_usage
            context.getString(phoneCallResId)
        } else if (element.attributionLabel == null && element.proxyLabel == null) {
            val usageResId: Int =
                if (element.isActive) R.string.privacy_dialog_active_app_usage
                else R.string.privacy_dialog_recent_app_usage
            context.getString(usageResId, element.applicationName)
        } else if (element.attributionLabel == null || element.proxyLabel == null) {
            val singleUsageResId: Int =
                if (element.isActive) R.string.privacy_dialog_active_app_usage_1
                else R.string.privacy_dialog_recent_app_usage_1
            context.getString(
                singleUsageResId,
                element.applicationName,
                element.attributionLabel ?: element.proxyLabel,
            )
        } else {
            val doubleUsageResId: Int =
                if (element.isActive) R.string.privacy_dialog_active_app_usage_2
                else R.string.privacy_dialog_recent_app_usage_2
            context.getString(
                doubleUsageResId,
                element.applicationName,
                element.attributionLabel,
                element.proxyLabel,
            )
        }

    companion object {
        /**
         * Gets a permission group's label from the system.
         *
         * @param groupName The name of the permission group whose label we want
         * @return The permission group's label, or the group name, if the group is invalid
         */
        @WorkerThread
        private fun PackageManager.getDefaultPermGroupLabel(groupName: String): CharSequence {
            val groupInfo = getGroupInfo(groupName) ?: return groupName
            return groupInfo.loadSafeLabel(
                this,
                0f,
                TextUtils.SAFE_STRING_FLAG_FIRST_LINE or TextUtils.SAFE_STRING_FLAG_TRIM,
            )
        }

        /**
         * Get the [infos][PackageItemInfo] for the given permission group.
         *
         * @param groupName the group
         * @return The info of permission group or null if the group does not have runtime
         *   permissions.
         */
        @WorkerThread
        private fun PackageManager.getGroupInfo(groupName: String): PackageItemInfo? {
            try {
                return getPermissionGroupInfo(groupName, 0)
            } catch (e: NameNotFoundException) {
                /* ignore */
            }
            try {
                return getPermissionInfo(groupName, 0)
            } catch (e: NameNotFoundException) {
                /* ignore */
            }
            return null
        }
    }

    /**  */
    data class PrivacyElement(
        val type: PrivacyType,
        val packageName: String,
        val userId: Int,
        val applicationName: CharSequence,
        val attributionTag: CharSequence?,
        val attributionLabel: CharSequence?,
        val proxyLabel: CharSequence?,
        val lastActiveTimestamp: Long,
        val isActive: Boolean,
        val isPhoneCall: Boolean,
        val isService: Boolean,
        val permGroupName: String,
        val navigationIntent: Intent,
    ) {
        private val builder = StringBuilder("PrivacyElement(")

        init {
            builder.append("type=${type.logName}")
            builder.append(", packageName=$packageName")
            builder.append(", userId=$userId")
            builder.append(", appName=$applicationName")
            if (attributionTag != null) {
                builder.append(", attributionTag=$attributionTag")
            }
            if (attributionLabel != null) {
                builder.append(", attributionLabel=$attributionLabel")
            }
            if (proxyLabel != null) {
                builder.append(", proxyLabel=$proxyLabel")
            }
            builder.append(", lastActive=$lastActiveTimestamp")
            if (isActive) {
                builder.append(", active")
            }
            if (isPhoneCall) {
                builder.append(", phoneCall")
            }
            if (isService) {
                builder.append(", service")
            }
            builder.append(", permGroupName=$permGroupName")
            builder.append(", navigationIntent=$navigationIntent)")
        }

        override fun toString(): String = builder.toString()
    }

    /**  */
    interface OnDialogDismissed {
        fun onDialogDismissed()
    }

    @AssistedFactory
    interface Factory {

        fun create(
            context: Context,
            list: List<PrivacyElement>,
            manageApp: (String, Int, Intent) -> Unit,
            closeApp: (String, Int) -> Unit,
            openPrivacyDashboard: () -> Unit,
        ): PrivacyDialogDelegateV2
    }
}
