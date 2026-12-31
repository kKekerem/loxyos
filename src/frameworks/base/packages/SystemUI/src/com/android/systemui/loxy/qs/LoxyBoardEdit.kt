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

import android.content.Context
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.lifecycle.rememberViewModel
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.loxy.LoxySysuiKeys
import com.android.systemui.loxy.ui.rememberLoxyColors
import com.android.systemui.qs.panels.ui.viewmodel.EditTileViewModel
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.android.systemui.qs.shared.model.TileCategory
import com.android.systemui.qs.ui.viewmodel.QuickSettingsContainerViewModel
import com.android.systemui.res.R
import com.loxy.common.LoxyDesign
import com.loxy.drawing.panel.ControlBoard
import com.loxy.kit.LoxyGlassButton
import com.loxy.kit.RoundIcon
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaDenetimKontrolu
import com.loxy.parca.ParcaDenetimTahtasi
import com.loxy.parca.ParcaSembol

/**
 * Arranging the panel (item 383). The board stays the board: the same controls in the same places get a minus badge and
 * a handle, a held one follows the finger and the others make room. Below it lie the controls that are not on it; a tap
 * puts one there. Android's own edit screen is not used any more.
 */
@Composable
fun LoxyBoardEdit(container: QuickSettingsContainerViewModel, modifier: Modifier = Modifier) {
    val model = container.editModeViewModel
    BackHandler { model.stopEditing() }
    DisposableEffect(model) { onDispose { model.stopEditing() } }

    val context = LocalContext.current
    val tiles by model.tiles.collectAsStateWithLifecycle(emptyList())
    val grid = rememberViewModel("LoxyBoardEdit") { container.loxyBoard.grid.create() }
    val undo = rememberViewModel("LoxyBoardEdit.undo") { grid.snapshotViewModelFactory.create() }
    val reset =
        rememberViewModel("LoxyBoardEdit.reset") {
            grid.resetDialogDelegateFactory.create { undo.clearStack() }
        }
    val large by grid.iconTilesViewModel.largeTilesState
    val now by rememberUpdatedState(tiles)
    val nowLarge by rememberUpdatedState(large)

    val hand =
        remember(model, grid, undo, context) {
            object : ParcaDenetimTahtasi.Duzenleyen {
                private fun tile(id: Any) = now.firstOrNull { it.isCurrent && it.tileSpec.spec == id }

                private fun keep() = undo.takeSnapshot(now.filter { it.isCurrent }.map { it.tileSpec }, nowLarge)

                override fun oynar(id: Any) = tile(id) != null

                override fun cikarilir(id: Any) = tile(id)?.isRemovable == true

                override fun boyutlanir(id: Any) = id == ControlBoard.MEDIA || tile(id) != null

                override fun cikar(id: Any) {
                    val t = tile(id) ?: return
                    keep()
                    model.removeTile(t.tileSpec)
                }

                override fun boyut(id: Any, larger: Boolean) {
                    if (id == ControlBoard.MEDIA) {
                        val i = MEDIA.indexOf(LoxyPrefs.getString(LoxySysuiKeys.QS_MEDIA_SIZE, "large")).coerceAtLeast(0)
                        // a tap says "smaller" of anything that covers more than a cell: from the smallest it starts again
                        val next = if (larger) (i + 1).coerceAtMost(MEDIA.lastIndex) else (i + MEDIA.lastIndex) % MEDIA.size
                        Settings.Secure.putString(context.contentResolver, LoxySysuiKeys.QS_MEDIA_SIZE, MEDIA[next])
                        return
                    }
                    val t = tile(id) ?: return
                    if (larger == (t.tileSpec in nowLarge)) return
                    keep()
                    grid.iconTilesViewModel.resize(t.tileSpec, toIcon = !larger)
                }

                override fun sira(ids: List<Any>) {
                    val all = now.filter { it.isCurrent }.map { it.tileSpec }
                    val bySpec = all.associateBy { it.spec }
                    val moved = ids.mapNotNull { bySpec[it] }
                    val movedSet = moved.toSet()
                    // the connections of the group are not among them: they keep their places in the list
                    var i = 0
                    val next: List<TileSpec> = all.map { if (it in movedSet) moved[i++] else it }
                    if (next == all) return
                    keep()
                    model.setTiles(next)
                }
            }
        }

    val colors = rememberLoxyColors()
    val ink = rememberInk()
    Column(modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, bottom = 14.dp),
        ) {
            Text(
                stringResource(R.string.loxy_panel_edit_title),
                color = colors.text1,
                fontSize = LoxyDesign.TYPE_TITLE.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            RoundIcon(
                ink,
                ParcaSembol.GERI_AL,
                stringResource(com.android.internal.R.string.undo),
                enabled = undo.canUndo,
            ) { undo.undo() }
            RoundIcon(ink, ParcaSembol.SIFIRLA, stringResource(R.string.loxy_panel_edit_reset)) { reset.showDialog() }
            LoxyGlassButton(stringResource(R.string.loxy_panel_edit_done), { model.stopEditing() }, primary = true)
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            LoxyControlBoard(container, listening = { true }, edit = hand)
            val rest = tiles.filterNot { it.isCurrent }
            val (apps, own) = rest.partition { it.category == TileCategory.PROVIDED_BY_APP }
            val add: (EditTileViewModel) -> Unit = { t ->
                undo.takeSnapshot(now.filter { it.isCurrent }.map { it.tileSpec }, nowLarge)
                model.addTile(t.tileSpec)
            }
            AddBoard(stringResource(R.string.loxy_panel_edit_add), own, add)
            AddBoard(stringResource(R.string.loxy_panel_edit_add_apps), apps, add)
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars).padding(bottom = 24.dp))
        }
    }
}

/** From the smallest to the largest. */
private val MEDIA = listOf("small", "medium", "large")

/** Controls that are not on the panel, each with its name, two beside each other on one glass. */
@Composable
private fun AddBoard(title: String, tiles: List<EditTileViewModel>, onAdd: (EditTileViewModel) -> Unit) {
    if (tiles.isEmpty()) return
    val context = LocalContext.current
    val colors = rememberLoxyColors()
    val glass = rememberLoxyPlaceSystemGlass("denetim_merkezi")
    val board = remember(context) { ParcaDenetimTahtasi(context).apply { tekCam(true) } }
    val views = remember(board) { HashMap<TileSpec, ParcaDenetimKontrolu>() }
    val currentAdd by rememberUpdatedState(onAdd)
    val accent = rememberInk().accent
    Text(
        title,
        color = colors.text2,
        fontSize = LoxyDesign.TYPE_GROUP_HEADER.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 6.dp, top = 26.dp, bottom = 10.dp),
    )
    SideEffect {
        views.keys.retainAll(tiles.mapTo(HashSet()) { it.tileSpec })
        board.zemin(colors.text1.luminance() > 0.5f)
        board.camli(glass)
        board.sutun(COLUMNS, COLUMNS)
        board.ogeler(
            tiles.map { t ->
                val view =
                    views.getOrPut(t.tileSpec) {
                        ParcaDenetimKontrolu(context)
                            .bicim(ParcaDenetimKontrolu.Bicim.ORTA)
                            .ad(t.label.text)
                            .ayrinti(t.appName?.text)
                            .renk(ControlBoard.color(t.tileSpec.spec) ?: accent.toArgb())
                            .also { v ->
                                val own = ControlBoard.symbol(t.tileSpec.spec)
                                if (own != 0) v.sembol(own) else v.simge(t.icon.picture(context))
                                v.contentDescription = context.getString(R.string.loxy_panel_edit_add_one, t.label.text)
                            }
                    }
                view.dinleyici { _, _ -> currentAdd(t) }
                ParcaDenetimTahtasi.Oge(t.tileSpec.spec, view, 2, 1, false)
            }
        )
    }
    key(board) { AndroidView(factory = { board }, modifier = Modifier.fillMaxWidth()) }
}

private const val COLUMNS = 4

private fun Icon.picture(context: Context) =
    when (this) {
        is Icon.Loaded -> drawable.constantState?.newDrawable(context.resources, context.theme) ?: drawable
        is Icon.Resource -> context.getDrawable(resId)
        else -> null
    }
