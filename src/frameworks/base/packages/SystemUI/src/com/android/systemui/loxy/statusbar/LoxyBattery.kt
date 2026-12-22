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

package com.android.systemui.loxy.statusbar

import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.android.systemui.common.ui.compose.load
import com.android.systemui.loxy.rememberLoxyBool
import com.android.systemui.loxy.rememberLoxyInt
import com.android.systemui.loxy.rememberLoxyString
import com.android.systemui.statusbar.phone.domain.interactor.IsAreaDark
import com.android.systemui.statusbar.pipeline.battery.shared.ui.BatteryGlyph
import com.android.systemui.statusbar.pipeline.battery.ui.composable.UnifiedBattery
import com.android.systemui.statusbar.pipeline.battery.ui.viewmodel.BatteryViewModel
import com.loxy.common.LoxyKeys
import com.loxy.drawing.LoxyBatteryMotion
import com.loxy.drawing.LoxyBatteryPainter
import com.loxy.drawing.LoxyBatteryStyle

/**
 * Status bar battery honouring [LoxyKeys.SB_BATTERY_STYLE]. "icon" renders the stock [UnifiedBattery] untouched, every
 * other style is drawn by [LoxyBatteryPainter] from the same [BatteryViewModel].
 *
 * Must be used like [UnifiedBattery]: the caller passes the status bar battery [height].
 */
@Composable
fun LoxyStatusBarBattery(
    viewModel: BatteryViewModel,
    isDarkProvider: () -> IsAreaDark,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val style by rememberLoxyString(LoxyKeys.SB_BATTERY_STYLE, LoxyBatteryStyle.PILL)
    if (!LoxyBatteryStyle.isCustom(style)) {
        UnifiedBattery(
            viewModel = viewModel,
            isDarkProvider = isDarkProvider,
            modifier = modifier.height(height).wrapContentWidth(),
        )
        return
    }

    val sizePercent by rememberLoxyInt(LoxyKeys.SB_BATTERY_SIZE, 100)
    val percentSetting by rememberLoxyBool(LoxyKeys.SB_BATTERY_PERCENT, true)
    val showPercent = percentSetting || style == LoxyBatteryStyle.TEXT
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val tall = height * (sizePercent.coerceIn(80, 140) / 100f)
    val heightPx = with(density) { tall.toPx() }

    val level = (viewModel.level ?: 0).coerceIn(0, 100)
    val charging = viewModel.isCharging
    val powerSave = viewModel.attribution == BatteryGlyph.Plus
    val text = "$level%"

    // Springs only (Madde 24): the charge glides to a new level, the bolt pops out of the number, and plugging in
    // sends one pass of light over the charge.
    val shownLevel by animateFloatAsState(level.toFloat(), spring(dampingRatio = 1f, stiffness = 120f), label = "level")
    val charge by
        animateFloatAsState(if (charging) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 420f), label = "charge")
    val sheen = remember { Animatable(1f) }
    var wasCharging by remember { mutableStateOf(charging) }
    LaunchedEffect(charging) {
        if (charging && !wasCharging) {
            sheen.snapTo(0f)
            sheen.animateTo(1f, spring(dampingRatio = 1f, stiffness = 22f, visibilityThreshold = 0.005f))
        }
        wasCharging = charging
    }

    val painter = remember { LoxyBatteryPainter() }
    val widthPx = painter.measure(style, heightPx, text, showPercent, charge)
    var bounds by remember { mutableStateOf(Rect()) }
    val description = viewModel.contentDescription.load() ?: ""

    Canvas(
        modifier =
            modifier
                .height(tall)
                .width(with(density) { widthPx.toDp() })
                .onLayoutRectChanged { relativeLayoutBounds ->
                    bounds =
                        with(relativeLayoutBounds.boundsInScreen) { Rect(left, top, right, bottom) }
                },
        contentDescription = description,
    ) {
        val dark = isDarkProvider().isDarkTheme(bounds)
        drawIntoCanvas { canvas ->
            painter.draw(
                canvas = canvas.nativeCanvas,
                style = style,
                width = size.width,
                height = size.height,
                level = level,
                text = text,
                showPercent = showPercent,
                charging = charging,
                powerSave = powerSave,
                darkBackground = dark,
                rtl = rtl,
                motion = LoxyBatteryMotion(shownLevel, charge, sheen.value),
            )
        }
    }
}
