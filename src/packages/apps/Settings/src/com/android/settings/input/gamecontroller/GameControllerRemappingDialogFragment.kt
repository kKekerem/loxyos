/*
 * Copyright 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.settings.input.gamecontroller

import android.app.Dialog
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import com.android.settings.R
import com.android.settings.input.gamecontroller.GameControllerUtils.preferenceKeyToAxesMap
import com.android.settings.input.gamecontroller.GameControllerUtils.preferenceKeyToButtonMap
import com.android.settings.input.gamecontroller.GameControllerUtils.preferenceKeyToIconMap
import com.android.settings.input.gamecontroller.GameControllerUtils.preferenceKeyToNameMap
import com.android.settingslib.Utils.getColorAttrDefaultColor

/** Fragment that displays game controller remapping list of preferences. */
class GameControllerRemappingDialogFragment(val viewModel: GameControllerViewModel) :
    DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val fromPreferenceKey = requireArguments().getString(ARGS_FROM_PREFERENCE_KEY)!!
        val toPreferenceKey = requireArguments().getString(ARGS_TO_PREFERENCE_KEY)!!

        // Determine if we are remapping a button or an axis and filter the choices accordingly.
        val isButtonRemapping = preferenceKeyToButtonMap.containsKey(fromPreferenceKey)
        val validKeys =
            if (isButtonRemapping) {
                preferenceKeyToNameMap.filterKeys { preferenceKeyToButtonMap.containsKey(it) }
                preferenceKeyToNameMap.keys.filter { preferenceKeyToButtonMap.containsKey(it) }
            } else {
                preferenceKeyToNameMap.filterKeys { preferenceKeyToAxesMap.containsKey(it) }
                preferenceKeyToNameMap.keys.filter { preferenceKeyToAxesMap.containsKey(it) }
            }
        val color = getColorAttrDefaultColor(context, android.R.attr.colorControlNormal)
        val choices =
            validKeys.associateWith { key ->
                val glyph =
                    preferenceKeyToButtonMap[key]?.let {
                        viewModel.glyphMap?.getDrawableForKeycode(context, it)
                    }
                glyph?.setTint(color)
                val displayName =
                    preferenceKeyToButtonMap[key]?.let {
                        viewModel.glyphMap?.getDisplayNameForKeycode(it)
                    }
                GameControllerRemappingAdapter.Choice(
                    displayName ?: context.getString(preferenceKeyToNameMap.getValue(key)),
                    glyph ?: context.getDrawable(preferenceKeyToIconMap.getValue(key))!!,
                )
            }

        // the alert's own list: the same rows, tick and height as every other window that asks to choose
        val keys = choices.keys.toList()
        val glyphSize = (24 * context.resources.displayMetrics.density).toInt()
        val rows =
            object :
                ArrayAdapter<String>(
                    context,
                    android.R.layout.select_dialog_singlechoice,
                    android.R.id.text1,
                    keys.map { choices.getValue(it).name },
                ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val row = super.getView(position, convertView, parent)
                    val glyph = choices.getValue(keys[position]).icon
                    glyph.setBounds(0, 0, glyphSize, glyphSize)
                    (row as? TextView)?.setCompoundDrawablesRelative(glyph, null, null, null)
                    return row
                }
            }
        return AlertDialog.Builder(context)
            .setTitle(
                context.getString(
                    R.string.loxy_dlg_pad,
                    context.getString(preferenceKeyToNameMap.getValue(fromPreferenceKey)),
                )
            )
            .setSingleChoiceItems(rows, keys.indexOf(toPreferenceKey)) { _, which ->
                // the choice counts at once: send it and close
                setFragmentResult(
                    REQUEST_REMAPPING,
                    bundleOf(
                        ARGS_FROM_PREFERENCE_KEY to fromPreferenceKey,
                        ARGS_TO_PREFERENCE_KEY to keys[which],
                    ),
                )
                dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
    }

    companion object {
        const val REQUEST_REMAPPING = "request_remapping"
        const val ARGS_FROM_PREFERENCE_KEY = "from_preference_key"
        const val ARGS_TO_PREFERENCE_KEY = "to_preference_key"
    }
}
