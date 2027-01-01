/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.settings.widget

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Spinner
import android.widget.TextView
import com.android.settings.R
import com.android.settingslib.widget.SettingsSpinnerAdapter

class EnhancedSettingsSpinnerAdapter<T>
@JvmOverloads
constructor(
    context: Context?,
    items: Array<T>,
    private val showFocusRingIndicator: Boolean = false,
) : SettingsSpinnerAdapter<T>(context) {

    init {
        addAll(items.toList())
    }

    /** Loxy 417.4: the chosen value stands at the end of its row in the accent colour; the arrows are the row's. */
    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = super.getView(position, convertView, parent)
        (view as? TextView)?.apply {
            setTextAppearance(R.style.TextAppearance_LoxyWindow_Value)
            background = null
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            val density = resources.displayMetrics.density
            setPaddingRelative((8 * density).toInt(), 0, (24 * density).toInt(), 0)
        }
        return view
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        if (parent is Spinner) {
            setSelectedPosition(parent.selectedItemPosition)
        }
        val view = super.getDropDownView(position, convertView, parent)
        if (showFocusRingIndicator) {
            view?.setForeground(
                FocusIndicatorDrawable.Builder(context)
                    .withStateSet(intArrayOf(android.R.attr.state_selected))
                    .withCornerRadius(FOCUS_RING_CORNER_RADIUS)
                    .withVerticalPaddingAdjustment(FOCUS_RING_VERTICAL_PADDING_ADJUSTMENT)
                    .withHorizontalPaddingAdjustment(FOCUS_RING_HORIZONTAL_PADDING_ADJUSTMENT)
                    .build()
            )
        }
        return view
    }

    companion object {
        private const val FOCUS_RING_CORNER_RADIUS = 20
        private const val FOCUS_RING_VERTICAL_PADDING_ADJUSTMENT = -6
        private const val FOCUS_RING_HORIZONTAL_PADDING_ADJUSTMENT = -6

        @JvmStatic
        fun adjustDropDownOffset(spinner: Spinner) {
            spinner.viewTreeObserver.addOnGlobalLayoutListener(
                object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        spinner.dropDownVerticalOffset = spinner.height + 2
                        spinner.viewTreeObserver.removeOnGlobalLayoutListener(this)
                    }
                }
            )
        }
    }
}
