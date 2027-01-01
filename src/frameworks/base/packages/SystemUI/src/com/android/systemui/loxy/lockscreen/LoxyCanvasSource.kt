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

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.database.ContentObserver
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowInsets
import androidx.annotation.MainThread
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyCanvasStore
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the user put where on the lock screen, and whether the wallpaper under it is light: read once for everything of
 * the lock screen that is laid out by it, and again only when one of the two changes.
 */
object LoxyCanvasSource {
    private const val TAG = "LoxyCanvasSource"
    private val loader = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val layoutState = mutableStateOf<LoxyCanvasLayout?>(null)
    private val lightState = mutableStateOf(false)
    private var started = false

    /** null until it is read for the first time. */
    val layout: LoxyCanvasLayout?
        get() = layoutState.value

    /** The wallpaper carries dark text better than white. */
    val lightWallpaper: Boolean
        get() = lightState.value

    @MainThread
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext ?: context
        app.contentResolver.registerContentObserver(
            LoxyCanvasStore.URI,
            false,
            object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) = readLayout(app)
            },
        )
        readLayout(app)
        val wallpapers = WallpaperManager.getInstance(app)
        wallpapers.addOnColorsChangedListener({ _, _ -> readWallpaper(wallpapers) }, main)
        readWallpaper(wallpapers)
    }

    private fun readLayout(c: Context) =
        loader.execute {
            try {
                val l = LoxyCanvasStore.read(c.contentResolver)
                main.post { layoutState.value = l }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Layout document not available", e)
            }
        }

    private fun readWallpaper(w: WallpaperManager) =
        loader.execute {
            // the lock screen has none of its own: it shows the home screen's
            val c =
                w.getWallpaperColors(WallpaperManager.FLAG_LOCK)
                    ?: w.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            val light = c != null && c.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            main.post { lightState.value = light }
        }
}

/** The layout document; the caller recomposes when the user changes it. */
@Composable
fun rememberLoxyCanvas(): LoxyCanvasLayout? {
    LoxyCanvasSource.start(LocalContext.current)
    return LoxyCanvasSource.layout
}

/** What is written or drawn straight on the wallpaper, or on clear glass over it. */
@Composable
fun loxyLockInk(): Color {
    LoxyCanvasSource.start(LocalContext.current)
    return if (LoxyCanvasSource.lightWallpaper) Color(0xDE000000) else Color.White
}

/** The part of the screen the cells divide: from below the notch (item 120) down to the navigation bar. */
internal fun loxyCanvasArea(view: View, width: Int, height: Int, out: Rect) {
    val insets = view.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
    out.set(0, LoxyCanvasRenderer.canvasTop(view), width, height - (insets?.bottom ?: 0))
}

/** [content] of each of [elements] as a square in the middle of its cells, as the editor shows it. */
@Composable
fun LoxyCanvasSquares(
    elements: List<LoxyCanvasLayout.Element>,
    modifier: Modifier = Modifier,
    content: @Composable (LoxyCanvasLayout.Element) -> Unit,
) {
    val view = LocalView.current
    val area = remember { Rect() }
    val cell = remember { RectF() }
    Layout(
        content = {
            for (e in elements) key(e.id) { Box(propagateMinConstraints = true) { content(e) } }
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        loxyCanvasArea(view, constraints.maxWidth, constraints.maxHeight, area)
        val at = IntArray(measurables.size * 2)
        val placed =
            measurables.mapIndexed { i, m ->
                LoxyCanvasRenderer.cellRect(elements[i], area, LoxyCanvasLayout.LOCK, cell)
                val side = (min(cell.width(), cell.height()) * LoxyCanvasRenderer.SHORTCUT_SHARE).roundToInt()
                at[2 * i] = (cell.centerX() - side / 2f).roundToInt()
                at[2 * i + 1] = (cell.centerY() - side / 2f).roundToInt()
                m.measure(Constraints.fixed(side.coerceAtLeast(0), side.coerceAtLeast(0)))
            }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placed.forEachIndexed { i, p -> p.place(at[2 * i], at[2 * i + 1]) }
        }
    }
}
