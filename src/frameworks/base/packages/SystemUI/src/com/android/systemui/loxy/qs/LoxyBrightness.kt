/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.brightness.ui.viewmodel.BrightnessSliderViewModel
import com.android.systemui.brightness.ui.viewmodel.Drag
import com.android.systemui.loxy.LoxyIslandBridge
import com.android.systemui.res.R
import com.android.systemui.util.policy.PolicyRestriction
import com.loxy.kit.material.Slider
import com.loxy.parca.ParcaSembol
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What every brightness control of Loxy knows and does: the upright one of the board, the lying one of its own window. */
@Stable
internal class LoxyBrightness(
    private val context: Context,
    private val scope: CoroutineScope,
    private val model: BrightnessSliderViewModel,
    /** The notch says the level too (where the control itself is not at the top of the screen). */
    private val tellIsland: Boolean,
) {
    private var restriction by mutableStateOf<PolicyRestriction.Restricted?>(null)
    /** An app holds the brightness of its window: nothing one does here is seen, so it is said. */
    private var held = false

    internal fun set(restriction: PolicyRestriction, held: Boolean) {
        this.restriction = restriction as? PolicyRestriction.Restricted
        this.held = held
    }

    val open: Boolean
        get() = restriction == null

    private val range: Int
        get() = (model.maxBrightness.value - model.minBrightness.value).coerceAtLeast(1)

    /** 0..1; null while it is not known yet. */
    val level: Float?
        get() =
            model.currentBrightness.value
                .takeIf { it != BrightnessSliderViewModel.initialValue.value }
                ?.let { ((it - model.minBrightness.value).toFloat() / range).coerceIn(0f, 1f) }

    private fun gamma(f: Float) = GammaBrightness(model.minBrightness.value + (f * range).roundToInt())

    fun drag(f: Float) {
        if (held) model.showToast(context, com.android.internal.R.string.brightness_unable_adjust_msg)
        scope.launch { model.onDrag(Drag.Dragging(gamma(f))) }
        if (tellIsland) LoxyIslandBridge.onBrightness(context, f)
    }

    fun stop(f: Float) {
        scope.launch { model.onDrag(Drag.Stopped(gamma(f))) }
        model.emitBrightnessTouchForFalsing()
    }

    /** Whoever runs this phone has closed it: their page says so. */
    fun refuse() {
        restriction?.let { model.showPolicyRestrictionDialog(it) }
    }
}

@Composable
internal fun rememberLoxyBrightness(model: BrightnessSliderViewModel, tellIsland: Boolean): LoxyBrightness {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val restriction by
        model.policyRestriction.collectAsStateWithLifecycle(initialValue = PolicyRestriction.NoRestriction)
    val held by model.brightnessOverriddenByWindow.collectAsStateWithLifecycle()
    val it = remember(context, scope, model, tellIsland) { LoxyBrightness(context, scope, model, tellIsland) }
    SideEffect { it.set(restriction, held) }
    return it
}

/** 372: the brightness window (the brightness row of Settings, the brightness keys): one glass capsule with Stüdyo's slider. */
@Composable
internal fun LoxyBrightnessBar(model: BrightnessSliderViewModel, modifier: Modifier = Modifier) {
    val brightness = rememberLoxyBrightness(model, tellIsland = false)
    val level = brightness.level ?: return
    // what the finger says counts until the system has followed
    var last by remember { mutableFloatStateOf(level) }
    Box(modifier.fillMaxWidth(), Alignment.TopCenter) {
        LoxyPlatter("popover", 32.dp, Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            Slider(
                value = level,
                onValueChange = {
                    last = it
                    brightness.drag(it)
                },
                onValueChangeFinished = { brightness.stop(last) },
                modifier = Modifier.align(Alignment.Center).heightIn(min = 64.dp).padding(horizontal = 6.dp),
                enabled = brightness.open,
                ends = ParcaSembol.GUNES_KUCUK to ParcaSembol.GUNES,
                says = stringResource(R.string.accessibility_brightness),
            )
            if (!brightness.open) Box(Modifier.matchParentSize().clickable(null, null) { brightness.refuse() })
        }
    }
}
