/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.notification

import android.content.Context
import android.graphics.drawable.Drawable
import com.android.systemui.loxy.qs.LoxyLine
import com.android.systemui.loxy.qs.LoxyLineSwitch
import com.android.systemui.loxy.qs.LoxyTilePage
import com.android.systemui.res.R
import com.loxy.parca.ParcaDugme

/**
 * 372: which notifications of an app may come, from the notification itself: all of them, then kind by kind, the kind
 * of this notification first. Nothing is changed before "Uygula"; it wakes up as soon as there is something to change.
 */
class LoxyChannelsPage(
    context: Context,
    icon: Drawable?,
    allowed: Boolean,
    kinds: List<Kind>,
    all: (Boolean) -> Unit,
    apply: () -> Unit,
) : LoxyTilePage(context) {
    class Kind(val name: String, val more: String?, val on: Boolean, val turned: (Boolean) -> Unit)

    private val every = line()
    private val everySwitch = LoxyLineSwitch(every)
    private val lines =
        kinds.map { kind ->
            val line = line()
            val switch = LoxyLineSwitch(line)
            line.say(LoxyLine(kind.name, kind.more))
            switch.on = kind.on
            switch.turned = {
                switch.on = it
                kind.turned(it)
            }
            Triple(kind, line, switch)
        }
    private val done = button(context.getString(R.string.inline_ok_button), -1).tur(ParcaDugme.Tur.BIRINCIL)

    /** There is something to apply. */
    var changed: Boolean
        get() = done.isEnabled
        set(value) {
            done.isEnabled = value
        }

    init {
        every.uygulamaSimgesi(icon).baslik(context.getString(R.string.loxy_channels_all))
        everySwitch.on = allowed
        everySwitch.turned = {
            everySwitch.on = it
            open(it)
            all(it)
        }
        open(allowed)
        buttons(done)
        changed = false
        done.setOnClickListener { apply() }
        ready()
    }

    /** The kinds have no say while the app may send nothing. */
    private fun open(allowed: Boolean) =
        lines.forEach { (kind, line, switch) ->
            line.say(LoxyLine(kind.name, kind.more, enabled = allowed))
            switch.enabled = allowed
        }
}
