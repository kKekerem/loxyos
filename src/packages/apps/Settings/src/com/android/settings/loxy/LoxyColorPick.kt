/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.Context
import android.graphics.Color
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.android.settings.R
import com.loxy.drawing.pick.PickColors
import com.loxy.drawing.pick.PickScenes
import com.loxy.parca.ParcaRenkPaneli

/**
 * Items 287 and 341: the page of a colour. The thing it colours stays at the top ([stage]), the system's colour picker
 * ([ParcaRenkPaneli]) is below it; the colour is written through the row [role] it stands for.
 */
class LoxyColorPickPreference(context: Context, private val role: LoxyColorRolePreference) : Preference(context) {
    private var stage: LoxyPickView? = null
    private var panel: ParcaRenkPaneli? = null

    init {
        key = "loxy_pick"
        layoutResource = R.layout.loxy_color_pick
        isPersistent = false
        isSelectable = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val p = holder.findViewById(R.id.loxy_pick) as? ParcaRenkPaneli ?: return
        panel = p
        p.dinleyici { _, value, _, settled -> choose(value, settled) }
        p.roller(
            PickColors.roles(role.key, PickColors.automatic(context, role.key)) { role.colorOf(it) }.map {
                ParcaRenkPaneli.Rol(it.value, it.name, PickColors.name(it.value), it.color)
            },
        )
        show()
    }

    /** The picture for the top of the page, or none when nothing shows this colour. */
    fun stage(): LoxyPickView? {
        val scene = PickColors.sceneOf(role.key)
        if (!PickScenes.has(scene)) return null
        return LoxyPickView(context, scene).also {
            stage = it
            it.color(role.key, role.value, false)
        }
    }

    private fun choose(value: String, settled: Boolean) {
        // the lock screen's clock lives in a document that stores itself when the changes pause
        if (settled || LoxyLockClockPick.owns(role.key)) role.setValue(value)
        stage?.color(role.key, value, !settled)
    }

    private fun show() {
        val color = role.colorOf(role.value)
        panel?.deger(role.value, if (color == 0) PickColors.automatic(context, role.key) else color or Color.BLACK)
    }

    /** Another setting changed, or this one elsewhere: the picker and the picture follow. */
    fun refresh() {
        show()
        stage?.refresh()
        stage?.color(role.key, role.value, false)
    }
}
