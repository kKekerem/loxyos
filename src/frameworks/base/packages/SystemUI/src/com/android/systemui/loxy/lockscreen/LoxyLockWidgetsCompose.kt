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

package com.android.systemui.loxy.lockscreen

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import com.android.systemui.charging.LoxyChargeEffectState
import com.android.systemui.loxy.loxyGlassOfPart
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import kotlin.math.roundToInt

/**
 * The lock / AOD editor's widgets at their own cells of the lock canvas
 * (LOXY_KILIT_AOD_DUZENLEYICI.md, [LoxyCanvasWidgets]). The area is the screen between the
 * status bar and the navigation bar, as for the rest of the canvas ([LoxyCanvasView]). Placed
 * above the lock screen layout: each widget takes touches only inside its own frame. The
 * frames stay composed while dozing (only hidden) so a view is never re-parented. [covered]: something lies over the
 * whole lock screen (the PIN pad, the shade); on the way there the frames fade with it (loxyVeil).
 */
@Composable
fun LoxyCanvasWidgetsArea(
    activityStarter: ActivityStarter,
    modifier: Modifier = Modifier,
    covered: () -> Boolean = { false },
) {
    val context = LocalContext.current
    val controller = remember(context) { LoxyCanvasWidgetController(context, activityStarter) }
    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.stop() }
    }
    val shown = controller.shown.value
    if (shown.isEmpty()) return
    val awake = controller.awake.value
    LoxyCanvasSource.start(context)
    val light = LoxyCanvasSource.lightWallpaper
    SideEffect { controller.setLightWallpaper(light) }
    val aside = rememberLoxyChargeEffect().value
    val view = LocalView.current
    val area = remember { Rect() }
    val cell = remember { RectF() }
    Layout(
        content = {
            for (s in shown) {
                key(s.frame) {
                    AndroidView(
                        factory = { s.frame },
                        update = { frame ->
                            // item 223: in on the system spring when the lock screen wakes; the charging animation
                            // writes its level where they are
                            when {
                                !awake -> frame.hide()
                                aside -> frame.leave()
                                else -> frame.show(s.item.element.alpha)
                            }
                            frame.park(covered())
                        },
                        // the glass of the frame lies outside Compose: the view that holds the frame is told
                        modifier = Modifier.loxyGlassOfPart { s.frame.parent as? View },
                    )
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        loxyCanvasArea(view, width, height, area)
        // Item 224 (16 Dec): the canvas cells run edge to edge and touch each other; a widget's glass then sat on the
        // screen edge and against its neighbour. At the screen edges it keeps the notification cards' side line, between
        // cells a gutter (half on each side).
        val side = view.resources.getDimensionPixelSize(R.dimen.notification_side_paddings_single)
        val half = 4f * view.resources.displayMetrics.density
        val rects =
            shown.map { s ->
                LoxyCanvasRenderer.cellRect(s.item.element, area, LoxyCanvasLayout.LOCK, cell)
                val l = if (cell.left <= area.left + 0.5f) area.left + side.toFloat() else cell.left + half
                val r = if (cell.right >= area.right - 0.5f) area.right - side.toFloat() else cell.right - half
                Rect(
                    l.roundToInt(),
                    (cell.top + half).roundToInt(),
                    r.roundToInt(),
                    (cell.bottom - half).roundToInt(),
                )
            }
        val placeables =
            measurables.mapIndexed { i, m ->
                val r = rects[i]
                m.measure(Constraints.fixed(r.width().coerceAtLeast(0), r.height().coerceAtLeast(0)))
            }
        layout(width, height) {
            placeables.forEachIndexed { i, p -> p.place(rects[i].left, rects[i].top) }
        }
    }
}

/** Whether the charging animation is on the screen. */
@Composable
internal fun rememberLoxyChargeEffect(): State<Boolean> {
    val on = remember { mutableStateOf(LoxyChargeEffectState.active) }
    DisposableEffect(Unit) {
        val listener = LoxyChargeEffectState.Listener { on.value = it }
        LoxyChargeEffectState.addListener(listener)
        on.value = LoxyChargeEffectState.active
        onDispose { LoxyChargeEffectState.removeListener(listener) }
    }
    return on
}
