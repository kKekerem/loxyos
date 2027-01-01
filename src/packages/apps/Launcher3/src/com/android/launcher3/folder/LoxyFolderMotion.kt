/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.launcher3.folder

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.LinearInterpolator // parca: yalnız saat, hareket yayın
import com.android.launcher3.LauncherAnimUtils.HOTSEAT_SCALE_PROPERTY_FACTORY
import com.android.launcher3.LauncherAnimUtils.SCALE_INDEX_FOLDER_ANIM
import com.android.launcher3.LauncherAnimUtils.WORKSPACE_SCALE_PROPERTY_FACTORY
import com.android.launcher3.R
import com.android.launcher3.Utilities.isDarkTheme
import com.android.launcher3.folder.ClipRevealData.Factory.getClipRevealData
import com.android.launcher3.folder.FolderAnimationData.Factory.getAnimationData
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.getBubbleTextView
import com.android.launcher3.folder.FolderAnimationSpringBuilderManager.Companion.resetLauncherScale
import com.android.launcher3.folder.IconAnimationData.Factory.getIconAnimationDataList
import com.android.launcher3.graphics.ShapeDelegate
import com.android.launcher3.loxy.LoxyLauncherSettings
import com.android.launcher3.util.Themes
import com.loxy.common.LoxyKeys
import com.loxy.common.LoxyMaterial
import com.loxy.drawing.Springs.clamp
import com.loxy.drawing.Springs.lerp
import com.loxy.drawing.Springs.smooth
import com.loxy.drawing.window.Curve
import com.loxy.drawing.window.WindowTuning
import kotlin.math.abs

/**
 * Item 317.19: a folder grows out of its icon and goes back into it on one spring. Its window, the icons in it, the names
 * and the home screen behind are all read from the same value ([at]), so nothing can drift apart. Turned around half way
 * it goes on from where it is, as fast as it was (before, the closing began from the open folder: a jump).
 */
class LoxyFolderMotion(private val folder: Folder, private val launcherDelegate: LauncherDelegate) : FolderAnimationCreator {
    /** 0 = in its icon, 1 = open; a little more while it swings. */
    private var at = 0f
    private var speed = 0f

    /** The last motion was stopped on its way; the next one goes on from [at]. */
    private var cut = false

    private lateinit var data: FolderAnimationData
    private var icons: List<IconAnimationData> = emptyList()
    private val from = RectF()
    private val to = RectF()
    private val window = RectF()
    private var fromRadius = 0f
    private var toRadius = 0f
    private var closedColour = 0

    /** The folder icon is the same glass as the open folder: no colour has to come or go. */
    private var glass = false
    private var openColour = 0
    private var behind = 1f
    private var shade = 0f
    private val mix = ArgbEvaluator()

    override fun createAnimatorSet(isOpening: Boolean): AnimatorSet {
        val tuning = tuning()
        val goal = if (isOpening) 1f else 0f
        val start = if (cut) at else 1f - goal
        val push = if (cut) speed else 0f
        cut = false
        measure(isOpening, tuning)
        place(start)

        val curve = tuning.size.times(if (isOpening) 1.1f else 1.2f, tuning.size.damping - (if (isOpening) LIVELY_OPEN else LIVELY_CLOSE))
        val length = rest(curve, start, goal, push)
        // only the clock: the motion itself is the spring's, whatever moment the frame comes at
        val clock = ValueAnimator.ofFloat(0f, length) // parca: yalnız saat, hareket yayın
        clock.interpolator = LinearInterpolator() // parca: yalnız saat, hareket yayın
        clock.duration = (length * 1000f).toLong()
        clock.addUpdateListener {
            val t = it.animatedValue as Float
            speed = (curve.from(t + DT, start, goal, push) - curve.from(t, start, goal, push)) / DT
            place(curve.from(t, start, goal, push))
        }
        return AnimatorSet().apply {
            play(clock)
            addListener(FolderOpenCloseAnimationListener(folder, isOpening))
            launcherDelegate.launcher?.let { addListener(FolderScrimAnimationListener(it.scrimView, isOpening)) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    folder.translationZ = -folder.elevation
                }

                override fun onAnimationCancel(animation: Animator) {
                    cut = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cut) {
                        at = goal
                        speed = 0f
                    }
                    settle()
                }
            })
        }
    }

    /** The folder is gone: the next opening starts in the icon. */
    fun forget() {
        cut = false
        at = 0f
        speed = 0f
    }

    private fun tuning() = folder.context.contentResolver.let { cr ->
        try {
            WindowTuning { LoxyKeys.getString(cr, it, null) }
        } catch (e: RuntimeException) {
            WindowTuning { null }
        }
    }

    private fun measure(isOpening: Boolean, tuning: WindowTuning) {
        // the icon's place is measured with the home screen at its own size
        resetLauncherScale(launcherDelegate)
        folder.folderIcon.previewItemManager.recomputePreviewDrawingParams()
        data = folder.getAnimationData(isOpening)
        val shape = com.android.launcher3.graphics.ThemeManager.INSTANCE.get(folder.context).folderShape
        val reveal = folder.getClipRevealData(shape, data)
        icons = folder.getIconAnimationDataList(data)
        from.set(reveal.backgroundStartRect)
        to.set(reveal.backgroundEndRect)
        fromRadius = from.width() / 2f * ((shape as? ShapeDelegate.RoundedSquare)?.radiusRatio ?: ROUND)
        toRadius = reveal.finalRadius

        val context = folder.context
        closedColour = Themes.getAttrColor(context, R.attr.folderPreviewColor)
        glass = folder.folderIcon.folderBackground.isLoxyOnGlass
        openColour = LoxyLauncherSettings.get(context)
            .applyMaterialAlpha(LoxyMaterial.FOLDER, Themes.getAttrColor(context, R.attr.folderBackgroundColor))
        (folder.background as GradientDrawable).mutate()
        behind = 1f - (1f - tuning.home) * BEHIND
        shade = if (isDarkTheme(context)) 0.32f else 0.2f
        launcherDelegate.launcher?.scrimView?.setBackgroundColor(Color.BLACK)
        for (v in arrayOf<View>(folder, folder.content, folder.mFooter)) {
            v.pivotX = 0f
            v.pivotY = 0f
        }
    }

    private fun place(p: Float) {
        at = p
        val a = clamp(p)
        val left = 1f - p
        folder.translationX = data.xDistance * left
        folder.translationY = data.yDistance * left
        val scale = lerp(data.initialFolderScale, 1f, p)
        folder.content.scaleX = scale
        folder.content.scaleY = scale
        folder.mFooter.scaleX = scale
        folder.mFooter.scaleY = scale
        // the footer stays at the lower edge of the content
        folder.mFooter.translationY = -data.contentHeightDifference * left
        val words = smooth(0.5f, 0.95f, p)
        folder.mFooter.alpha = words
        folder.folderName.alpha = words

        window.set(lerp(from.left, to.left, p), lerp(from.top, to.top, p), lerp(from.right, to.right, p), lerp(from.bottom, to.bottom, p))
        folder.setLoxyShape(window, lerp(fromRadius, toRadius, a), mix.evaluate(a, closedColour, openColour) as Int,
            closedColour, if (glass) 0f else 1f - smooth(0f, 0.4f, p))

        for (i in icons.indices) {
            val d = icons[i]
            // those further back follow a little later
            val q = if (p <= 0f || p >= 1f) p else p - LAG * i.coerceAtMost(12) * p * (1f - p)
            d.icon.translationX = d.xDistance * (1f - q)
            d.icon.translationY = d.yDistance * (1f - q)
            val size = lerp(d.initialIconScale, 1f, q)
            d.icon.scaleX = size
            d.icon.scaleY = size
            if (!d.itemsInPreview.contains(d.icon)) d.icon.alpha = smooth(0.35f, 0.85f, q)
            getBubbleTextView(d.icon).getFloatingViewTextAlpha().value = smooth(0.6f, 1f, q)
        }

        val launcher = launcherDelegate.launcher ?: return
        val home = lerp(1f, behind, a)
        WORKSPACE_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_FOLDER_ANIM).set(launcher.workspace, home)
        HOTSEAT_SCALE_PROPERTY_FACTORY.get(SCALE_INDEX_FOLDER_ANIM).set(launcher.hotseat, home)
        launcher.scrimView.alpha = shade * a
    }

    /** What the folder's own drawing goes on with: nothing scaled, moved or half seen. */
    private fun settle() {
        folder.setLoxyShape(null, 0f, openColour, 0, 0f)
        // flat, like every glass: no shadow under the open folder
        folder.translationZ = -folder.elevation
        folder.mFooter.translationY = 0f
        folder.mFooter.alpha = 1f
        for (d in icons) {
            d.icon.translationX = 0f
            d.icon.translationY = 0f
            d.icon.scaleX = 1f
            d.icon.scaleY = 1f
            if (!d.itemsInPreview.contains(d.icon)) d.icon.alpha = 1f
            getBubbleTextView(d.icon).getFloatingViewTextAlpha().value = 1f
        }
        icons = emptyList()
    }

    /** Seconds until it is still, the push it began with included. */
    private fun rest(c: Curve, a: Float, b: Float, v: Float): Float {
        var last = 0.1f
        var t = 0f
        while (t < 1.2f) {
            if (abs(c.from(t, a, b, v) - b) > STILL) last = t
            t += 0.008f
        }
        return last + 0.008f
    }

    private companion object {
        const val DT = 0.004f
        const val STILL = 0.0025f

        /** How much livelier than an app window a folder is. */
        const val LIVELY_OPEN = 0.17f
        const val LIVELY_CLOSE = 0.10f

        /** The home screen goes back this much of what it does behind an app. */
        const val BEHIND = 0.6f
        const val LAG = 0.02f

        /** Roundness of a folder icon whose shape is not a rounded square. */
        const val ROUND = 0.9f
    }
}
