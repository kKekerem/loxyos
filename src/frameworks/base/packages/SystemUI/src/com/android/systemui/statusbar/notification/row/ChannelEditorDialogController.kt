/*
 * Copyright (C) 2019 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.row

import android.app.INotificationManager
import android.app.NotificationChannel
import android.app.NotificationChannel.DEFAULT_CHANNEL_ID
import android.app.NotificationChannelGroup
import android.app.NotificationManager.IMPORTANCE_LOW
import android.app.NotificationManager.IMPORTANCE_NONE
import android.app.NotificationManager.Importance
import android.content.Context
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.View
import com.android.internal.annotations.VisibleForTesting
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.loxy.notification.LoxyChannelsPage
import com.android.systemui.loxy.qs.LoxyTileSheet
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeDialogContextInteractor
import com.android.systemui.statusbar.phone.SystemUIDialog
import javax.inject.Inject

private const val TAG = "ChannelDialogController"

/**
 * ChannelEditorDialogController is the controller for the dialog half-shelf that allows users to
 * quickly turn off channels. It is launched from the NotificationInfo guts view and displays
 * controls for toggling app notifications as well as up to 4 channels from that app like so:
 *
 * APP TOGGLE <on/off>
 * - Channel from which we launched <on/off>
 * - <on/off>
 * - the next 3 channels sorted alphabetically for that app <on/off>
 * - <on/off>
 */
@SysUISingleton
class ChannelEditorDialogController
@Inject
constructor(
    private val shadeDialogContextInteractor: ShadeDialogContextInteractor,
    private val noMan: INotificationManager,
    private val dialogBuilder: ChannelEditorDialog.Builder,
) {

    private var prepared = false
    private lateinit var dialog: ChannelEditorDialog

    private var appIcon: Drawable? = null
    private var appUid: Int? = null
    private var packageName: String? = null
    private var appName: String? = null
    private var channel: NotificationChannel? = null
    private var onSettingsClickListener: NotificationInfo.OnSettingsClickListener? = null

    // Caller should set this if they care about when we dismiss
    var onFinishListener: OnChannelEditorDialogFinishedListener? = null

    // Channels handed to us from NotificationInfo
    @VisibleForTesting internal val channelList = mutableListOf<NotificationChannel>()

    // Map from NotificationChannel to importance
    private val edits = mutableMapOf<NotificationChannel, Int>()
    private var appNotificationsEnabled = true
    // System settings for app notifications
    private var appNotificationsCurrentlyEnabled: Boolean? = null

    // Keep a mapping of NotificationChannel.getGroup() to the actual group name for display
    @VisibleForTesting internal val groupNameLookup = hashMapOf<String, CharSequence>()
    private val channelGroupList = mutableListOf<NotificationChannelGroup>()

    /**
     * Give the controller all the information it needs to present the dialog for a given app. Does
     * a bunch of querying of NoMan, but won't present anything yet
     */
    fun prepareDialogForApp(
        appName: String,
        packageName: String,
        uid: Int,
        channel: NotificationChannel,
        appIcon: Drawable?,
        onSettingsClickListener: NotificationInfo.OnSettingsClickListener?,
    ) {
        this.appName = appName
        this.packageName = packageName
        this.appUid = uid
        this.appIcon = appIcon
        this.appNotificationsEnabled = checkAreAppNotificationsOn()
        this.onSettingsClickListener = onSettingsClickListener
        this.channel = channel
        // what was turned and then not applied does not go to the next app
        edits.clear()

        // These will always start out the same
        appNotificationsCurrentlyEnabled = appNotificationsEnabled

        channelGroupList.clear()
        channelGroupList.addAll(fetchNotificationChannelGroups())
        buildGroupNameLookup()
        populateChannelList()
        initDialog()

        prepared = true
    }

    private fun buildGroupNameLookup() {
        channelGroupList.forEach { group ->
            if (group.id != null) {
                groupNameLookup[group.id] = group.name
            }
        }
    }

    private fun populateChannelList() {
        channelList.clear()
        if (DEFAULT_CHANNEL_ID != channel!!.id) {
            channelList.add(0, channel!!)
            channelList.addAll(
                getDisplayableChannels(channelGroupList.asSequence())
                    .filterNot { it.id == channel!!.id }
                    .distinct()
            )
        }
    }

    private fun getDisplayableChannels(
        groupList: Sequence<NotificationChannelGroup>
    ): Sequence<NotificationChannel> {
        val channels =
            groupList.flatMap { group ->
                group.channels
                    .asSequence()
                    .sortedWith(compareBy { group.name?.toString() ?: group.id })
                    .filterNot { channel -> channel.isImportanceLockedByCriticalDeviceFunction }
            }

        // TODO: sort these by avgSentWeekly, but for now let's just do alphabetical (why not)
        return channels.sortedWith(compareBy { it.name?.toString() ?: it.id })
    }

    fun show() {
        if (!prepared) {
            throw IllegalStateException("Must call prepareDialogForApp() before calling show()")
        }
        dialog.show()
    }

    /** Close the dialog without saving. For external callers */
    fun close() {
        done()
    }

    private fun done() {
        resetState()
        dialog.dismiss()
    }

    private fun resetState() {
        appIcon = null
        appUid = null
        packageName = null
        appName = null
        appNotificationsCurrentlyEnabled = null

        edits.clear()
        channelList.clear()
        groupNameLookup.clear()
    }

    fun groupNameForId(groupId: String?): CharSequence {
        return groupNameLookup[groupId] ?: ""
    }

    fun proposeEditForChannel(channel: NotificationChannel, @Importance edit: Int) {
        if (channel.importance == edit) {
            edits.remove(channel)
        } else {
            edits[channel] = edit
        }

        dialog.updateDoneButtonText(hasChanges())
    }

    fun proposeSetAppNotificationsEnabled(enabled: Boolean) {
        appNotificationsEnabled = enabled
        dialog.updateDoneButtonText(hasChanges())
    }

    fun areAppNotificationsEnabled(): Boolean {
        return appNotificationsEnabled
    }

    private fun hasChanges(): Boolean {
        return edits.isNotEmpty() || (appNotificationsEnabled != appNotificationsCurrentlyEnabled)
    }

    @Suppress("unchecked_cast")
    private fun fetchNotificationChannelGroups(): List<NotificationChannelGroup> {
        return try {
            noMan.getRecentBlockedNotificationChannelGroupsForPackage(packageName!!, appUid!!).list
                as? List<NotificationChannelGroup> ?: listOf()
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching channel groups", e)
            listOf()
        }
    }

    private fun checkAreAppNotificationsOn(): Boolean {
        return try {
            noMan.areNotificationsEnabledForPackage(packageName!!, appUid!!)
        } catch (e: Exception) {
            Log.e(TAG, "Error calling NoMan", e)
            false
        }
    }

    private fun applyAppNotificationsOn(b: Boolean) {
        try {
            noMan.setNotificationsEnabledForPackage(packageName!!, appUid!!, b)
        } catch (e: Exception) {
            Log.e(TAG, "Error calling NoMan", e)
        }
    }

    private fun setChannelImportance(channel: NotificationChannel, importance: Int) {
        try {
            channel.importance = importance
            noMan.updateNotificationChannelForPackage(packageName!!, appUid!!, channel)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to update notification importance", e)
        }
    }

    @VisibleForTesting
    fun apply() {
        for ((channel, importance) in edits) {
            if (channel.importance != importance) {
                setChannelImportance(channel, importance)
            }
        }

        if (appNotificationsEnabled != appNotificationsCurrentlyEnabled) {
            applyAppNotificationsOn(appNotificationsEnabled)
        }
    }

    @VisibleForTesting
    fun launchSettings(sender: View) {
        onSettingsClickListener?.onClick(sender, channel, appUid!!)
    }

    private fun initDialog() {
        dialogBuilder.setContext(shadeDialogContextInteractor.context)
        dialog = dialogBuilder.build()
        // Loxy 372: a glass page of Stüdyo's lines and switches
        dialog.fill(
            title = appName.orEmpty(),
            icon = appIcon,
            allowed = appNotificationsEnabled,
            kinds =
                channelList.map { kind ->
                    LoxyChannelsPage.Kind(
                        name = kind.name?.toString().orEmpty(),
                        more = lineOf(kind),
                        on = kind.importance != IMPORTANCE_NONE,
                        turned = { on ->
                            proposeEditForChannel(
                                kind,
                                if (on) kind.originalImportance.coerceAtLeast(IMPORTANCE_LOW) else IMPORTANCE_NONE,
                            )
                        },
                    )
                },
            all = ::proposeSetAppNotificationsEnabled,
            apply = {
                apply()
                done()
            },
            settings = {
                launchSettings(it)
                done()
            },
            gone = { onFinishListener?.onChannelEditorDialogFinished() },
        )
    }

    /** The kind one came from says so (it stands first); the others say their group. */
    private fun lineOf(kind: NotificationChannel): String? {
        val group = kind.group?.let { groupNameForId(it).toString() }?.takeIf { it.isNotBlank() }
        if (kind.id != channel?.id) return group
        return listOfNotNull(shadeDialogContextInteractor.context.getString(R.string.loxy_channels_this), group).joinToString(" · ")
    }
}

/** The window of [LoxyChannelsPage]. */
class ChannelEditorDialog(private val window: SystemUIDialog) {
    private var page: LoxyChannelsPage? = null

    fun fill(
        title: String,
        icon: Drawable?,
        allowed: Boolean,
        kinds: List<LoxyChannelsPage.Kind>,
        all: (Boolean) -> Unit,
        apply: () -> Unit,
        settings: (View) -> Unit,
        gone: () -> Unit,
    ) {
        val page = LoxyChannelsPage(window.context, icon, allowed, kinds, all, apply)
        this.page = page
        val sheet = LoxyTileSheet(window.context, page, window::dismiss, settings)
        sheet.title = title
        // Prevent a11y readers from reading the first element in the dialog twice
        window.setTitle("\u00A0")
        window.setContentView(sheet)
        window.setCanceledOnTouchOutside(true)
        window.setOnDismissListener { gone() }
    }

    fun show() = window.show()

    fun dismiss() = window.dismiss()

    fun updateDoneButtonText(hasChanges: Boolean) {
        page?.changed = hasChanges
    }

    class Builder @Inject constructor(private val factory: SystemUIDialog.Factory) {
        private lateinit var context: Context

        fun setContext(context: Context): Builder {
            this.context = context
            return this
        }

        fun build(): ChannelEditorDialog = ChannelEditorDialog(factory.create(context))
    }
}

interface OnChannelEditorDialogFinishedListener {
    fun onChannelEditorDialogFinished()
}
