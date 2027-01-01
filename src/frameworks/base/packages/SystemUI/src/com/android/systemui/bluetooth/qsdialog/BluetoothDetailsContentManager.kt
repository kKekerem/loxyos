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

package com.android.systemui.bluetooth.qsdialog

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import com.android.internal.logging.UiEventLogger
import com.android.settingslib.bluetooth.LocalBluetoothLeBroadcast
import com.android.systemui.Prefs
import com.android.systemui.animation.DialogTransitionAnimator
import com.android.systemui.bluetooth.ui.viewModel.BluetoothDetailsContentViewModel
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.loxy.qs.LoxyBluetoothPage
import com.android.systemui.loxy.qs.present
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.util.ListenerSet
import com.android.systemui.util.annotations.DeprecatedSysuiVisibleForTesting
import com.android.systemui.util.time.SystemClock
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeviceItemClick(val deviceItem: DeviceItem, val clickedView: View, val target: Target) {
    enum class Target {
        ENTIRE_ROW,
        ACTION_ICON,
    }
}

/** View content manager for showing active, connected and saved bluetooth devices. */
class BluetoothDetailsContentManager
@AssistedInject
constructor(
    @Assisted private val initialUiProperties: BluetoothDetailsContentViewModel.UiProperties,
    @Assisted private val cachedContentHeight: Int,
    @Assisted private val isInDialog: Boolean,
    @Assisted private val doneButtonCallback: () -> Unit,
    @Main private val mainDispatcher: CoroutineDispatcher,
    private val systemClock: SystemClock,
    private val uiEventLogger: UiEventLogger,
    private val logger: BluetoothTileDialogLogger,
    private val dialogTransitionAnimator: DialogTransitionAnimator,
    private val activityStarter: ActivityStarter,
) : BluetoothTileDialogCallback {

    private val mutableBluetoothStateToggle: MutableStateFlow<Boolean?> = MutableStateFlow(null)
    @DeprecatedSysuiVisibleForTesting
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    val bluetoothStateToggle
        get() = mutableBluetoothStateToggle.asStateFlow()

    private val mutableBluetoothAutoOnToggle: MutableStateFlow<Boolean?> = MutableStateFlow(null)
    @DeprecatedSysuiVisibleForTesting
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    val bluetoothAutoOnToggle
        get() = mutableBluetoothAutoOnToggle.asStateFlow()

    private val mutableDeviceItemClick: MutableStateFlow<DeviceItemClick?> = MutableStateFlow(null)
    @DeprecatedSysuiVisibleForTesting
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    val deviceItemClick
        get() = mutableDeviceItemClick.asStateFlow()

    private val mutableContentHeight: MutableStateFlow<Int?> = MutableStateFlow(null)
    @DeprecatedSysuiVisibleForTesting
    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    val contentHeight
        get() = mutableContentHeight.asStateFlow()

    private var lastUiUpdateMs: Long = -1

    private lateinit var coroutineScope: CoroutineScope

    interface Listener {
        /**
         * Called when the Bluetooth details UI content is updated.
         */
        fun onContentUpdated()
    }

    private val listeners = ListenerSet<Listener>()

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    // Loxy 384.9: the page is made of the Loxy parts, the same one in the panel and in the window
    private lateinit var page: LoxyBluetoothPage

    @AssistedFactory
    interface Factory {
        fun create(
            initialUiProperties: BluetoothDetailsContentViewModel.UiProperties,
            cachedContentHeight: Int,
            isInDialog: Boolean,
            doneButtonCallback: () -> Unit,
        ): BluetoothDetailsContentManager
    }

    fun bind(
        page: LoxyBluetoothPage,
        dialog: SystemUIDialog?,
        coroutineScope: CoroutineScope,
        detailsUIState: BluetoothDetailsContentViewModel.DetailsUIState,
    ) {
        this.page = page
        this.coroutineScope = coroutineScope

        setupSwitches()
        page.all.setOnClickListener { onSeeAllClicked(it) }
        page.pair.setOnClickListener { onPairNewDeviceClicked(it) }
        page.listenTogether.setOnClickListener { onAudioSharingButtonClicked(it) }
        // The window opens as high as it was the last time, so it does not grow while the devices are being read. In
        // the panel `TileDetails` sees to that.
        if (isInDialog && cachedContentHeight > 0) page.minimumHeight = cachedContentHeight

        updateDetailsUI(dialog, detailsUIState)
    }

    private fun updateDetailsUI(
        dialog: SystemUIDialog?,
        detailsUIState: BluetoothDetailsContentViewModel.DetailsUIState,
    ) {
        coroutineScope.launch {
            var updateDialogUiJob: Job? = null

            detailsUIState.deviceItem
                .filterNotNull()
                .onEach {
                    updateDialogUiJob?.cancel()
                    updateDialogUiJob = launch {
                        onDeviceItemUpdated(it.deviceItem, it.showSeeAll, it.showPairNewDevice)
                    }
                }
                .launchIn(this)

            detailsUIState.audioSharingButton
                .filterNotNull()
                .onEach { onAudioSharingButtonUpdated(it.visibility, it.label, it.isActive) }
                .launchIn(this)

            detailsUIState.bluetoothState
                .filterNotNull()
                .onEach { onBluetoothStateUpdated(it.isEnabled, it.uiProperties) }
                .launchIn(this)

            detailsUIState.bluetoothAutoOn
                .filterNotNull()
                .onEach { onBluetoothAutoOnUpdated(it.isEnabled, it.infoResId) }
                .launchIn(this)
            produce<Unit> { awaitClose { dialog?.cancel() } }
        }
    }

    fun start() {
        lastUiUpdateMs = systemClock.elapsedRealtime()
    }

    fun releaseView() {
        listeners.forEach { listeners.remove(it) }
        mutableContentHeight.value = page.height
    }

    override fun onSeeAllClicked(view: View) {
        uiEventLogger.log(BluetoothTileDialogUiEvent.SEE_ALL_CLICKED)
        startSettingsActivity(Intent(ACTION_PREVIOUSLY_CONNECTED_DEVICE), view)
    }

    override fun onPairNewDeviceClicked(view: View) {
        uiEventLogger.log(BluetoothTileDialogUiEvent.PAIR_NEW_DEVICE_CLICKED)
        startSettingsActivity(Intent(ACTION_PAIR_NEW_DEVICE), view)
    }

    override fun onAudioSharingButtonClicked(view: View) {
        uiEventLogger.log(BluetoothTileDialogUiEvent.BLUETOOTH_AUDIO_SHARING_BUTTON_CLICKED)
        val intent =
            Intent(ACTION_AUDIO_SHARING).apply {
                putExtra(
                    EXTRA_SHOW_FRAGMENT_ARGUMENTS,
                    Bundle().apply {
                        putBoolean(LocalBluetoothLeBroadcast.EXTRA_START_LE_AUDIO_SHARING, true)
                    },
                )
            }
        startSettingsActivity(intent, view)
    }

    suspend fun onDeviceItemUpdated(
        deviceItem: List<DeviceItem>,
        showSeeAll: Boolean,
        showPairNewDevice: Boolean,
    ) {
        withContext(mainDispatcher) {
            val start = systemClock.elapsedRealtime()
            page.minimumHeight = 0
            page.devices(
                deviceItem,
                tap = { item, view ->
                    mutableDeviceItemClick.value =
                        DeviceItemClick(item, view, DeviceItemClick.Target.ENTIRE_ROW)
                    uiEventLogger.log(BluetoothTileDialogUiEvent.DEVICE_CLICKED)
                },
                open = { item, view ->
                    mutableDeviceItemClick.value =
                        DeviceItemClick(item, view, DeviceItemClick.Target.ACTION_ICON)
                },
            )
            page.around(more = showSeeAll, pairing = showPairNewDevice)
            page.ready()
            lastUiUpdateMs = systemClock.elapsedRealtime()
            logger.logDeviceUiUpdate(lastUiUpdateMs - start, deviceItem)
            listeners.forEach { it.onContentUpdated() }
        }
    }

    fun onBluetoothStateUpdated(
        isEnabled: Boolean,
        uiProperties: BluetoothDetailsContentViewModel.UiProperties,
    ) {
        // the same wish may come again later
        mutableBluetoothStateToggle.value = null
        page.bluetoothSwitch.on = isEnabled
        showTomorrow(uiProperties)
    }

    /** Bluetooth is off and can come back by itself tomorrow. */
    private fun showTomorrow(uiProperties: BluetoothDetailsContentViewModel.UiProperties) {
        val there = uiProperties.autoOnToggleVisibility == View.VISIBLE
        page.tomorrow.present(there)
        page.tomorrowNote.present(there)
    }

    fun onBluetoothAutoOnUpdated(isEnabled: Boolean, @StringRes infoResId: Int) {
        page.tomorrowSwitch.on = isEnabled
        page.tomorrowNote.setText(infoResId)
    }

    fun onAudioSharingButtonUpdated(visibility: Int, label: String?, isActive: Boolean) {
        page.listenTogether(visibility == View.VISIBLE, label, isActive)
    }

    fun startSettingsActivity(intent: Intent, view: View) {
        if (coroutineScope.isActive) {
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            val controller = dialogTransitionAnimator.createActivityTransitionController(view)
            // The controller will be null when the screen is locked and going to show the
            // primary bouncer. In this case we dismiss the dialog manually.
            if (controller == null) {
                coroutineScope.cancel()
            }
            activityStarter.postStartActivityDismissingKeyguard(intent, 0, controller)
        }
    }

    private fun setupSwitches() {
        page.bluetoothSwitch.turned = { isChecked ->
            mutableBluetoothStateToggle.value = isChecked
            logger.logBluetoothState(BluetoothStateStage.USER_TOGGLED, isChecked.toString())
            uiEventLogger.log(BluetoothTileDialogUiEvent.BLUETOOTH_TOGGLE_CLICKED)
        }
        page.bluetoothSwitch.given = { mutableBluetoothStateToggle.value = null }
        page.tomorrowSwitch.turned = { isChecked ->
            mutableBluetoothAutoOnToggle.value = isChecked
            uiEventLogger.log(BluetoothTileDialogUiEvent.BLUETOOTH_AUTO_ON_TOGGLE_CLICKED)
        }
        showTomorrow(initialUiProperties)
    }

    internal companion object {
        private const val EXTRA_SHOW_FRAGMENT_ARGUMENTS = ":settings:show_fragment_args"
        const val CONTENT_HEIGHT_PREF_KEY = Prefs.Key.BLUETOOTH_TILE_DIALOG_CONTENT_HEIGHT
        const val ACTION_BLUETOOTH_DEVICE_DETAILS =
            "com.android.settings.BLUETOOTH_DEVICE_DETAIL_SETTINGS"
        const val ACTION_PREVIOUSLY_CONNECTED_DEVICE =
            "com.android.settings.PREVIOUSLY_CONNECTED_DEVICE"
        const val ACTION_PAIR_NEW_DEVICE = "android.settings.BLUETOOTH_PAIRING_SETTINGS"
        const val ACTION_AUDIO_SHARING = "com.android.settings.BLUETOOTH_AUDIO_SHARING_SETTINGS"
    }
}

interface BluetoothTileDialogCallback {
    fun onSeeAllClicked(view: View)

    fun onPairNewDeviceClicked(view: View)

    fun onAudioSharingButtonClicked(view: View)
}
