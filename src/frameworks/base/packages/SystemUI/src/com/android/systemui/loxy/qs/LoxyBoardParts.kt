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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.service.quicksettings.Tile
import android.view.View
import com.android.settingslib.graph.SignalDrawable
import com.android.systemui.animation.Expandable
import com.android.systemui.animation.LaunchableView
import com.android.systemui.animation.LaunchableViewDelegate
import com.android.systemui.loxy.LoxyPanelMotion
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.flags.QsDetailedView
import com.android.systemui.qs.panels.domain.interactor.TextFeedbackInteractor
import com.android.systemui.qs.panels.ui.viewmodel.DetailsViewModel
import com.android.systemui.qs.panels.ui.viewmodel.InfiniteGridViewModel
import com.android.systemui.qs.panels.ui.viewmodel.TileViewModel
import com.android.systemui.qs.panels.ui.viewmodel.toUiState
import com.android.systemui.qs.pipeline.shared.TileSpec
import com.loxy.drawing.panel.ControlBoard
import com.loxy.drawing.panel.PanelPlan
import com.loxy.parca.ParcaBaglantiGrubu
import com.loxy.parca.ParcaDenetimKontrolu
import com.loxy.parca.ParcaDenetimTahtasi
import com.loxy.parca.ParcaMedyaKutusu
import com.loxy.parca.ParcaSembol
import com.loxy.parca.ParcaSutunKaydirici
import javax.inject.Inject
import kotlin.math.min

/** What the control board needs besides the panel's own models. */
class LoxyBoardModels
@Inject
constructor(
    val grid: InfiniteGridViewModel.Factory,
    private val feedback: TextFeedbackInteractor,
    val starter: ActivityStarter,
) {
    /** The name of a control without a label, in the panel's toolbar for a moment. */
    fun sayName(spec: TileSpec) = feedback.requestShowFeedback(spec)
}

/** A control whose windows (Internet, Bluetooth, an app) grow out of it. */
internal class LaunchableControl(context: Context) : ParcaDenetimKontrolu(context), LaunchableView {
    private val delegate = LaunchableViewDelegate(this) { super.setVisibility(it) }
    /** Nothing to see: the launch animation reads the corner it starts with from here. */
    private val shape = GradientDrawable().apply { setColor(Color.TRANSPARENT) } // parca: görünmez, açılış köşeyi buradan okur
    val expandable = Expandable.fromView(this)

    init {
        background = shape
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shape.cornerRadius = min(w, h) / 2f
    }

    override fun setShouldBlockVisibilityChanges(block: Boolean) = delegate.setShouldBlockVisibilityChanges(block)

    override fun setVisibility(visibility: Int) = delegate.setVisibility(visibility)
}

private class LaunchableGroup(context: Context) : ParcaBaglantiGrubu(context) {
    override fun yeniKontrol(c: Context): ParcaDenetimKontrolu = LaunchableControl(c)
}

/** The player; the music app grows out of it. */
internal class LaunchableMedia(context: Context) : ParcaMedyaKutusu(context), LaunchableView {
    private val delegate = LaunchableViewDelegate(this) { super.setVisibility(it) }
    val expandable = Expandable.fromView(this)

    override fun setShouldBlockVisibilityChanges(block: Boolean) = delegate.setShouldBlockVisibilityChanges(block)

    override fun setVisibility(visibility: Int) = delegate.setVisibility(visibility)
}

/** Everything that lies on one board. The parts live as long as the board; a control as long as its tile. */
internal class BoardParts(val context: Context) {
    val board = ParcaDenetimTahtasi(context)
    val group: ParcaBaglantiGrubu = LaunchableGroup(context)
    val media = LaunchableMedia(context)
    val brightness: ParcaSutunKaydirici =
        ParcaSutunKaydirici(context).semboller(ParcaSembol.GUNES_KUCUK, ParcaSembol.GUNES_KUCUK, ParcaSembol.GUNES)
    val volume: ParcaSutunKaydirici =
        ParcaSutunKaydirici(context)
            .semboller(
                ParcaSembol.HOPARLOR_KAPALI,
                ParcaSembol.HOPARLOR_1,
                ParcaSembol.HOPARLOR_2,
                ParcaSembol.HOPARLOR_3,
            )
    val pose = BoardPose()
    private val controls = HashMap<TileSpec, LaunchableControl>()

    init {
        board.tekCam(true)
        board.durus(pose)
    }

    fun control(spec: TileSpec): LaunchableControl = controls.getOrPut(spec) { LaunchableControl(context) }

    fun groupControl(i: Int): LaunchableControl = group.kontrol(i) as LaunchableControl

    fun keep(specs: Set<TileSpec>) {
        controls.keys.retainAll(specs)
    }

    /** Whether what lies behind the board is dark. */
    fun ground(dark: Boolean) {
        board.zemin(dark)
        group.zemin(dark)
        media.zemin(dark)
    }
}

/** The parts come with the panel (item 317.5): the same plan as the other parts of the panel. */
internal class BoardPose : ParcaDenetimTahtasi.Durus {
    var motion: LoxyPanelMotion? = null
    /** How strong the host shows the whole board. */
    var strength: () -> Float = { 1f }
    /** Place of the board in the window. */
    var x = 0f
    var y = 0f
    private val pose = PanelPlan.Pose()

    override fun yolda(): Boolean = (motion?.progress() ?: 1f) != 1f || strength() != 1f

    override fun ver(px: Float, py: Float, w: Float, h: Float, out: FloatArray) {
        val m = motion ?: return
        val p = m.progress()
        if (p == 1f) return
        PanelPlan.pose(pose, m.style, p, x + px, y + py, w, h, m.width, m.hang + m.height, m.hang, m.side)
        out[0] = pose.x
        out[1] = pose.y
        out[2] = pose.scale
        out[3] = pose.alpha
    }

    override fun cam(): Float = strength()
}

/** A tile on its control: what it shows and what the fingers do. The rules are those of the stock tile (Tile.kt). */
internal class TileBinder(
    private val tile: TileViewModel,
    private val view: LaunchableControl,
    /** A capsule with its name; else a circle. */
    private val large: Boolean,
    private val connection: Boolean,
    private val accent: Int,
    private val details: DetailsViewModel,
    private val models: LoxyBoardModels,
) {
    private val context = view.context
    private val spec = tile.spec.spec
    private var icon: QSTile.Icon? = null
    private var symbol = -1
    private var on = false
    private var searching = false
    private val joins: (Boolean) -> Unit = { search() }

    init {
        view.bicim(if (large) ParcaDenetimKontrolu.Bicim.ORTA else ParcaDenetimKontrolu.Bicim.DAIRE)
        view.renk(ControlBoard.color(spec) ?: accent)
        view.baglanti(connection)
        bind(tile.currentState)
        if (ControlBoard.symbol(spec) == ParcaSembol.WIFI) {
            view.addOnAttachStateChangeListener(
                object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        LoxyWifiJoin.add(context, joins)
                        search()
                    }

                    override fun onViewDetachedFromWindow(v: View) = LoxyWifiJoin.remove(joins)
                }
            )
        }
    }

    /** The waves of the Wi-Fi symbol while the phone joins a network. */
    private fun search() {
        val now = LoxyWifiJoin.joining && symbol == ParcaSembol.WIFI
        if (now == searching) return
        searching = now
        view.arar(now, !now && on && symbol == ParcaSembol.WIFI)
    }

    fun bind(state: QSTile.State) {
        val ui = state.toUiState(context.resources)
        val dual = ui.handlesToggleClick
        view.ad(ui.label)
        view.ayrinti(ui.secondaryLabel.ifEmpty { null })
        view.contentDescription = ui.accessibilityUiState.contentDescription
        on = state.state == Tile.STATE_ACTIVE
        drawSymbol(state)
        view.kullanilir(ui.handlesMainClick)
        view.acik(state.state == Tile.STATE_ACTIVE)
        val named = ui.isToggleable && !large
        view.dinleyici { _, _ ->
            if (dual) tile.toggleClick() else open()
            if (named) models.sayName(tile.spec)
        }
        view.ayrintiAcinca(if (large && dual) Runnable { open() } else null)
        view.uzunBasinca(
            when {
                // a circle has no room for its list: a long press opens it
                dual && !large && ui.handlesMainClick -> Runnable { open() }
                ui.handlesSettingsClick -> Runnable { tile.settingsClick(view.expandable) }
                else -> null
            }
        )
    }

    private fun open() {
        if (QsDetailedView.isEnabled && details.onTileClicked(tile.spec)) return
        tile.mainClick(view.expandable)
    }

    private fun drawSymbol(state: QSTile.State) {
        val now = state.icon ?: runCatching { state.iconSupplier?.get() }.getOrNull()
        val own = symbolOf(spec, now)
        if (own != 0) {
            if (own != symbol) {
                view.sembol(own)
                symbol = own
                // a new drawing knows nothing of the search yet
                searching = false
                search()
            }
            icon = null
        } else if (now != null && now != icon) {
            symbol = 0
            icon = now
            // a copy: the stock drawing of the same tile keeps its own colour
            val d = now.getDrawable(context)
            view.simge(d?.constantState?.newDrawable(context.resources, context.theme) ?: d)
        }
    }

    private fun symbolOf(spec: String, icon: QSTile.Icon?): Int =
        // one tile for both ways into the internet: the symbol says which one is in use
        if (spec == "internet" && icon?.getDrawable(context) is SignalDrawable) ParcaSembol.ANTEN
        else ControlBoard.symbol(spec)
}

/** A cover for the player's card: square, [size] px, on the graphics card. Heavy: not on the main thread. */
internal fun coverOf(drawable: Drawable?, size: Int): Bitmap? {
    if (drawable == null || size <= 0) return null
    var from: Bitmap =
        (drawable as? BitmapDrawable)?.bitmap
            ?: run {
                val w = drawable.intrinsicWidth
                val h = drawable.intrinsicHeight
                if (w <= 0 || h <= 0) return null
                val d = drawable.constantState?.newDrawable()?.mutate() ?: return null
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    d.setBounds(0, 0, w, h)
                    d.draw(Canvas(it))
                }
            }
    if (from.isRecycled) return null
    if (from.config == Bitmap.Config.HARDWARE) from = from.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    val side = min(from.width, from.height)
    from = Bitmap.createBitmap(from, (from.width - side) / 2, (from.height - side) / 2, side, side)
    // by halves: one large step would leave out most of the picture's points
    while (from.width >= 2 * size) from = Bitmap.createScaledBitmap(from, from.width / 2, from.height / 2, true)
    if (from.width != size) from = Bitmap.createScaledBitmap(from, size, size, true)
    return from.copy(Bitmap.Config.HARDWARE, false) ?: from
}
