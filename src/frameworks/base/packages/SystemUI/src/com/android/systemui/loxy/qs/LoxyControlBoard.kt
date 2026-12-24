/*
 * Copyright (C) 2026 Loxy OS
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

package com.android.systemui.loxy.qs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioManager
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.brightness.ui.viewmodel.Drag
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.LocalLoxyPanelMotion
import com.android.systemui.loxy.LoxyIslandBridge
import com.android.systemui.loxy.LoxySysuiKeys
import com.android.systemui.loxy.rememberLoxyString
import com.android.systemui.loxy.ui.rememberLoxyColors
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.qs.panels.ui.compose.TileListener
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import com.android.systemui.res.R
import com.android.systemui.util.policy.PolicyRestriction
import com.loxy.common.LoxyKeys
import com.loxy.drawing.panel.ControlBoard
import com.loxy.parca.ParcaDenetimTahtasi
import com.loxy.parca.ParcaMedyaKutusu
import com.loxy.parca.ParcaSutunKaydirici
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "LoxyControlBoard"

/**
 * The control board of the panel (item 340.4): the parts of Loxy Stüdyo, on the phone's own tiles, player, brightness
 * and volume. On cells of one size: connections (2×2) and the player (2×2) on top, the two sliders as columns at the end
 * side, then the user's tiles in their order, small ones as circles and wide ones as capsules with their name. One glass
 * lies under all of them. The single panel and the split one show the same board.
 *
 * The parts are Views: a tile that changes redraws itself and composes nothing.
 *
 * @param strength how strong the host shows the board while its scene comes and goes (1 at rest)
 * @param onVolumeDetails a long press on the volume; null: nothing
 */
@Composable
fun LoxyControlBoard(
    container: QuickSettingsContainerViewModel,
    listening: () -> Boolean,
    modifier: Modifier = Modifier,
    strength: () -> Float = { 1f },
    onVolumeDetails: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val parts = remember(context, configuration.densityDpi, configuration.fontScale) { BoardParts(context) }

    val grid = rememberViewModel("LoxyControlBoard") { container.loxyBoard.grid.create() }
    val large by grid.iconTilesViewModel.largeTilesState
    val columns = grid.columnsWithMediaViewModel.columns
    val wide = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val all = container.tileGridViewModel.tileViewModels
    val connected = LoxyQsPanel.connectivityEnabled()
    val (group, tiles) = remember(all, connected) { LoxyQsPanel.splitConnectivity(all, connected) }
    TileListener(all, listening)

    val upright = LoxyQsPanel.verticalSliders()
    val sliderPlace by rememberLoxyString(LoxyKeys.QS_SLIDER_POSITION, "top")
    val mediaSize by rememberLoxyString(LoxySysuiKeys.QS_MEDIA_SIZE, "large")
    val tileShape by rememberLoxyString(LoxyKeys.QS_TILE_SHAPE, LoxyQsTiles.SHAPE_IOS)
    val brightness = container.isBrightnessSliderVisible
    val glass = rememberLoxyPlaceSystemGlass("denetim_merkezi")
    val colors = rememberLoxyColors()
    val motion = LocalLoxyPanelMotion.current
    val currentStrength by rememberUpdatedState(strength)

    val accent = colors.accent.toArgb()
    group.forEachIndexed { i, tile ->
        key(i) { TileDriver(tile, parts.groupControl(i), large = false, connection = true, accent, container) }
    }
    tiles.forEach { tile ->
        key(tile.spec) {
            TileDriver(tile, parts.control(tile.spec), tile.spec in large, connection = false, accent, container)
        }
    }
    if (brightness) BrightnessDriver(parts.brightness, container.brightnessSliderViewModel)
    VolumeDriver(parts.volume, onVolumeDetails)
    MediaDriver(parts.media, container, listening)

    val onBoard =
        remember(parts, group.size, tiles, large, columns, upright, sliderPlace, mediaSize, brightness) {
            parts.group.sayi(group.size)
            parts.keep(tiles.mapTo(HashSet()) { it.spec })
            val order =
                ControlBoard.order(
                    net = group.isNotEmpty(),
                    media = mediaSize,
                    upright = upright,
                    below = sliderPlace == "bottom",
                    light = brightness,
                    columns = columns,
                    tiles = tiles.map { it.spec.spec to (it.spec in large) },
                )
            val specs = tiles.associate { it.spec.spec to it.spec }
            order.map {
                val view =
                    when (it.id) {
                        ControlBoard.NET -> parts.group
                        ControlBoard.MEDIA -> parts.media
                        ControlBoard.LIGHT -> parts.brightness
                        ControlBoard.SOUND -> parts.volume
                        else -> parts.control(specs.getValue(it.id))
                    }
                ParcaDenetimTahtasi.Oge(it.id, view, it.w, it.h, it.end)
            }
        }

    SideEffect {
        parts.pose.motion = motion
        parts.pose.strength = { currentStrength() }
        parts.ground(colors.text1.luminance() > 0.5f)
        parts.board.camli(glass)
        parts.board.koseOrani(if (tileShape == LoxyQsTiles.SHAPE_ROUNDED) ControlBoard.SOFT else ControlBoard.ROUND)
        // on a wide screen as many cells beside each other as there is room for
        parts.board.sutun(columns, if (wide) 8 else columns)
        parts.board.ogeler(onBoard)
    }

    key(parts) {
        AndroidView(
            factory = { parts.board },
            modifier =
                modifier.fillMaxWidth().onPlaced {
                    val p = it.positionInRoot()
                    parts.pose.x = p.x
                    parts.pose.y = p.y
                },
        )
    }
}

@Composable
private fun TileDriver(
    tile: TileViewModel,
    view: LaunchableControl,
    large: Boolean,
    connection: Boolean,
    accent: Int,
    container: QuickSettingsContainerViewModel,
) {
    val binder =
        remember(tile, view, large, connection, accent) {
            TileBinder(tile, view, large, connection, accent, container.detailsViewModel, container.loxyBoard)
        }
    LaunchedEffect(binder) { tile.state.collect { binder.bind(it) } }
}

@Composable
private fun BrightnessDriver(view: ParcaSutunKaydirici, model: BrightnessSliderViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gamma = model.currentBrightness.value
    val low = model.minBrightness.value
    val range = (model.maxBrightness.value - low).coerceAtLeast(1)
    val restriction by
        model.policyRestriction.collectAsStateWithLifecycle(initialValue = PolicyRestriction.NoRestriction)
    val restricted = restriction as? PolicyRestriction.Restricted

    DisposableEffect(view, model, range, restricted) {
        fun gammaOf(f: Float) = GammaBrightness(low + (f * range).roundToInt())
        view.ad(context.getString(R.string.accessibility_brightness))
        view.kullanilir(restricted == null)
        view.dinleyici(
            object : ParcaSutunKaydirici.Dinleyici {
                override fun degisti(k: ParcaSutunKaydirici, level: Float) {
                    scope.launch { model.onDrag(Drag.Dragging(gammaOf(level))) }
                    LoxyIslandBridge.onBrightness(context, level)
                }

                override fun bitti(k: ParcaSutunKaydirici, level: Float) {
                    scope.launch { model.onDrag(Drag.Stopped(gammaOf(level))) }
                    model.emitBrightnessTouchForFalsing()
                }

                override fun kapaliyken(k: ParcaSutunKaydirici) {
                    restricted?.let { model.showPolicyRestrictionDialog(it) }
                }
            }
        )
        onDispose {}
    }
    SideEffect {
        if (gamma != BrightnessSliderViewModel.initialValue.value && !view.tutuluyor()) {
            view.seviye(((gamma - low).toFloat() / range).coerceIn(0f, 1f))
        }
    }
}

/** The media volume; the system's own volume window stays away while the finger is here. */
@Composable
private fun VolumeDriver(view: ParcaSutunKaydirici, onDetails: (() -> Unit)?) {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) } ?: return
    val stream = AudioManager.STREAM_MUSIC
    val high = remember(audio) { audio.getStreamMaxVolume(stream).coerceAtLeast(1) }
    val low = remember(audio) { audio.getStreamMinVolume(stream).coerceIn(0, high - 1) }
    var level by remember(audio) { mutableIntStateOf(audio.getStreamVolume(stream)) }
    val currentDetails by rememberUpdatedState(onDetails)
    val hasDetails = onDetails != null

    DisposableEffect(context, audio, view, hasDetails) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    level = audio.getStreamVolume(stream)
                }
            }
        val filter =
            IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply {
                addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
            }
        val registered =
            try {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                true
            } catch (e: RuntimeException) {
                Log.w(TAG, "Unable to observe volume", e)
                false
            }
        level = audio.getStreamVolume(stream)
        view.ad(context.getString(R.string.stream_music))
        view.uzunBasinca(if (hasDetails) Runnable { currentDetails?.invoke() } else null)
        view.dinleyici(
            object : ParcaSutunKaydirici.Dinleyici {
                override fun degisti(k: ParcaSutunKaydirici, f: Float) {
                    val v = low + (f * (high - low)).roundToInt()
                    if (v == level) return
                    try {
                        audio.setStreamVolume(stream, v, 0)
                        level = v
                    } catch (e: SecurityException) {
                        Log.w(TAG, "Volume change refused", e)
                    }
                }
            }
        )
        onDispose { if (registered) context.unregisterReceiver(receiver) }
    }
    val shown = (level - low).toFloat() / (high - low)
    SideEffect { if (!view.tutuluyor()) view.seviye(shown.coerceIn(0f, 1f)) }
}

@Composable
private fun MediaDriver(view: LaunchableMedia, container: QuickSettingsContainerViewModel, listening: () -> Boolean) {
    val context = LocalContext.current
    val model =
        rememberViewModel("LoxyControlBoard.media", key = context) {
            container.mediaViewModelFactory.create(
                context,
                QuickSettingsContainerViewModel.mediaUiBehavior.carouselVisibility,
            )
        }
    LaunchedEffect(model) { model.setVisibility(listening) }
    LaunchedEffect(model.scrollToFirst) {
        // the players changed places: the one that plays is the first again
        if (model.scrollToFirst && model.cards.isNotEmpty()) {
            model.onCardSelected(0)
            model.onScrollToFirstCard()
        }
    }
    val card by remember(model) { derivedStateOf { model.cards.getOrNull(model.currentIndex) } }
    val count by remember(model) { derivedStateOf { model.cards.size } }
    val index by remember(model) { derivedStateOf { model.currentIndex } }

    val now = card
    val currentCard by rememberUpdatedState(now)
    // the times tick every second: only whether there is a way back and on is of interest
    val back by remember(model) { derivedStateOf { card?.actionBefore()?.onClick != null } }
    val next by remember(model) { derivedStateOf { card?.actionAfter()?.onClick != null } }
    val background = now?.background
    val cover by
        produceState<android.graphics.Bitmap?>(null, background) {
            val picture = (background as? Icon.Loaded)?.drawable
            val size = (COVER_DP * context.resources.displayMetrics.density).roundToInt()
            value = withContext(Dispatchers.Default) { runCatching { coverOf(picture, size) }.getOrNull() }
        }
    val appIcon =
        remember(now?.icon, context) {
            when (val i = now?.icon) {
                is Icon.Loaded -> i.drawable
                is Icon.Resource -> context.getDrawable(i.resId)
                else -> null
            }
        }
    val playing = now?.playPauseAction?.state is MediaSessionState.Playing
    val canPlay = now?.playPauseAction?.onClick != null
    val canCast = now?.outputSwitcherChipButton?.onClick != null

    SideEffect {
        view.calan(now?.title, now?.subtitle, playing)
        view.kapak(cover, appIcon)
        view.sayfalar(index, count) { model.onCardSelected(it) }
        view.dugme(ParcaMedyaKutusu.GERI, runnable(back) { currentCard?.actionBefore()?.onClick?.invoke() })
        view.dugme(ParcaMedyaKutusu.OYNAT, runnable(canPlay) { currentCard?.playPauseAction?.onClick?.invoke() })
        view.dugme(ParcaMedyaKutusu.ILERI, runnable(next) { currentCard?.actionAfter()?.onClick?.invoke() })
        view.dugme(ParcaMedyaKutusu.CIKIS, runnable(canCast) { currentCard?.outputSwitcherChipButton?.onClick?.invoke() })
        view.acinca {
            val c = currentCard
            if (c != null) c.onClick(view.expandable) else openMusic(context, container)
        }
    }
}

private const val COVER_DP = 64

private fun runnable(there: Boolean, what: () -> Unit): Runnable? = if (there) Runnable { what() } else null

private fun MediaCardViewModel.actionBefore() = navigation.left as? MediaSecondaryActionViewModel.Action

private fun MediaCardViewModel.actionAfter() = navigation.right as? MediaSecondaryActionViewModel.Action

/** Nothing plays: a tap opens the user's music app, if there is one. */
private fun openMusic(context: Context, container: QuickSettingsContainerViewModel) {
    val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
    if (intent.resolveActivity(context.packageManager) == null) return
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    container.loxyBoard.starter.postStartActivityDismissingKeyguard(intent, 0)
}
