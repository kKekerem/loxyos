/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.loxy.common.LoxyHaptics
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Farther from straight than this nobody wants a straight picture, in degrees. */
private const val NEAR = 15f
/** Straight; once it is, it stays so a little longer, or it would flicker. */
private const val STRAIGHT = 0.6f
private const val STILL_STRAIGHT = 1.2f

/**
 * The horizon (item 403.88): a line in the middle of the picture lies as the world does. When it meets its two ends the
 * phone is straight: the line turns yellow and the phone ticks once. Part of the grid; gone while the phone is far off.
 */
@Composable
internal fun Level(modifier: Modifier) {
    val sensors = LocalContext.current.getSystemService(SensorManager::class.java)
    val view = LocalView.current
    var turned by remember { mutableFloatStateOf(0f) }
    var near by remember { mutableStateOf(false) }
    var straight by remember { mutableStateOf(false) }
    DisposableEffect(sensors) {
        val listener =
            object : SensorEventListener {
                private var x = 0f
                private var y = 0f

                override fun onSensorChanged(e: SensorEvent) {
                    // the hand trembles faster than it turns
                    x += (e.values[0] - x) * 0.3f
                    y += (e.values[1] - y) * 0.3f
                    // lying flat there is no horizon
                    if (hypot(x, y) < 4f) {
                        near = false
                        return
                    }
                    val a = Math.toDegrees(atan2(x, y).toDouble()).toFloat()
                    val off = abs(a - (a / 90f).roundToInt() * 90f)
                    turned = a
                    near = off < NEAR
                    straight = off < if (straight) STILL_STRAIGHT else STRAIGHT
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
        sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sensors.unregisterListener(listener) }
    }
    LaunchedEffect(straight) { if (straight && near) LoxyHaptics.tick(view) }
    val shown = animateFloatAsState(if (near) 1f else 0f, spring(1f, 300f), label = "")
    Canvas(modifier.graphicsLayer { alpha = shown.value }) {
        val quarter = (turned / 90f).roundToInt() * 90f
        val ink = if (straight) Color(YELLOW) else Color.White
        val half = 44.dp.toPx()
        val end = 14.dp.toPx()
        val gap = 6.dp.toPx()
        val thick = 1.5.dp.toPx()
        rotate(quarter) {
            drawLine(ink, center - Offset(half + gap + end, 0f), center - Offset(half + gap, 0f), thick, StrokeCap.Round)
            drawLine(ink, center + Offset(half + gap, 0f), center + Offset(half + gap + end, 0f), thick, StrokeCap.Round)
        }
        rotate(if (straight) quarter else turned) {
            drawLine(ink, center - Offset(half, 0f), center + Offset(half, 0f), thick, StrokeCap.Round)
        }
    }
}
