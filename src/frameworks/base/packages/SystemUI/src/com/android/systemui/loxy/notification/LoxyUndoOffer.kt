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
package com.android.systemui.loxy.notification

import android.view.Gravity
import android.view.WindowInsets
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import com.android.systemui.res.R
import com.loxy.common.LoxyHaptics
import com.loxy.common.LoxySpringValue
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaSembol
import com.loxy.parca.ParcaYay

/** 403.14: the glass capsule "Geri al" low on the screen, within reach of the thumb that swiped the card away. */
internal class LoxyUndoOffer(private val root: FrameLayout, private val taken: () -> Unit) {
    private val context = root.context
    private val d = context.resources.displayMetrics.density
    private val button =
        ParcaDugme(context).tur(ParcaDugme.Tur.IKINCIL).boy(ParcaDugme.Boy.ORTA).sembol(ParcaSembol.GERI_AL)
    private var leaving = false
    private val there =
        LoxySpringValue(0f, ParcaYay.uygun(context, ParcaYay.UYARI)) { v, _, settled ->
            place(v)
            if (settled && leaving) root.removeView(button)
        }

    init {
        button.setOnClickListener {
            if (leaving) return@setOnClickListener
            LoxyHaptics.toggle(it)
            taken()
        }
    }

    private fun place(v: Float) {
        button.translationY = (1f - v) * RISE * d
        val size = 0.86f + 0.14f * v
        button.scaleX = size
        button.scaleY = size
        button.alpha = (v * 1.5f).coerceIn(0f, 1f)
    }

    /** [locked]: over the two buttons and the line of text at the bottom of the lock screen. */
    fun show(count: Int, locked: Boolean) {
        val words =
            if (count == 1) context.getString(R.string.loxy_undo)
            else context.resources.getQuantityString(R.plurals.loxy_undo_many, count, count)
        button.yazi(words)
        if (button.parent == null) {
            val inset =
                root.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())?.bottom ?: 0
            val at =
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                )
            at.bottomMargin = inset + ((if (locked) OVER_LOCK else OVER_EDGE) * d).toInt()
            place(0f)
            root.addView(button, at)
            there.animateTo(1f)
        }
        root.announceForAccessibility(context.getString(R.string.loxy_undo_said))
    }

    /** How long the offer stays: longer for those who asked the phone for more time. */
    fun patience(ms: Int): Long =
        (context.getSystemService(AccessibilityManager::class.java)
                ?.getRecommendedTimeoutMillis(ms, AccessibilityManager.FLAG_CONTENT_CONTROLS) ?: ms)
            .toLong()

    fun leave() {
        if (leaving) return
        leaving = true
        button.isClickable = false
        there.setSpring(ParcaYay.uygun(context, ParcaYay.SATIR))
        there.animateTo(0f)
    }

    private companion object {
        const val RISE = 44f
        const val OVER_EDGE = 16f
        const val OVER_LOCK = 92f
    }
}
