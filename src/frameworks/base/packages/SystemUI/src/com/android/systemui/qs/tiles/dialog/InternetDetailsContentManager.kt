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

package com.android.systemui.qs.tiles.dialog

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyDisplayInfo
import android.text.TextUtils
import android.text.method.LinkMovementMethod
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.android.internal.logging.UiEvent
import com.android.internal.logging.UiEventLogger
import com.android.internal.telephony.flags.Flags as telephonyFlags
import com.android.settingslib.satellite.SatelliteDialogUtils.TYPE_IS_WIFI
import com.android.settingslib.satellite.SatelliteDialogUtils.mayStartSatelliteWarningDialog
import com.android.settingslib.wifi.WifiEnterpriseRestrictionUtils
import com.android.settingslib.wifi.WifiUtils
import com.android.systemui.Flags
import com.android.systemui.Prefs
import com.android.systemui.accessibility.floatingmenu.AnnotationLinkSpan
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.loxy.qs.LoxyInternetPage
import com.android.systemui.loxy.qs.present
import com.android.systemui.qs.flags.QsWifiConfig
import com.android.systemui.res.R
import com.android.systemui.statusbar.phone.SystemUIDialog
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.ListenerSet
import com.android.wifi.flags.Flags as wifiFlags
import com.android.wifitrackerlib.WifiEntry
import com.google.common.annotations.VisibleForTesting
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * View content for the Internet tile details that handles all UI interactions and state management.
 */
class InternetDetailsContentManager
@AssistedInject
constructor(
    private val internetDetailsContentController: InternetDetailsContentController,
    @Assisted(CAN_CONFIG_MOBILE_DATA) private val canConfigMobileData: Boolean,
    @Assisted(CAN_CONFIG_WIFI) private val canConfigWifi: Boolean,
    @Assisted(IS_IN_DIALOG) private val isInDialog: Boolean,
    private val uiEventLogger: UiEventLogger,
    @Main private val handler: Handler,
    @Background private val backgroundExecutor: Executor,
    private val keyguard: KeyguardStateController,
    private val userRepository: UserRepository,
) {
    private val isFlagEnabledAndInDialog: Boolean
        get() = Flags.internetDialogDelegateLegacyDeprecation() && isInDialog

    // Lifecycle
    private lateinit var lifecycleRegistry: LifecycleRegistry
    @VisibleForTesting internal var lifecycleOwner: LifecycleOwner? = null
    @VisibleForTesting internal val internetContentData = MutableLiveData<InternetContent>()
    @VisibleForTesting internal var connectedWifiEntry: WifiEntry? = null
    private var dialog: SystemUIDialog? = null
    @VisibleForTesting internal var isProgressBarAnimating = false

    // Loxy 384.9: the page is made of the Loxy parts, the same one in the panel and in the window
    private lateinit var page: LoxyInternetPage
    private var alertDialog: AlertDialog? = null
    private var canChangeWifiState = false
    private var clickJob: Job? = null
    private var wepJob: Job? = null
    private var defaultDataSubId = internetDetailsContentController.defaultDataSubscriptionId
    private var wifiEntries: List<WifiEntry> = emptyList()
    @Volatile private var hasMultipleFullUsers = false
    /** How often the mobile network was to be read, and up to which time the page shows it. */
    private val mobileAsked = AtomicInteger()
    @Volatile private var mobileShown = 0
    @VisibleForTesting internal var hasMoreWifiEntries: Boolean = false
    @VisibleForTesting internal var hasSeeAllClicked: Boolean = false
    private lateinit var context: Context
    private lateinit var coroutineScope: CoroutineScope

    var title by mutableStateOf("")
        private set

    /** Loxy: nothing stands under the title; what there is to say stands where the networks would. */
    val subTitle = ""

    @AssistedFactory
    interface Factory {
        fun create(
            @Assisted(CAN_CONFIG_MOBILE_DATA) canConfigMobileData: Boolean,
            @Assisted(CAN_CONFIG_WIFI) canConfigWifi: Boolean,
            @Assisted(IS_IN_DIALOG) isInDialog: Boolean,
        ): InternetDetailsContentManager
    }

    /**
     * Binds the content manager to the provided content view.
     *
     * This method initializes the lifecycle, views, click listeners, and UI of the details content.
     * It also updates the UI with the current Wi-Fi network information.
     *
     * @param page The page the content manager fills.
     */
    fun bind(page: LoxyInternetPage, dialog: SystemUIDialog?, coroutineScope: CoroutineScope) {
        if (DEBUG) {
            Log.d(TAG, "Bind InternetDetailsContentManager")
        }

        assert(!isFlagEnabledAndInDialog || dialog != null)

        this.page = page
        this.dialog = dialog
        context = page.context
        this.coroutineScope = coroutineScope
        canChangeWifiState = WifiEnterpriseRestrictionUtils.isChangeWifiStateAllowed(context)

        initializeLifecycle()
        initializeViews()
        updateDetailsUI(getStartingInternetContent())
        initializeAndConfigure()
        // the mobile network is asked for in the background; what is known now is on the page already
        updateContent(shouldUpdateMobileNetwork = true)
    }

    /**
     * Initializes the LifecycleRegistry. It sets the initial state of the LifecycleRegistry to
     * Lifecycle.State.CREATED.
     */
    fun initializeLifecycle() {
        // If a lifecycle already exists, destroy it before creating a new one.
        if (::lifecycleRegistry.isInitialized) {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }

        lifecycleOwner =
            object : LifecycleOwner {
                override val lifecycle: Lifecycle
                    get() = lifecycleRegistry
            }
        lifecycleRegistry = LifecycleRegistry(lifecycleOwner!!)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    interface Listener {
        /** Called when the Internet details UI content is updated. */
        fun onContentDataUpdated()
    }

    private val listeners = ListenerSet<Listener>()

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun initializeViews() {
        page.accessibilityPaneTitle = context.getText(R.string.accessibility_desc_quick_settings)
        internetContentData.observe(lifecycleOwner!!) { internetContent ->
            internetContent?.let { updateDetailsUI(it) }
            page.ready()
            listeners.forEach { it.onContentDataUpdated() }
        }
        coroutineScope.launch {
            userRepository.hasMultipleFullUsers.collect { several ->
                if (several != hasMultipleFullUsers) {
                    hasMultipleFullUsers = several
                    updateContent(shouldUpdateMobileNetwork = false)
                }
            }
        }

        page.wifiSwitch.turned = ::handleWifiToggleClicked
        page.connected.setOnClickListener(::onClickConnectedWifi)
        page.all.setOnClickListener(::onClickSeeMoreButton)
        page.mobileSwitch.turned = ::onMobileTurned
        page.operator.setOnClickListener {
            val autoSwitchNonDdsSubId = internetDetailsContentController.getActiveAutoSwitchNonDdsSubId()
            if (autoSwitchNonDdsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                showTurnOffAutoDataSwitchDialog(autoSwitchNonDdsSubId)
            }
            internetDetailsContentController.connectCarrierNetwork()
        }
        if (canConfigMobileData) page.second.setOnClickListener(::onClickConnectedSecondarySub)
        page.share.setOnClickListener { view ->
            if (internetDetailsContentController.mayLaunchShareWifiSettings(connectedWifiEntry, view)) {
                uiEventLogger.log(InternetDetailsEvent.SHARE_WIFI_QS_BUTTON_CLICKED)
            }
        }
        page.add.setOnClickListener { openWifiDialog(null) }
        page.airplane.setOnClickListener { internetDetailsContentController.setAirplaneModeDisabled() }
    }

    /** The window that asks for a network's password, or for a whole network ([key] null). */
    private fun openWifiDialog(key: String?) {
        val intent = WifiUtils.getWifiDialogIntent(key, true /* connectForCaller */)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        internetDetailsContentController.startActivityForDialog(intent)
    }

    private fun onMobileTurned(isChecked: Boolean) {
        if (!isChecked && shouldShowMobileDialog()) {
            page.mobileSwitch.refuse()
            showTurnOffMobileDialog()
        } else if (internetDetailsContentController.isMobileDataEnabled != isChecked) {
            internetDetailsContentController.setMobileDataEnabled(context, defaultDataSubId, isChecked, false)
        }
    }

    /** A network of the list: connect, ask for what is missing, or open its page. */
    private fun onClickNetwork(entry: WifiEntry, view: View) {
        if (entry.connectedState != WifiEntry.CONNECTED_STATE_DISCONNECTED) {
            internetDetailsContentController.launchWifiDetailsSetting(entry.key, view)
            return
        }
        if (wifiFlags.androidVWifiApi() && entry.securityTypes.contains(WifiEntry.SECURITY_WEP)) {
            if (wepJob?.isActive == true) return
            wepJob =
                WifiUtils.checkWepAllowed(
                    context,
                    coroutineScope,
                    entry.ssid ?: entry.title,
                    WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG,
                    { intent -> internetDetailsContentController.startActivityForDialog(intent) },
                    { connect(entry, view) },
                )
            return
        }
        connect(entry, view)
    }

    private fun connect(entry: WifiEntry, view: View) {
        when {
            entry.shouldEditBeforeConnect() -> openWifiDialog(entry.key)
            entry.canConnect() -> internetDetailsContentController.connect(entry)
            // a known network that may not be used
            entry.isSaved -> internetDetailsContentController.launchWifiDetailsSetting(entry.key, view)
        }
    }

    /**
     * This function ensures the component is in the RESUMED state and sets up the internet details
     * content controller.
     *
     * If the component is already in the RESUMED state, this function does nothing.
     */
    fun initializeAndConfigure() {
        // If the current state is RESUMED, it's already initialized.
        if (lifecycleRegistry.currentState == Lifecycle.State.RESUMED) {
            return
        }

        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        internetDetailsContentController.onStart(
            internetDetailsCallback,
            canConfigWifi,
            coroutineScope,
        )
        if (!canConfigWifi) {
            hideWifiViews()
        }
    }

    private fun getTitleText(): String {
        return internetDetailsContentController.getDialogTitleText().toString()
    }

    private fun updateDetailsUI(internetContent: InternetContent) {
        if (DEBUG) {
            Log.d(TAG, "updateDetailsUI ")
        }

        if (!::context.isInitialized) {
            return
        }

        title = getTitleText()

        if (!internetContent.isWifiEnabled) {
            isProgressBarAnimating = false
        }

        updateEthernetUI(internetContent)
        updateMobileUI(internetContent)
        updateWifiUI(internetContent)
        updateNote(internetContent)
        page.airplane.present(internetContent.isAirplaneModeEnabled)
        page.feet()
    }

    private fun getStartingInternetContent(): InternetContent {
        return InternetContent(
            isWifiEnabled = internetDetailsContentController.isWifiEnabled,
            isDeviceLocked = internetDetailsContentController.isDeviceLocked,
            isHeadlessSystemUser = internetDetailsContentController.isHeadlessSystemUser,
        )
    }

    @VisibleForTesting
    internal fun hideWifiViews() {
        isProgressBarAnimating = false
        listOf(page.wifi, page.note, page.connected, page.all, page.share, page.add).forEach { it.present(false) }
        page.networks(emptyList(), false, ::onClickNetwork)
        page.feet()
    }

    /** Networks are being looked for; only a list that is still empty says so. */
    private fun setProgressBarAnimating(isAnimating: Boolean) {
        if (isProgressBarAnimating == isAnimating) return
        isProgressBarAnimating = isAnimating
        updateContent(shouldUpdateMobileNetwork = false)
    }

    private fun showTurnOffAutoDataSwitchDialog(subId: Int) {
        var carrierName: CharSequence? = getMobileNetworkTitle(defaultDataSubId)
        if (TextUtils.isEmpty(carrierName)) {
            carrierName = getDefaultCarrierName()
        }
        alertDialog =
            AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.auto_data_switch_disable_title, carrierName))
                .setMessage(R.string.auto_data_switch_disable_message)
                .setNegativeButton(R.string.auto_data_switch_dialog_negative_button) { _, _ -> }
                .setPositiveButton(R.string.auto_data_switch_dialog_positive_button) { _, _ ->
                    internetDetailsContentController.setAutoDataSwitchMobileDataPolicy(
                        subId,
                        /* enable= */ false,
                    )
                    page.second.present(false)
                }
                .create()
        alertDialog!!.window?.setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG)
        SystemUIDialog.setShowForAllUsers(alertDialog, true)
        SystemUIDialog.registerDismissListener(alertDialog)
        SystemUIDialog.setWindowOnTop(alertDialog, keyguard.isShowing())
        alertDialog!!.show()
    }

    private fun shouldShowMobileDialog(): Boolean {
        val mobileDataTurnedOff =
            Prefs.getBoolean(context, Prefs.Key.QS_HAS_TURNED_OFF_MOBILE_DATA, false)
        return internetDetailsContentController.isMobileDataEnabled && !mobileDataTurnedOff
    }

    private fun getMobileNetworkTitle(subId: Int): CharSequence {
        return internetDetailsContentController.getMobileNetworkTitle(subId)
    }

    private fun showTurnOffMobileDialog() {
        var carrierName: CharSequence? = getMobileNetworkTitle(defaultDataSubId)
        val isInService: Boolean =
            internetDetailsContentController.isVoiceStateInService(defaultDataSubId)
        if (TextUtils.isEmpty(carrierName) || !isInService) {
            carrierName = getDefaultCarrierName()
        }
        alertDialog =
            AlertDialog.Builder(context)
                .setTitle(R.string.mobile_data_disable_title)
                .setMessage(context.getString(R.string.mobile_data_disable_message, carrierName))
                .setNegativeButton(android.R.string.cancel) { _: DialogInterface?, _: Int -> }
                .setPositiveButton(
                    com.android.internal.R.string.alert_windows_notification_turn_off_action
                ) { _: DialogInterface?, _: Int ->
                    internetDetailsContentController.setMobileDataEnabled(
                        context,
                        defaultDataSubId,
                        false,
                        false,
                    )
                    page.mobileSwitch.expect(false)
                    Prefs.putBoolean(context, Prefs.Key.QS_HAS_TURNED_OFF_MOBILE_DATA, true)
                }
                .create()
        alertDialog!!.window?.setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG)
        SystemUIDialog.setShowForAllUsers(alertDialog, true)
        SystemUIDialog.registerDismissListener(alertDialog)
        SystemUIDialog.setWindowOnTop(alertDialog, keyguard.isShowing())
        alertDialog!!.show()
    }

    private fun onClickConnectedWifi(view: View?) {
        if (connectedWifiEntry == null) {
            return
        }
        internetDetailsContentController.launchWifiDetailsSetting(connectedWifiEntry!!.key, view)
    }

    /** The round button at the head of the window. */
    fun openSettings(view: View) = internetDetailsContentController.launchNetworkSetting(view)

    private fun onClickSeeMoreButton(view: View?) {
        if (QsWifiConfig.isEnabled) {
            hasSeeAllClicked = true
            updateContent(shouldUpdateMobileNetwork = false)
        } else {
            internetDetailsContentController.launchNetworkSetting(view)
        }
    }

    private fun handleWifiToggleClicked(isChecked: Boolean) {
        if (clickJob != null && !clickJob!!.isCompleted) {
            page.wifiSwitch.refuse()
            return
        }
        clickJob =
            mayStartSatelliteWarningDialog(context, coroutineScope, TYPE_IS_WIFI) {
                isAllowClick: Boolean ->
                if (isAllowClick) {
                    setWifiEnabled(isChecked)
                } else {
                    handler.post { page.wifiSwitch.refuse() }
                }
            }
    }

    private fun setWifiEnabled(isEnabled: Boolean) {
        if (internetDetailsContentController.isWifiEnabled == isEnabled) {
            return
        }
        internetDetailsContentController.isWifiEnabled = isEnabled
    }

    @MainThread
    private fun updateEthernetUI(internetContent: InternetContent) {
        page.ethernet.present(internetContent.hasEthernet)
    }

    private fun updateWifiUI(internetContent: InternetContent) {
        if (!canConfigWifi) {
            return
        }

        updateWifiToggle(internetContent)
        updateConnectedWifi(internetContent)
        updateWifiListAndSeeAll(internetContent)
    }

    private fun updateMobileUI(internetContent: InternetContent) {
        if (!internetContent.shouldUpdateMobileNetwork) {
            return
        }
        mobileShown = internetContent.mobileAsked

        // no mobile network: airplane mode, no SIM, or a carrier's Wi-Fi network while Wi-Fi is off
        val isThere =
            internetContent.hasActiveSubIdOnDds ||
                (internetContent.isWifiEnabled && internetContent.isCarrierNetworkActive)
        page.mobile.present(isThere)
        page.operator.present(isThere)
        if (!isThere) {
            page.second.present(false)
            return
        }

        val satellite = internetContent.currentSatelliteState
        page.mobileSwitch.there =
            canConfigMobileData && satellite == InternetDetailsContentController.SATELLITE_NOT_STARTED
        if (satellite > InternetDetailsContentController.SATELLITE_NOT_STARTED) {
            val connected = context.getString(R.string.mobile_data_connection_active)
            page.satellite(
                context.getString(R.string.satellite_network_title_text),
                when {
                    satellite != InternetDetailsContentController.SATELLITE_CONNECTED -> null
                    telephonyFlags.newSatelliteIcon() -> satelliteSummary(connected)
                    else -> connected
                },
            )
            page.second.present(false)
            return
        }

        page.mobileSwitch.on = internetDetailsContentController.isMobileDataEnabled
        // the other SIM carries the data for a while
        val other = internetContent.activeAutoSwitchNonDdsSubId
        val otherIsUsed = other != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        val summary = LoxyInternetPage.plain(getMobileNetworkSummary(defaultDataSubId))
        page.operator(
            page.operator,
            getMobileNetworkTitle(defaultDataSubId),
            if (internetContent.isAirplaneModeEnabled) {
                listOfNotNull(summary, context.getString(R.string.airplane_mode)).joinToString()
            } else {
                summary
            },
            internetContent.mobileSignal,
            on = !otherIsUsed && (internetContent.activeNetworkIsCellular || internetContent.isCarrierNetworkActive),
            opens = false,
        )
        if (otherIsUsed) {
            page.operator(
                page.second,
                getMobileNetworkTitle(other),
                LoxyInternetPage.plain(getMobileNetworkSummary(other)),
                internetContent.otherSignal,
                on = true,
                opens = canConfigMobileData,
            )
        }
        page.second.present(otherIsUsed)
    }

    @MainThread
    private fun updateWifiToggle(internetContent: InternetContent) {
        page.wifiSwitch.on = internetContent.isWifiEnabled
        if (!canChangeWifiState) page.wifiSwitch.enabled = false
    }

    /** Networks are not shown before the phone is unlocked, nor on the user that only starts it. */
    private fun InternetContent.mayListWifi() = isWifiEnabled && !isDeviceLocked && !isHeadlessSystemUser

    @MainThread
    private fun updateConnectedWifi(internetContent: InternetContent) {
        val entry = connectedWifiEntry?.takeIf { internetContent.mayListWifi() }
        page.connected.present(entry != null)
        page.share.present(
            entry != null &&
                internetDetailsContentController.getConfiguratorQrCodeGeneratorIntentOrNull(entry) != null
        )
        if (entry != null) {
            page.connected(entry)
            page.second.present(false)
        }
    }

    @MainThread
    private fun updateWifiListAndSeeAll(internetContent: InternetContent) {
        val mayList = internetContent.mayListWifi()
        val showAll = QsWifiConfig.isEnabled && internetContent.showAllWifiInList
        val shown =
            when {
                !mayList -> emptyList()
                showAll -> wifiEntries
                else -> wifiEntries.take(getWifiListMaxCount().coerceAtLeast(0))
            }
        page.networks(shown, hasMultipleFullUsers, ::onClickNetwork)
        page.all.present(mayList && !showAll && (hasMoreWifiEntries || wifiEntries.size > shown.size))
        page.add.present(mayList && QsWifiConfig.isEnabled)
    }

    /** What stands where the networks would. */
    @MainThread
    private fun updateNote(internetContent: InternetContent) {
        val locked = internetContent.isDeviceLocked || internetContent.isHeadlessSystemUser
        val text: CharSequence? =
            when {
                !canConfigWifi -> null
                !canChangeWifiState ->
                    context.getText(com.android.wifitrackerlib.R.string.wifitrackerlib_admin_restricted_network)
                internetContent.isWifiEnabled ->
                    if (locked || (connectedWifiEntry == null && wifiEntries.isEmpty())) {
                        internetDetailsContentController.getSubtitleText(isProgressBarAnimating)
                    } else {
                        null
                    }
                internetContent.isWifiScanEnabled && !locked -> scanNotice
                else -> null
            }
        if (text != null && page.note.text.toString() != text.toString()) {
            page.note.text = text
            page.note.movementMethod = if (text === scanNotice) LinkMovementMethod.getInstance() else null
        }
        page.note.present(text != null)
    }

    /** Wi-Fi is off, but apps may still look for networks; the link leads to that setting. */
    private val scanNotice: CharSequence by lazy {
        AnnotationLinkSpan.linkify(
            context.getText(R.string.wifi_scan_notify_message),
            AnnotationLinkSpan.LinkInfo(AnnotationLinkSpan.LinkInfo.DEFAULT_ANNOTATION) { view: View? ->
                internetDetailsContentController.launchWifiScanningSetting(view)
            },
        )
    }

    @VisibleForTesting
    @MainThread
    internal fun getWifiListMaxCount(): Int {
        // Use the maximum count of networks to calculate the remaining count for Wi-Fi networks.
        var count = MAX_NETWORK_COUNT
        if (page.ethernet.isVisible) {
            count -= 1
        }
        if (page.operator.isVisible) {
            count -= 1
        }

        // If the remaining count is greater than the maximum count of the Wi-Fi network, the
        // maximum count of the Wi-Fi network is used.
        if (count > InternetDetailsContentController.MAX_WIFI_ENTRY_COUNT) {
            count = InternetDetailsContentController.MAX_WIFI_ENTRY_COUNT
        }
        if (page.connected.isVisible) {
            count -= 1
        }
        return count
    }

    private fun getMobileNetworkSummary(subId: Int): String {
        return internetDetailsContentController.getMobileNetworkSummary(subId)
    }

    /** For DSDS auto data switch */
    private fun onClickConnectedSecondarySub(view: View?) {
        internetDetailsContentController.launchMobileNetworkSettings(view)
    }

    /**
     * Unbinds all listeners and resources associated with the view. This method should be called
     * when the view is no longer needed.
     */
    fun unBind() {
        if (DEBUG) {
            Log.d(TAG, "unBind")
        }

        // Android view inside of the composable view can call onRelease (triggering unBind) before
        // bind() has ever been executed, so we must check if the lifecycle is initialized.
        if (!::lifecycleRegistry.isInitialized) {
            return
        }

        listeners.forEach { listeners.remove(it) }
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        internetDetailsContentController.onStop()
    }

    /**
     * Update the internet details content when receiving the callback.
     *
     * @param shouldUpdateMobileNetwork `true` for update the mobile network layout, otherwise
     *   `false`.
     */
    @VisibleForTesting
    internal fun updateContent(shouldUpdateMobileNetwork: Boolean) {
        if (shouldUpdateMobileNetwork) mobileAsked.incrementAndGet()
        backgroundExecutor.execute {
            // Of several updates the main thread only sees the last one, so one that leaves the mobile network out must
            // not swallow one that has it.
            val asked = mobileAsked.get()
            internetContentData.postValue(getInternetContent(asked != mobileShown).copy(mobileAsked = asked))
        }
    }

    private fun getInternetContent(shouldUpdateMobileNetwork: Boolean): InternetContent {
        return InternetContent(
            shouldUpdateMobileNetwork = shouldUpdateMobileNetwork,
            activeNetworkIsCellular =
                if (shouldUpdateMobileNetwork)
                    internetDetailsContentController.activeNetworkIsCellular()
                else false,
            isCarrierNetworkActive =
                if (shouldUpdateMobileNetwork)
                    internetDetailsContentController.isCarrierNetworkActive()
                else false,
            isAirplaneModeEnabled = internetDetailsContentController.isAirplaneModeEnabled,
            hasEthernet = internetDetailsContentController.hasEthernet(),
            isWifiEnabled = internetDetailsContentController.isWifiEnabled,
            hasActiveSubIdOnDds = internetDetailsContentController.hasActiveSubIdOnDds(),
            isDeviceLocked = internetDetailsContentController.isDeviceLocked,
            isWifiScanEnabled = internetDetailsContentController.isWifiScanEnabled(),
            isHeadlessSystemUser = internetDetailsContentController.isHeadlessSystemUser,
            activeAutoSwitchNonDdsSubId =
                internetDetailsContentController.getActiveAutoSwitchNonDdsSubId(),
            showAllWifiInList = hasSeeAllClicked,
            activeDataSubId = internetDetailsContentController.getActiveDataSubId(),
            currentSatelliteState = internetDetailsContentController.getCurrentSatelliteState(),
            mobileSignal = if (shouldUpdateMobileNetwork) signalOf(defaultDataSubId) else 0,
            otherSignal =
                if (shouldUpdateMobileNetwork) {
                    signalOf(internetDetailsContentController.getActiveAutoSwitchNonDdsSubId())
                } else {
                    0
                },
        )
    }

    private fun signalOf(subId: Int) =
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) 0
        else internetDetailsContentController.getLoxySignal(subId)

    private fun getDefaultCarrierName(): String? {
        return context.getString(R.string.mobile_data_disable_message_default_carrier)
    }

    private fun satelliteSummary(strConnected: String): String {
        val strSat: String = context.getString(com.android.internal.R.string.satellite_indicator)
        return context.getString(
            com.android.settingslib.R.string.preference_summary_default_combination,
            strConnected,
            strSat,
        )
    }

    @VisibleForTesting
    internal val internetDetailsCallback =
        object : InternetDetailsContentController.InternetDialogCallback {
            override fun onRefreshCarrierInfo() {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onSimStateChanged() {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            @WorkerThread
            override fun onCapabilitiesChanged(
                network: Network?,
                networkCapabilities: NetworkCapabilities?,
            ) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            @WorkerThread
            override fun onLost(network: Network) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onSubscriptionsChanged(dataSubId: Int) {
                defaultDataSubId = dataSubId
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onServiceStateChanged(serviceState: ServiceState?) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            @WorkerThread
            override fun onDataConnectionStateChanged(state: Int, networkType: Int) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onUserMobileDataStateChanged(enabled: Boolean) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo?) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun onCarrierNetworkChange(active: Boolean) {
                updateContent(shouldUpdateMobileNetwork = true)
            }

            override fun dismissDialog() {
                // With the dialog, this would be implemented to close the internet dialog. As this
                // details view is embedded within the QS panel, collapsing is handled by System UI.
                if (DEBUG) {
                    Log.d(TAG, "dismissDialog")
                }
            }

            override fun onAccessPointsChanged(
                wifiEntries: MutableList<WifiEntry>?,
                connectedEntry: WifiEntry?,
                ifHasMoreWifiEntries: Boolean,
            ) {
                // Should update the carrier network layout when it is connected under airplane
                // mode ON.
                val shouldUpdateCarrierNetwork =
                    page.operator.isVisible &&
                        internetDetailsContentController.isAirplaneModeEnabled
                val entries = wifiEntries?.toList() ?: emptyList()
                handler.post {
                    connectedWifiEntry = connectedEntry
                    this@InternetDetailsContentManager.wifiEntries = entries
                    hasMoreWifiEntries = ifHasMoreWifiEntries
                    updateContent(shouldUpdateCarrierNetwork)
                }
            }

            override fun onWifiScan(isScan: Boolean) {
                setProgressBarAnimating(isScan)
            }

            override fun onSatelliteModemStateChanged(state: Int) {
                updateContent(shouldUpdateMobileNetwork = true)
            }
        }

    enum class InternetDetailsEvent(private val id: Int) : UiEventLogger.UiEventEnum {
        @UiEvent(doc = "The Internet details became visible on the screen.")
        INTERNET_DETAILS_VISIBLE(2071),
        @UiEvent(doc = "The share wifi button is clicked.") SHARE_WIFI_QS_BUTTON_CLICKED(1462);

        override fun getId(): Int {
            return id
        }
    }

    @VisibleForTesting
    data class InternetContent(
        val isAirplaneModeEnabled: Boolean = false,
        val hasEthernet: Boolean = false,
        val shouldUpdateMobileNetwork: Boolean = false,
        val activeNetworkIsCellular: Boolean = false,
        val isCarrierNetworkActive: Boolean = false,
        val isWifiEnabled: Boolean = false,
        val hasActiveSubIdOnDds: Boolean = false,
        val isDeviceLocked: Boolean = false,
        val isWifiScanEnabled: Boolean = false,
        val isHeadlessSystemUser: Boolean = false,
        val showAllWifiInList: Boolean = false,
        val activeAutoSwitchNonDdsSubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        val activeDataSubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        val currentSatelliteState: Int = InternetDetailsContentController.SATELLITE_NOT_STARTED,
        /** Bars (0..4) of the SIM the data belongs to, and of the other one while it carries them. */
        val mobileSignal: Int = 0,
        val otherSignal: Int = 0,
        /** The request for the mobile network this one answers. */
        val mobileAsked: Int = 0,
    )

    companion object {
        private const val TAG = "InternetDetailsContent"
        private val DEBUG: Boolean = Log.isLoggable(TAG, Log.DEBUG)
        private const val MAX_NETWORK_COUNT = 4
        const val CAN_CONFIG_MOBILE_DATA = "can_config_mobile_data"
        const val CAN_CONFIG_WIFI = "can_config_wifi"
        const val IS_IN_DIALOG = "is_in_dialog"
    }
}
