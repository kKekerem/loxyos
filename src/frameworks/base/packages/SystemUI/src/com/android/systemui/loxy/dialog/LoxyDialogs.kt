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

package com.android.systemui.loxy.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.Log
import android.view.View
import android.view.WindowManager
import com.android.internal.graphics.ColorUtils
import com.android.systemui.loxy.LoxyMaterials
import com.android.systemui.loxy.LoxyPrefs
import com.android.systemui.loxy.LoxyTheme
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyEdge
import com.loxy.common.LoxyMaterial
import com.loxy.common.LoxySquircle

/**
 * Loxy Tasarım Dili for SystemUI dialogs (internet, bluetooth, ... every [SystemUIDialog]):
 * G2 squircle card with the `l` radius, LTD card colour with the [LoxyMaterial.DIALOG] material
 * (glass blurs what is behind the dialog when the device can). Switches are the system's own.
 * Everything is best effort: on any failure the stock AOSP look stays.
 */
object LoxyDialogs {
    private const val TAG = "LoxyDialogs"

    @JvmStatic
    fun style(dialog: Dialog) {
        val window = dialog.window ?: return
        try {
            LoxyPrefs.init(dialog.context)
            val context = window.context
            val target = findBackgroundView(window.decorView) ?: return
            val current = target.background
            val existing = findLoxyBackground(current)
            if (existing == null && drawsItself(context, current)) return
            val fill = dialogFill(context)
            if (existing != null) {
                existing.setColor(fill)
            } else if (current != null && current !is ColorDrawable) {
                val insets = current.opticalInsets
                val bg = LoxyDialogBackground(context, fill)
                target.background =
                    if (insets == Insets.NONE) bg
                    else InsetDrawable(bg, insets.left, insets.top, insets.right, insets.bottom)
            }
            // 215e-6e (16 Dec): the dialog card is the system glass of the "uyari" place (the drawn fill and
            // the old gradient rim stay off then; the system glass draws the edge strip)
            val glass = LoxyMaterials.systemGlass(target, DIALOG_GLASS_PLACE)
            findLoxyBackground(target.background)?.setSystemGlass(glass)
            // the glass blurs what is behind the card itself; only a card without it needs the window's blur
            if (!glass && LoxyMaterials.wantsBackdropBlur(LoxyMaterial.DIALOG)) {
                val attrs = window.attributes
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attrs.blurBehindRadius = LoxyMaterials.blurRadiusPx(LoxyMaterial.DIALOG, 0)
                window.attributes = attrs
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Unable to apply the Loxy dialog style", e)
        }
    }

    /**
     * 401: a window without a body of its own (the power menu, a sheet, "Video kaydedildi"): its pieces are the glass.
     * Made glass as a whole it would frost all of the screen under them, and their own glass would have nothing to show.
     */
    private fun drawsItself(context: Context, body: Drawable?): Boolean {
        if (body == null || body is ColorDrawable && Color.alpha(body.color) == 0) return true
        val a = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
        try {
            return a.hasValue(0) && Color.alpha(a.getColor(0, Color.BLACK)) == 0
        } finally {
            a.recycle()
        }
    }

    /** The Loxy UI glass place of SystemUI dialogs (com.android.internal.loxy.LoxyMaterial.PLACES). */
    private const val DIALOG_GLASS_PLACE = "uyari"

    private fun dialogFill(context: Context): Int =
        ColorUtils.setAlphaComponent(
            LoxyTheme.card(context),
            LoxyMaterials.fillAlpha(LoxyMaterial.DIALOG),
        )

    /** Same lookup as SystemUIDialog: the animator's background view, else the decor view. */
    private fun findBackgroundView(decor: View): View? {
        val tagged =
            decor.findViewByPredicate<View> { v: View ->
                v.getTag(com.android.systemui.animation.R.id.tag_dialog_background) != null
            }
        return tagged ?: decor
    }

    private fun findLoxyBackground(d: Drawable?): LoxyDialogBackground? =
        when (d) {
            is LoxyDialogBackground -> d
            is InsetDrawable -> d.drawable as? LoxyDialogBackground
            else -> null
        }
}

/**
 * Dialog card: a [GradientDrawable] (so the dialog launch animator still finds its colour and
 * corner radius) that paints a G2 squircle instead of a circular rounded rect.
 */
class LoxyDialogBackground(context: Context, fill: Int) : GradientDrawable() { // parca: açılış animasyonu köşeyi buradan okur; gövdeyi LoxyEdge çizer
    private companion object {
        /** Stüdyo's alert card (uyarı v2), dp; the framework's alerts have the same (LoxyAlert.corner). */
        const val CORNER = 34f
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    /** 352: the razor-thin lit line of every solid part. */
    private val unit = context.resources.displayMetrics.density
    private val line = Path()
    private val inner = RectF()

    init {
        shape = RECTANGLE
        setColor(fill)
        cornerRadius = LoxyDesign.dp(context, CORNER)
        LoxyEdge.follow(context)
    }

    /** 215e-6e: the view is the system glass; this drawable then only gives the shape (outline). */
    private var systemGlass = false

    fun setSystemGlass(on: Boolean) {
        if (on == systemGlass) return
        systemGlass = on
        invalidateSelf()
    }

    private fun rebuild() {
        path.reset()
        val b = bounds
        if (b.isEmpty) return
        rect.set(b)
        LoxySquircle.addRect(path, rect, corner(), LoxySquircle.N_CARD)
    }

    private fun corner(): Float {
        val radii = cornerRadii
        return if (radii != null && radii.isNotEmpty()) radii.max() else cornerRadius
    }

    override fun draw(canvas: Canvas) {
        rebuild()
        if (path.isEmpty || systemGlass) return
        val base = color?.defaultColor ?: Color.WHITE
        paint.color = base
        paint.alpha = Color.alpha(base) * alpha / 255
        canvas.drawPath(path, paint)
        val half = LoxyEdge.inset(unit)
        inner.set(rect)
        inner.inset(half, half)
        line.reset()
        LoxySquircle.addRect(line, inner, corner() - half, LoxySquircle.N_CARD)
        LoxyEdge.draw(canvas, line, rect, corner(), base, alpha / 255f, unit)
    }

    override fun getOutline(outline: Outline) {
        rebuild()
        if (path.isEmpty) {
            super.getOutline(outline)
            return
        }
        // A rounded rect, not the superellipse: see LoxySquircle.addClipRect.
        LoxySquircle.setOutline(outline, rect, corner(), LoxySquircle.CORNER_ALL)
    }
}
