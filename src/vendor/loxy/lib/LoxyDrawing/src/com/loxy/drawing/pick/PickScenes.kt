/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.drawing.pick

import com.loxy.common.LoxyKeys

/** Which settings are chosen on pictures, with what scene, and which settings belong to the chosen thing. */
object PickScenes {
    private class Entry(val scene: () -> PickScene, val related: List<String>, val names: Map<String, String>)

    private val all = HashMap<String, Entry>()

    private fun add(key: String, scene: () -> PickScene, related: List<String> = emptyList(), vararg names: Pair<String, String>) {
        all[key] = Entry(scene, related, mapOf(*names))
    }

    init {
        add(
            LoxyKeys.SB_BATTERY_STYLE, ::BatteryScene, listOf(LoxyKeys.SB_BATTERY_PERCENT, LoxyKeys.SB_BATTERY_SIZE),
            "icon" to "Android", "dots" to "Noktalar", "text" to "Yazı",
        )
        add(LoxyKeys.SB_CLOCK_POSITION, ::ClockPlaceScene, listOf("clock_seconds"))
    }

    fun has(key: String) = key in all

    fun of(key: String): PickScene? = all[key]?.scene?.invoke()

    fun related(key: String): List<String> = all[key]?.related ?: emptyList()

    /** A short name for a card; the list's own [name] when it is short enough already. */
    fun name(key: String, value: String, name: String): String = all[key]?.names?.get(value) ?: name
}
