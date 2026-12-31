/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.volume

import android.content.Context
import android.media.MediaRoute2Info
import android.media.RouteListingPreference
import android.text.BidiFormatter
import android.view.View
import android.widget.LinearLayout
import com.android.media.flags.Flags
import com.android.settingslib.media.BluetoothMediaDevice
import com.android.settingslib.media.LocalMediaManager.MediaDeviceState
import com.android.settingslib.media.MediaDevice
import com.android.systemui.loxy.qs.LoxyLine
import com.android.systemui.loxy.qs.LoxyLoudness
import com.android.systemui.loxy.qs.LoxyTilePage
import com.android.systemui.loxy.qs.deviceSymbol
import com.android.systemui.loxy.qs.present
import com.android.systemui.media.dialog.MediaItem
import com.android.systemui.media.dialog.MediaSwitchingController
import com.android.systemui.res.R
import com.loxy.common.LoxyColors
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSatir.Aksesuar
import com.loxy.parca.ParcaSembol

/**
 * 384.11: where the sound goes: what is playing, the devices it can play on with the loudness of those it is on, a new
 * device. The rules (who may be chosen, joined, left out) are AOSP's output switcher's, as MediaOutputAdapterBase has
 * them; [controller] does the work.
 */
class LoxyOutputPage(
    context: Context,
    private val controller: MediaSwitchingController,
    /** false: the page is about the phone's sound, not about one app's. */
    private val ofApp: Boolean,
    private val stopped: () -> Unit,
) : LoxyTilePage(context) {
    private val song = line()
    private val warning = note()
    private val fix = button("", ParcaSembol.DUNYA)
    private val fixes = buttons(fix)
    private val list = Stack(fixes)
    private val pair = button(context.getString(R.string.media_output_dialog_button_connect_device), ParcaSembol.ARTI)
    private val share = button("", ParcaSembol.PAYLAS)
    private val foot = buttons(pair, share)
    private val stop = button("", ParcaSembol.KAPAT)
    private val last = buttons(stop)

    init {
        song.present(false)
        fixes.present(false)
        foot.present(false)
        last.present(false)
        fix.setOnClickListener { controller.tryToLaunchMissingPermissionsResolveIntent() }
        pair.setOnClickListener { controller.launchBluetoothPairing(it) }
        share.setOnClickListener { controller.launchAudioSharing(it) }
        stop.setOnClickListener {
            controller.releaseSession()
            stopped()
        }
    }

    /** Asked for only when the song changes: it comes from the app that plays it. */
    fun showSong() {
        song.present(ofApp)
        if (!ofApp) return
        song.kapak(true, controller.getCover())
        val from = listOfNotNull(controller.getHeaderSubTitle(), controller.getAppSourceName())
        song.say(LoxyLine(controller.getHeaderTitle().toString(), from.filter { it.isNotBlank() }.joinToString(" · ")))
        if (controller.getAppLaunchIntent() != null) {
            song.setOnClickListener { controller.tryToLaunchMediaApplication(it) }
        } else {
            song.setOnClickListener(null)
            song.isClickable = false
        }
    }

    fun show() {
        val items = controller.getMediaItemList().toList()
        val joinable = items.any { it is MediaItem.DeviceMediaItem && it.mediaDevice.isSelectable }
        list.show(
            items.flatMap {
                when (it) {
                    is MediaItem.GroupDividerMediaItem -> listOf(heading(it))
                    is MediaItem.DeviceGroupMediaItem -> group()
                    is MediaItem.DeviceMediaItem -> device(it.mediaDevice, joinable)
                }
            }
        )

        val app = controller.getMissingPermissionsWarning()?.appName
        warning.present(app != null)
        fixes.present(app != null)
        if (app != null) {
            warning.text = context.getString(R.string.media_output_dialog_missing_permissions_warning, app)
            fix.yazi(context.getString(R.string.media_output_dialog_warning_button_fix, app))
        }

        showShelf()
        if (items.isNotEmpty()) ready()
    }

    /** The buttons under the devices. */
    fun showShelf() {
        val sharing = controller.getAudioSharingButtonState()
        share.present(sharing != null)
        if (sharing != null) {
            share.yazi(context.getString(sharing.resId))
            share.tur(if (sharing.isActive) ParcaDugme.Tur.BIRINCIL else ParcaDugme.Tur.IKINCIL)
        }
        pair.present(controller.hasConnectDeviceButton())
        foot.present(sharing != null || controller.hasConnectDeviceButton())
        val end = controller.getStopButtonStringRes()
        last.present(end != null)
        if (end != null) stop.yazi(context.getString(end))
    }

    // ------------------------------------------------------------------ the list

    private fun heading(group: MediaItem.GroupDividerMediaItem) =
        Piece("title/${group.title}", { row().bas(true).baslik(group.title) }) { row: ParcaSatir ->
            if (!group.isExpandable) return@Piece
            val closed = controller.isGroupListCollapsed()
            val turn = row.getTag(R.id.expand_button) as? ParcaDugme ?: end().also {
                row.ozel(it)
                row.setTag(R.id.expand_button, it)
            }
            turn.sembol(if (closed) ParcaSembol.ASAGI else ParcaSembol.YUKARI)
            turn.aciklama(
                context.getString(
                    if (closed) R.string.accessibility_expand_group else R.string.accessibility_collapse_group
                )
            )
            turn.setOnClickListener {
                controller.setGroupListCollapsed(!controller.isGroupListCollapsed())
                show()
            }
        }

    /** Several devices playing together, as one. */
    private fun group(): List<Piece<*>> {
        val name = controller.getSessionName()?.toString() ?: context.getString(R.string.media_output_dialog_group)
        return listOf(
            Piece("group", ::row) {
                it.say(
                    LoxyLine(
                        name,
                        context.getString(R.string.media_output_item_connected_state),
                        ParcaSembol.HOPARLOR_3,
                        color = COLOR,
                        on = true,
                    )
                )
            },
            loudness("group", name, controller.getSessionVolume(), controller.getSessionVolumeMax(), {}) {
                controller.adjustSessionVolume(it)
            },
        )
            .take(if (controller.getSessionVolumeMax() > 0) 2 else 1)
    }

    private fun device(device: MediaDevice, joinable: Boolean): List<Piece<*>> {
        val key = "device/${device.id}"
        val now = look(device)
        val line =
            Piece(key, ::row) { row: ParcaSatir ->
                val ends = ends(row, device, joinable)
                row.say(
                    LoxyLine(
                        device.name,
                        now.words
                            ?: when (now.state) {
                                State.ON -> context.getString(R.string.media_output_item_connected_state)
                                State.COMING -> context.getString(R.string.quick_settings_connecting)
                                State.OFF -> null
                            },
                        soundDeviceSymbol(device),
                        color = COLOR,
                        on = now.state == State.ON,
                        signs = if (now.trouble) listOf(ParcaSembol.UYARI) else emptyList(),
                        end = if (ends) null else if (now.leads) Aksesuar.OK else Aksesuar.YOK,
                        enabled = now.usable,
                    )
                )
                val tap = now.tap
                row.setOnClickListener(tap?.let { View.OnClickListener { v -> it(v) } })
                row.isClickable = tap != null
            }
        val loud =
            now.state == State.ON &&
                !now.fixed &&
                !device.isInputDevice &&
                !controller.hasAdjustVolumeUserRestriction() &&
                controller.isVolumeControlEnabled(device) &&
                device.maxVolume > 0
        if (!loud) return listOf(line)
        val level =
            loudness(key, device.name, device.currentVolume, device.maxVolume, {
                controller.logInteractionAdjustVolume(device)
            }) {
                controller.adjustVolume(device, it)
            }
        return listOf(line, level)
    }

    private fun loudness(key: String, of: String, now: Int, most: Int, released: () -> Unit, turned: (Int) -> Unit) =
        Piece("$key/loudness", ::loudness) { bar: LoxyLoudness ->
            bar.contentDescription = "$of, ${context.getString(R.string.loxy_page_volume)}"
            bar.turned = turned
            bar.released = released
            bar.show(now, most)
        }

    // ------------------------------------------------------------------ a device

    private enum class State {
        OFF,
        COMING,
        ON,
    }

    private class Look(
        val state: State,
        val words: String? = null,
        val trouble: Boolean = false,
        /** Its loudness is not turned from here. */
        val fixed: Boolean = false,
        /** A tap goes on in the app. */
        val leads: Boolean = false,
        val usable: Boolean = true,
        val tap: ((View) -> Unit)? = null,
    )

    private fun look(device: MediaDevice): Look {
        if (controller.isAnyDeviceTransferring()) {
            val coming = device.state == MediaDeviceState.STATE_CONNECTING
            return Look(if (coming) State.COMING else State.OFF)
        }
        val remote = controller.isCurrentConnectedDeviceRemote()
        val alone = controller.isSingleConnectedDevice(device)
        val transfer = { _: View -> transfer(device) }
        if (device.isMutingExpectedDevice && !remote) return Look(State.ON, fixed = true, tap = transfer)
        if (alone && controller.hasMutingExpectedDevice() && !remote) {
            return Look(State.OFF, tap = {
                controller.cancelMuteAwaitConnection()
                show()
            })
        }
        if (device.state == MediaDeviceState.STATE_GROUPING) return Look(State.COMING)

        val asListed = Flags.makeDeviceSelectionBehaviourRespectRouteListingPreference()
        val failed = device.state == MediaDeviceState.STATE_CONNECTING_FAILED
        val words =
            when {
                failed -> context.getString(R.string.media_output_dialog_connect_failed)
                device.hasSubtext() -> device.subtextString
                else -> null
            }
        if (failed && !asListed) return Look(State.OFF, words, trouble = true, tap = transfer)
        if (alone || device.isSelected) return Look(State.ON, words)
        if (!asListed && device.isSelectable) {
            val can = device.isTransferable || device.hasRouteListingPreferenceItem()
            return Look(State.OFF, words, usable = can, tap = transfer.takeIf { can })
        }
        return when (device.selectionBehavior) {
            RouteListingPreference.Item.SELECTION_BEHAVIOR_NONE ->
                Look(State.OFF, words, trouble = true, usable = false)
            RouteListingPreference.Item.SELECTION_BEHAVIOR_GO_TO_APP ->
                Look(State.OFF, words, trouble = failed, leads = true, tap = {
                    controller.tryToLaunchInAppRoutingIntent(device.id, it)
                })
            else -> Look(State.OFF, words, trouble = failed, tap = transfer)
        }
    }

    private fun transfer(device: MediaDevice) {
        if (controller.isAnyDeviceTransferring() || controller.isSingleConnectedDevice(device)) return
        controller.setTemporaryAllowListExceptionIfNeeded()
        controller.connectDevice(device)
        show()
    }

    /** The buttons at the end of a device's line; false when it has none. */
    private fun ends(row: ParcaSatir, device: MediaDevice, joinable: Boolean): Boolean {
        val still = controller.isAnyDeviceTransferring() || device.state == MediaDeviceState.STATE_GROUPING
        val session = !still && device.hasOngoingSession()
        val joined = device.isSelected
        val join =
            !still &&
                !device.isInputDevice &&
                (device.isSelectable && !joined ||
                    joined && device.isDeselectable && (controller.hasGroupPlayback() || joinable))
        var ends = row.getTag(R.id.group_button) as? Ends
        if (!session && !join) {
            if (ends != null) {
                row.ozel(null)
                row.setTag(R.id.group_button, null)
            }
            return false
        }
        if (ends == null) {
            ends = Ends()
            row.aksesuar(Aksesuar.YOK)
            row.ozel(ends)
            row.setTag(R.id.group_button, ends)
        }
        ends.session.present(session)
        if (session) {
            // the one who opened it changes it, the others go to see it
            ends.session.sembol(if (device.isHostForOngoingSession) ParcaSembol.KALEM else ParcaSembol.MUZIK)
            ends.session.setOnClickListener { controller.tryToLaunchInAppRoutingIntent(device.id, it) }
        }
        ends.join.present(join)
        if (join) {
            ends.join.tur(if (joined) ParcaDugme.Tur.DAIRE_BIRINCIL else ParcaDugme.Tur.DAIRE)
            ends.join.sembol(if (joined) ParcaSembol.ONAY else ParcaSembol.ARTI)
            ends.join.aciklama(
                context.getString(
                    if (joined) R.string.accessibility_remove_device_from_group_with_name
                    else R.string.accessibility_add_device_to_group_with_name,
                    BidiFormatter.getInstance().unicodeWrap(device.name),
                )
            )
            ends.join.setOnClickListener {
                if (joined) controller.removeDeviceFromPlayMedia(device) else controller.addDeviceToPlayMedia(device)
                show()
            }
        }
        return true
    }

    private inner class Ends : LinearLayout(context) {
        val session = end().aciklama(context.getString(R.string.accessibility_open_application))
        val join = end().renk(LoxyColors.pick(COLOR, dark))

        init {
            addView(session)
            addView(join)
        }
    }

    private fun end(): ParcaDugme =
        ParcaDugme(context).tur(ParcaDugme.Tur.DAIRE).boy(ParcaDugme.Boy.KUCUK).camda(true)

    private companion object {
        /** The colour of sound, as in Settings > Sound. */
        val COLOR: IntArray = LoxyColors.PINK
    }
}

/** The one symbol of a thing that plays the sound, on every page and card. */
internal fun soundDeviceSymbol(device: MediaDevice): Int =
    when {
        device.isInputDevice -> ParcaSembol.MIKROFON
        device is BluetoothMediaDevice -> deviceSymbol(device.cachedDevice.btClass)
        else ->
            when (device.deviceType) {
                MediaDevice.MediaDeviceType.TYPE_USB_C_AUDIO_DEVICE,
                MediaDevice.MediaDeviceType.TYPE_3POINT5_MM_AUDIO_DEVICE -> ParcaSembol.KULAKLIK
                MediaDevice.MediaDeviceType.TYPE_CAST_GROUP_DEVICE -> ParcaSembol.HOPARLOR_3
                else ->
                    when (device.routeInfo?.type) {
                        MediaRoute2Info.TYPE_REMOTE_TV,
                        MediaRoute2Info.TYPE_REMOTE_AUDIO_VIDEO_RECEIVER,
                        MediaRoute2Info.TYPE_HDMI -> ParcaSembol.TELEVIZYON
                        MediaRoute2Info.TYPE_REMOTE_TABLET,
                        MediaRoute2Info.TYPE_REMOTE_TABLET_DOCKED -> ParcaSembol.TABLET
                        MediaRoute2Info.TYPE_REMOTE_COMPUTER -> ParcaSembol.DIZUSTU
                        MediaRoute2Info.TYPE_REMOTE_GAME_CONSOLE -> ParcaSembol.OYUN_KOLU
                        MediaRoute2Info.TYPE_REMOTE_CAR -> ParcaSembol.ARABA
                        MediaRoute2Info.TYPE_REMOTE_SMARTWATCH -> ParcaSembol.SAAT_KOL
                        MediaRoute2Info.TYPE_REMOTE_SMARTPHONE -> ParcaSembol.AKILLI_TELEFON
                        else -> ParcaSembol.HOPARLOR_2
                    }
            }
    }
