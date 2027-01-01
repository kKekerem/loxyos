/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.capture

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.systemui.loxy.qs.LoxyPlatter
import com.android.systemui.loxy.ui.LoxySettle
import com.android.systemui.res.R
import com.android.systemui.screencapture.record.smallscreen.player.ui.viewmodel.VideoPlayerControlsViewModel
import com.loxy.common.LoxyDesign
import com.loxy.kit.Ink
import com.loxy.kit.RoundIcon
import com.loxy.kit.Sign
import com.loxy.kit.material.Slider
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaSembol
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * 372: the page after a recording. The video stands in the middle, what steers it under it (nothing lies on the picture),
 * and what can be done with it in one row at the thumb. On its side the picture keeps the height and the rest goes beside it.
 */
@Composable
internal fun LoxyRecordedPage(
    ink: Ink,
    onClose: () -> Unit,
    video: @Composable (Modifier) -> Unit,
    controls: @Composable (Modifier) -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val wide = LocalConfiguration.current.run { screenWidthDp > screenHeightDp }
    Box(Modifier.fillMaxSize().background(ink.ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (wide) {
            Row(Modifier.fillMaxSize().padding(horizontal = LoxyDesign.PAGE_MARGIN.dp)) {
                video(Modifier.weight(1f).fillMaxHeight().padding(vertical = 12.dp))
                Spacer(Modifier.width(24.dp))
                Column(Modifier.width(340.dp).fillMaxHeight().padding(bottom = 12.dp)) {
                    Head(ink, onClose)
                    Spacer(Modifier.weight(1f))
                    controls(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), content = actions)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Head(ink, onClose, Modifier.padding(horizontal = LoxyDesign.PAGE_MARGIN.dp))
                video(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
                controls(Modifier.fillMaxWidth().padding(horizontal = LoxyDesign.PAGE_MARGIN.dp))
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), content = actions)
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun Head(ink: Ink, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(56.dp), Alignment.CenterStart) {
        RoundIcon(ink, ParcaSembol.KAPAT, stringResource(com.android.internal.R.string.close_button_text), onTap = onClose)
        Text(
            stringResource(R.string.quick_settings_screen_record_label),
            Modifier.align(Alignment.Center).padding(horizontal = 56.dp),
            color = ink.text,
            fontSize = LoxyDesign.TYPE_BAR_TITLE.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Stop and go, where the video stands, how much is left, its sound. [vm] null: there is no video yet, the places stay. */
@Composable
internal fun LoxyVideoControls(ink: Ink, vm: VideoPlayerControlsViewModel?, modifier: Modifier = Modifier) {
    val length = max(1, vm?.videoDurationMillis ?: 1)
    // the texts change once a second; only the bar follows every step
    val at by remember(vm) { derivedStateOf { (vm?.videoPositionMillis ?: 0) / 1000 } }
    Row(modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        val plays = vm?.playing == true
        RoundIcon(
            ink,
            if (plays) ParcaSembol.DURAKLAT else ParcaSembol.OYNAT,
            stringResource(if (plays) R.string.screen_record_pause else R.string.screen_record_play),
            enabled = vm != null,
        ) {
            vm?.updatePlaying(!plays)
        }
        Time(ink, if (vm == null) "" else clock(at), Modifier.padding(start = 8.dp))
        Box(Modifier.weight(1f)) { Position(vm, length) }
        Time(ink, if (vm == null) "" else "-" + clock(max(0, (length + 500) / 1000 - at)), Modifier.padding(end = 8.dp))
        val muted = vm?.muted == true || vm?.hasSound == false
        RoundIcon(
            ink,
            if (muted) ParcaSembol.HOPARLOR_KAPALI else ParcaSembol.HOPARLOR_2,
            stringResource(if (muted) R.string.screen_record_unmute else R.string.screen_record_mute),
            enabled = vm?.hasSound == true,
        ) {
            vm?.updateMuted(!muted)
        }
    }
}

@Composable
private fun Position(vm: VideoPlayerControlsViewModel?, length: Int) {
    Slider(
        value = (vm?.videoPositionMillis ?: 0).toFloat().coerceAtMost(length.toFloat()),
        onValueChange = { vm?.seek(it.roundToInt()) },
        onValueChangeFinished = { vm?.seekFinished() },
        valueRange = 0f..length.toFloat(),
        enabled = vm != null,
        says = vm?.a11yProgressDescription,
    )
}

@Composable
private fun Time(ink: Ink, text: String, modifier: Modifier) {
    Text(
        text,
        modifier.widthIn(min = 38.dp),
        color = ink.soft,
        fontSize = LoxyDesign.TYPE_ROW_SUMMARY.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
    )
}

/** 1:05, 1:02:05. */
private fun clock(seconds: Int): String {
    val rest = "%02d".format(seconds % 60)
    val minutes = seconds / 60
    return if (minutes < 60) "$minutes:$rest" else "${minutes / 60}:${"%02d".format(minutes % 60)}:$rest"
}

/**
 * 372: something that just happened, said for a moment in a glass capsule that comes down from the edge, with one way back
 * ([action]). [gone] hears once that it has left, and whether the way back was taken.
 */
@Composable
internal fun LoxySaid(text: String, symbol: Int, action: String?, modifier: Modifier = Modifier, gone: (Boolean) -> Unit) {
    val ink = rememberInk()
    val left by rememberUpdatedState(gone)
    var here by remember { mutableStateOf(false) }
    var taken by remember { mutableStateOf(false) }
    val there by
        animateFloatAsState(if (here) 1f else 0f, if (here) LoxySettle.soft(300f) else LoxySettle.soft(520f), label = "said") {
            if (it == 0f) left(taken)
        }
    val reader = LocalAccessibilityManager.current
    LaunchedEffect(Unit) {
        here = true
        delay(
            reader?.calculateRecommendedTimeoutMillis(
                SAID_MS, containsIcons = true, containsText = true, containsControls = action != null
            ) ?: SAID_MS
        )
        here = false
    }
    // the glass is a view: it is moved by its place, a layer's shift would leave it behind
    LoxyPlatter("uyari", 26.dp, modifier.offset { IntOffset(0, (-20.dp.toPx() * (1f - there)).roundToInt()) }, there = { there }) {
        Row(
            Modifier.graphicsLayer { alpha = there }
                .heightIn(min = 52.dp)
                .padding(start = 18.dp, end = if (action == null) 22.dp else 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Sign(symbol, 22.dp, ink.text)
            Text(
                text,
                Modifier.weight(1f, fill = false).padding(vertical = 10.dp),
                color = ink.text,
                fontSize = LoxyDesign.TYPE_BODY.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (action != null) {
                Box(
                    Modifier.heightIn(min = 44.dp)
                        .clickable(null, null, enabled = here, role = Role.Button) {
                            taken = true
                            here = false
                        }
                        .padding(horizontal = 14.dp),
                    Alignment.Center,
                ) {
                    Text(action, color = ink.words, fontSize = LoxyDesign.TYPE_BODY.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

private const val SAID_MS = 4000L
