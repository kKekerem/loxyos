/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import android.bluetooth.BluetoothClass
import android.content.Context
import android.media.MediaRouter
import android.text.Html
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.android.systemui.bluetooth.qsdialog.DeviceItem
import com.android.systemui.bluetooth.qsdialog.DeviceItemType
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.res.R
import com.android.systemui.statusbar.policy.ui.dialog.viewmodel.ModeTileViewModel
import com.android.wifitrackerlib.HotspotNetworkEntry
import com.android.wifitrackerlib.WifiEntry
import com.loxy.common.LoxyColors
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSatir.Aksesuar
import com.loxy.parca.ParcaSembol

/** The internet: Wi-Fi first, the mobile network under it. Filled by InternetDetailsContentManager. */
class LoxyInternetPage(context: Context) : LoxyTilePage(context) {
    val ethernet = line()
    val wifi = heading(context.getString(R.string.loxy_page_wifi))
    val wifiSwitch = LoxyLineSwitch(wifi)
    /** What stands where the networks would: Wi-Fi is off, the phone is locked, nothing is near. */
    val note = note()
    val connected = line()
    private val networks = Lines(connected)
    val all = line()
    val mobile = heading(context.getString(R.string.mobile_data_settings_title))
    val mobileSwitch = LoxyLineSwitch(mobile)
    val operator = line()
    /** The other SIM, while it carries the data. */
    val second = line()
    val airplane = button(context.getString(R.string.turn_off_airplane_mode), ParcaSembol.UCAK)
    val add = button(context.getString(R.string.add_network_button_text), ParcaSembol.ARTI)
    val share = button(context.getString(R.string.loxy_page_share), ParcaSembol.PAYLAS, context.getString(R.string.share_wifi_button_text))
    private val airplaneFoot = buttons(airplane)
    private val foot = buttons(add, share)

    init {
        ethernet.say(
            LoxyLine(
                context.getString(R.string.ethernet_label),
                context.getString(R.string.to_switch_networks_disconnect_ethernet),
                ParcaSembol.FIS,
                on = true,
            )
        )
        all.say(LoxyLine(context.getString(R.string.see_all_networks), symbol = ParcaSembol.DAHA))
        // nothing is known yet
        listOf(ethernet, connected, all, mobile, operator, second, airplane, add, share).forEach { it.present(false) }
        feet()
    }

    /** The buttons at the foot have changed: a line without buttons takes no room. */
    fun feet() {
        airplaneFoot.present(airplane.visibility == View.VISIBLE)
        foot.present(add.visibility == View.VISIBLE || share.visibility == View.VISIBLE)
    }

    fun connected(entry: WifiEntry) = connected.say(lineOf(entry, false).copy(end = Aksesuar.OK))

    fun networks(entries: List<WifiEntry>, severalUsers: Boolean, tap: (WifiEntry, View) -> Unit) =
        networks.show(entries, { it.key }) { entry, row ->
            row.say(lineOf(entry, severalUsers))
            row.setOnClickListener { tap(entry, it) }
        }

    /** [level] 0..4 bars; [on]: the phone is on this network now. */
    fun operator(row: ParcaSatir, name: CharSequence, more: String?, level: Int, on: Boolean, opens: Boolean) =
        row.say(
            LoxyLine(
                name.toString(),
                more,
                ParcaSembol.SINYAL,
                level,
                color = LoxyColors.GREEN,
                on = on,
                end = if (opens) Aksesuar.OK else Aksesuar.YOK,
            )
        )

    fun satellite(name: String, more: String?) =
        operator.say(LoxyLine(name, more, ParcaSembol.DUNYA, color = LoxyColors.GREEN, on = more != null, end = Aksesuar.YOK))

    private fun lineOf(entry: WifiEntry, severalUsers: Boolean): LoxyLine {
        val inUse = entry.connectedState != WifiEntry.CONNECTED_STATE_DISCONNECTED
        val locked = entry.security != WifiEntry.SECURITY_NONE && entry.security != WifiEntry.SECURITY_OWE
        val phone = entry as? HotspotNetworkEntry
        return LoxyLine(
            title = entry.title,
            more = plain(entry.getSummary(false)),
            symbol = if (phone != null) hotspot(phone) else ParcaSembol.WIFI,
            level = if (phone != null) -1 else entry.level.coerceIn(0, 4),
            searching = phone == null && entry.connectedState == WifiEntry.CONNECTED_STATE_CONNECTING,
            on = inUse,
            signs =
                buildList {
                    if (!inUse && severalUsers && entry.isSharedWithOtherUsers) add(ParcaSembol.KISILER)
                    if (!inUse && locked) add(ParcaSembol.KILIT)
                },
            end = if (inUse) Aksesuar.OK else Aksesuar.YOK,
            // a network that is there or known can be used or set up
            enabled = entry.canConnect() || entry.canDisconnect() || entry.isSaved,
        )
    }

    private fun hotspot(entry: HotspotNetworkEntry) =
        when (com.android.settingslib.wifi.WifiUtils.getHotspotIconResource(entry.deviceType)) {
            com.android.settingslib.R.drawable.ic_hotspot_tablet -> ParcaSembol.TABLET
            com.android.settingslib.R.drawable.ic_hotspot_laptop -> ParcaSembol.DIZUSTU
            com.android.settingslib.R.drawable.ic_hotspot_watch -> ParcaSembol.SAAT_KOL
            com.android.settingslib.R.drawable.ic_hotspot_auto -> ParcaSembol.ARABA
            else -> ParcaSembol.AKILLI_TELEFON
        }

    companion object {
        /** The words of a text that may carry markup. */
        fun plain(html: String?): String? =
            if (html.isNullOrEmpty()) null else Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().trim().ifEmpty { null }
    }
}

/** Bluetooth: the switch, the known devices, a new one. Filled by BluetoothDetailsContentManager. */
class LoxyBluetoothPage(context: Context) : LoxyTilePage(context) {
    val bluetooth = heading(context.getString(R.string.quick_settings_bluetooth_label))
    val bluetoothSwitch = LoxyLineSwitch(bluetooth)
    private val devices = Lines(bluetooth)
    val all = line()
    val tomorrow = line()
    val tomorrowSwitch = LoxyLineSwitch(tomorrow)
    /** What Bluetooth is good for while it is off. */
    val tomorrowNote = note()
    val pair = button(context.getString(R.string.pair_new_bluetooth_devices), ParcaSembol.ARTI)
    val listenTogether = button("", ParcaSembol.PAYLAS)
    private val pairFoot = buttons(pair)
    private val listenFoot = buttons(listenTogether)

    init {
        all.say(LoxyLine(context.getString(R.string.see_all_bluetooth_devices), symbol = ParcaSembol.DAHA))
        listenTogether.tapSays(context.getString(R.string.quick_settings_bluetooth_audio_sharing_button_accessibility))
        tomorrow.baslik(context.getString(R.string.turn_on_bluetooth_auto_tomorrow))
        listOf(all, tomorrow, pairFoot, listenFoot).forEach { it.present(false) }
    }

    fun around(more: Boolean, pairing: Boolean) {
        all.present(more)
        pairFoot.present(pairing)
    }

    fun listenTogether(there: Boolean, name: String?, on: Boolean) {
        name?.let { listenTogether.yazi(it).aciklama(it) }
        listenTogether.tur(if (on) ParcaDugme.Tur.BIRINCIL else ParcaDugme.Tur.IKINCIL)
        listenFoot.present(there)
    }

    /** A tap on the line connects or disconnects, the round button at its end opens the device's own page. */
    fun devices(items: List<DeviceItem>, tap: (DeviceItem, View) -> Unit, open: (DeviceItem, View) -> Unit) =
        devices.show(items, { it.cachedBluetoothDevice.address }) { item, row ->
            val inUse = item.isActive || item.type == DeviceItemType.CONNECTED_BLUETOOTH_DEVICE
            row.say(
                LoxyLine(
                    item.deviceName,
                    item.connectionSummary,
                    deviceSymbol(item.cachedBluetoothDevice.btClass),
                    on = inUse,
                    enabled = item.isEnabled,
                )
            )
            row.setOnClickListener { tap(item, it) }
            row.tapSays(item.actionAccessibilityLabel)
            val end =
                row.getTag(R.id.gear_icon) as? ParcaDugme
                    ?: ParcaDugme(context).tur(ParcaDugme.Tur.DAIRE).boy(ParcaDugme.Boy.KUCUK).camda(true).also {
                        row.ozel(it)
                        row.setTag(R.id.gear_icon, it)
                    }
            end.sembol(
                when (item.type) {
                    DeviceItemType.AUDIO_SHARING_MEDIA_BLUETOOTH_DEVICE -> ParcaSembol.PAYLAS
                    DeviceItemType.AVAILABLE_AUDIO_SHARING_MEDIA_BLUETOOTH_DEVICE -> ParcaSembol.ARTI
                    else -> ParcaSembol.BILGI
                }
            )
            if (item.actionIconAccessibilityLabelRes != -1) {
                end.aciklama(context.getString(item.actionIconAccessibilityLabelRes, item.deviceName))
            }
            end.setOnClickListener { open(item, it) }
        }

    /** What a tap does, for those who hear the page. */
    private fun View.tapSays(what: String) {
        if (getTag(R.id.bluetooth_device_row) == what) return
        setTag(R.id.bluetooth_device_row, what)
        ViewCompat.replaceAccessibilityAction(this, AccessibilityActionCompat.ACTION_CLICK, what, null)
    }
}

/** The modes: a tap turns one on or off, a long press opens its page. */
class LoxyModesPage(context: Context) : LoxyTilePage(context) {
    /** The lines stand under it; it takes no room itself. */
    private val top = View(context).also { addView(it, LayoutParams(0, 0)) }
    private val modes = Lines(top)

    fun show(tiles: List<ModeTileViewModel>) {
        modes.show(tiles, { it.id }) { mode, row ->
            row.say(
                LoxyLine(
                    mode.text,
                    mode.subtext,
                    picture = (mode.icon as? Icon.Loaded)?.drawable,
                    color = LoxyColors.INDIGO,
                    on = mode.enabled,
                )
            )
            row.setOnClickListener { mode.onClick() }
            row.setOnLongClickListener {
                mode.onLongClick()
                true
            }
        }
        if (tiles.isNotEmpty()) ready()
    }
}

/**
 * The screens and speakers the phone can show itself on, and the one it is on now. It listens to the router itself:
 * the lists of the framework's cast windows bring their own rows with them.
 */
class LoxyCastPage(context: Context, private val types: Int) : LoxyTilePage(context) {
    private val router = context.getSystemService(MediaRouter::class.java)!!
    private val note = note()
    private val screens = Lines(note)
    private val volume = loudness().also(::addView)
    private val stop = button(context.getString(R.string.loxy_page_cast_stop), ParcaSembol.KAPAT)
    private val foot = buttons(stop)

    private val changes =
        object : MediaRouter.SimpleCallback() {
            override fun onRouteAdded(router: MediaRouter, info: MediaRouter.RouteInfo) = refresh()

            override fun onRouteRemoved(router: MediaRouter, info: MediaRouter.RouteInfo) = refresh()

            override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) = refresh()

            override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = refresh()

            override fun onRouteUnselected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) = refresh()

            override fun onRouteVolumeChanged(router: MediaRouter, info: MediaRouter.RouteInfo) = refresh()
        }

    init {
        note.setText(R.string.quick_settings_cast_detail_subtitle)
        volume.contentDescription = context.getString(R.string.loxy_page_volume)
        volume.turned = { current()?.requestSetVolume(it) }
        stop.setOnClickListener {
            current()?.let { if (it.isBluetooth) router.defaultRoute.select() else router.fallbackRoute.select() }
        }
        volume.present(false)
        foot.present(false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        router.addCallback(types, changes, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refresh()
        ready()
    }

    override fun onDetachedFromWindow() {
        router.removeCallback(changes)
        super.onDetachedFromWindow()
    }

    /** The screen the phone is on, null = its own. */
    private fun current(): MediaRouter.RouteInfo? =
        router.selectedRoute?.takeIf { !it.isDefault && it.matchesTypes(types) }

    private fun refresh() {
        val now = current()
        val routes =
            (0 until router.routeCount)
                .map { router.getRouteAt(it) }
                .filter { !it.isDefault && it.isEnabled && it.matchesTypes(types) }
                .sortedWith(compareBy({ it !== now }, { it.name.toString() }))
        screens.show(routes, { "${it.name}/${it.description}" }) { route, row ->
            val on = route === now
            row.say(
                LoxyLine(
                    route.name.toString(),
                    when {
                        route.isConnecting -> context.getString(R.string.quick_settings_connecting)
                        on -> context.getString(R.string.quick_settings_casting)
                        else -> route.description?.toString()
                    },
                    when (route.deviceType) {
                        MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER -> ParcaSembol.HOPARLOR_2
                        MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH -> ParcaSembol.BLUETOOTH
                        else -> ParcaSembol.TELEVIZYON
                    },
                    on = on,
                )
            )
            row.setOnClickListener { if (route !== current()) route.select() }
        }
        note.present(routes.isEmpty())
        val loud = now?.takeIf { it.volumeHandling == MediaRouter.RouteInfo.PLAYBACK_VOLUME_VARIABLE && it.volumeMax > 0 }
        volume.present(loud != null)
        if (loud != null) volume.show(loud.volume, loud.volumeMax)
        foot.present(now != null)
    }
}

/** What a Bluetooth device is, as a symbol of [ParcaSembol]. */
internal fun deviceSymbol(kind: BluetoothClass?): Int {
    kind ?: return ParcaSembol.BLUETOOTH
    return when (kind.deviceClass) {
        BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
        BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO,
        BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO -> ParcaSembol.HOPARLOR_2
        BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO -> ParcaSembol.ARABA
        BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR,
        BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER,
        BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX -> ParcaSembol.TELEVIZYON
        BluetoothClass.Device.PERIPHERAL_KEYBOARD,
        BluetoothClass.Device.PERIPHERAL_KEYBOARD_POINTING -> ParcaSembol.KLAVYE
        BluetoothClass.Device.PERIPHERAL_POINTING -> ParcaSembol.FARE
        else ->
            when (kind.majorDeviceClass) {
                BluetoothClass.Device.Major.AUDIO_VIDEO -> ParcaSembol.KULAKLIK
                BluetoothClass.Device.Major.WEARABLE -> ParcaSembol.SAAT_KOL
                BluetoothClass.Device.Major.PHONE -> ParcaSembol.AKILLI_TELEFON
                BluetoothClass.Device.Major.COMPUTER -> ParcaSembol.DIZUSTU
                BluetoothClass.Device.Major.PERIPHERAL -> ParcaSembol.OYUN_KOLU
                BluetoothClass.Device.Major.IMAGING -> ParcaSembol.YAZICI
                BluetoothClass.Device.Major.HEALTH -> ParcaSembol.NABIZ
                else -> ParcaSembol.BLUETOOTH
            }
    }
}
