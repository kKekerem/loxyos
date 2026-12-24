/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy

import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.loxy.drawing.panel.PanelPlan
import kotlin.math.abs

/**
 * The panel that is being pulled down (item 317.5): its style, the corner it comes from and how far it is. The parts
 * ([loxyPanelPart]) ask it while they are drawn, so a frame of the opening measures and composes nothing.
 */
class LoxyPanelMotion(val style: String, val side: Int, private val at: () -> Float) {
    /** The panel's lower edge runs with the finger; else its ground comes as a whole. */
    val follows = PanelPlan.follows(style)

    internal var width by mutableFloatStateOf(0f)
    internal var height by mutableFloatStateOf(0f)
    /** Top of the list, in the window. */
    internal var hang by mutableFloatStateOf(0f)

    fun progress(): Float = at()
}

/** Null outside a panel that opens in one of the Loxy ways. */
val LocalLoxyPanelMotion = staticCompositionLocalOf<LoxyPanelMotion?> { null }

/** On the list that holds the parts, outside its scrolling. */
fun Modifier.loxyPanelList(motion: LoxyPanelMotion?): Modifier =
    if (motion == null) this
    else
        onPlaced {
            val p = it.positionInRoot()
            motion.hang = p.y
            motion.width = it.size.width + 2f * p.x
        }

/** On the same list inside its scrolling: the whole height of what it holds. */
fun Modifier.loxyPanelContent(motion: LoxyPanelMotion?): Modifier =
    if (motion == null) this else onSizeChanged { motion.height = it.height.toFloat() }

/** The panel's ground where it comes as a whole (see [LoxyPanelMotion.follows]). */
fun Modifier.loxyPanelGround(motion: LoxyPanelMotion, color: Color, radius: Dp, floating: Boolean): Modifier =
    drawBehind {
        val a = PanelPlan.ground(motion.style, motion.progress())
        if (a > 0f && color.alpha > 0f) {
            val r = radius.toPx()
            // a panel that hangs from the edge is round at the bottom only: the other corners lie outside the screen
            val top = if (floating) 0f else -2f * r
            drawRoundRect(color.copy(alpha = color.alpha * a), Offset(0f, top), Size(size.width, size.height - top), CornerRadius(r)) // parca: panelin zemini, parça değil
        }
    }

/** A part of the panel: placed by [PanelPlan] while the panel moves. [alone]: it hangs by itself, not from the list. */
fun Modifier.loxyPanelPart(alone: Boolean = false): Modifier = this then PartElement(alone)

/** On the glass of a part: a glass layer lies outside Compose and has to be told how strong its part is. */
fun Modifier.loxyGlassOfPart(strength: () -> Float = Whole, view: () -> View?): Modifier =
    this then GlassElement(strength, view)

/**
 * On what lies under something that comes over it (the lock screen under a panel, item 360): [presence] of it is there,
 * 1 = all .. 0 = none. Read frame by frame, without composing or measuring; the glass in it follows ([loxyGlassOfPart]).
 */
fun Modifier.loxyVeil(presence: () -> Float): Modifier = this then VeilElement(presence)

private val Whole: () -> Float = { 1f }

private object Part

private object Veil

private data class VeilElement(val presence: () -> Float) : ModifierNodeElement<VeilNode>() {
    override fun create() = VeilNode(presence)

    override fun update(node: VeilNode) {
        node.presence = presence
    }
}

private class VeilNode(var presence: () -> Float) : Modifier.Node(), LayoutModifierNode, TraversableNode {
    override val traverseKey: Any = Veil

    private val layer: GraphicsLayerScope.() -> Unit = {
        alpha = presence()
        // each drawing fades by itself: a layer of the whole screen would cost a second screen every frame
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0, layerBlock = layer) }
    }
}

private data class PartElement(val alone: Boolean) : ModifierNodeElement<PartNode>() {
    override fun create() = PartNode(alone)

    override fun update(node: PartNode) {
        node.alone = alone
    }
}

private class PartNode(var alone: Boolean) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode, TraversableNode {
    override val traverseKey: Any = Part

    private val pose = PanelPlan.Pose()
    private var motion: LoxyPanelMotion? = null
    private var x = 0f
    private var y = 0f
    private var w = 0f
    private var h = 0f

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        val m = currentValueOf(LocalLoxyPanelMotion)
        return layout(placeable.width, placeable.height) {
            motion = m
            if (m == null) {
                placeable.place(0, 0)
            } else {
                coordinates?.let {
                    val p = it.positionInRoot()
                    x = p.x
                    y = p.y
                }
                w = placeable.width.toFloat()
                h = placeable.height.toFloat()
                placeable.placeWithLayer(0, 0) { place(m) }
            }
        }
    }

    private fun GraphicsLayerScope.place(m: LoxyPanelMotion) {
        val q = poseAt(m) ?: return
        translationX = q.x
        translationY = q.y
        scaleX = q.scale
        scaleY = q.scale
        alpha = q.alpha
        // the parts are flat: no layer of its own for the fade
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }

    private fun poseAt(m: LoxyPanelMotion): PanelPlan.Pose? {
        val p = m.progress()
        if (p == 1f) return null
        PanelPlan.pose(pose, m.style, p, x, y, w, h, m.width, m.hang + m.height, if (alone) y else m.hang, m.side)
        return pose
    }

    /** Read while the glass is drawn, so the glass follows every frame. */
    fun strength(): Float = motion?.let { poseAt(it)?.alpha } ?: 1f
}

private data class GlassElement(val strength: () -> Float, val view: () -> View?) :
    ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(strength, view)

    override fun update(node: GlassNode) {
        node.strength = strength
        node.view = view
    }
}

private class GlassNode(var strength: () -> Float, var view: () -> View?) : Modifier.Node(), DrawModifierNode {
    private var part: PartNode? = null
    private var veil: VeilNode? = null

    override fun onAttach() {
        part = findNearestAncestor(Part) as? PartNode
        veil = findNearestAncestor(Veil) as? VeilNode
    }

    override fun onDetach() {
        part = null
        veil = null
    }

    override fun ContentDrawScope.draw() {
        val a = (part?.strength() ?: 1f) * (veil?.presence?.invoke() ?: 1f) * strength()
        val v = view()
        if (v != null && v.alpha != a && (a == 1f || a == 0f || abs(v.alpha - a) > 0.004f)) v.alpha = a
        drawContent()
    }
}
