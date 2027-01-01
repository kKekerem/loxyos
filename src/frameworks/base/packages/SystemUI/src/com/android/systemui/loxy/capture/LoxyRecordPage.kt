/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.capture

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import com.android.systemui.loxy.qs.LoxyLine
import com.android.systemui.loxy.qs.LoxyLineSwitch
import com.android.systemui.loxy.qs.LoxyTilePage
import com.android.systemui.loxy.qs.present
import com.android.systemui.res.R
import com.loxy.common.LoxyDesign
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSegment

/** Something that can be recorded. [why]: it cannot be chosen now, and this is said to who tries. */
data class LoxyRecordTarget(val name: String, val why: String? = null)

/** What [LoxyRecordPage] shows; a switch that is null has no place now. */
data class LoxyRecordChoices(
    /** Empty: it cannot be changed any more. */
    val targets: List<LoxyRecordTarget>,
    val chosen: Int,
    /** Only one app is recorded: the line that leads to the choice of it. */
    val oneApp: Boolean,
    val app: String?,
    val deviceSound: Boolean,
    val microphone: Boolean,
    /** Which sound is recorded can still be changed. */
    val soundOpen: Boolean,
    val camera: Boolean?,
    val touches: Boolean?,
    /** What will be seen in the recording. */
    val warning: String,
)

/** 372: what is recorded and with what, under the recorder's bar. */
class LoxyRecordPage(context: Context) : LoxyTilePage(context) {
    var choose: (Int) -> Unit = {}
    var chooseApp: () -> Unit = {}
    var deviceSound: (Boolean) -> Unit = {}
    var microphone: (Boolean) -> Unit = {}
    var camera: (Boolean) -> Unit = {}
    var touches: (Boolean) -> Unit = {}

    private var now: LoxyRecordChoices? = null
    private val bar = ParcaSegment(context)
    private val answer: Answer
    private val app: ParcaSatir
    private val deviceLine: Turn
    private val microphoneLine: Turn
    private val soundClosed = note()
    private val cameraLine: Turn
    private val touchesLine: Turn
    private val warning = note()

    init {
        setPadding(0, dp(10f), 0, dp(16f))
        bar.setKoyu(dark)
        // the part keeps room around itself for its moving glass
        val side = dp(LoxyDesign.ROW_SIDE - 15f)
        addView(
            bar,
            0,
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(4f)
                marginStart = side
                marginEnd = side
                bottomMargin = dp(6f)
            },
        )
        bar.setDinleyici { _, i, byUser -> if (byUser) wants(i) }
        answer = Answer(1)
        app = row().also { addView(it, 2, LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        app.setOnClickListener { chooseApp() }
        deviceLine = Turn(3, R.string.screenrecord_device_audio_label) { deviceSound(it) }
        microphoneLine = Turn(4, R.string.screenrecord_mic_label) { microphone(it) }
        // 5: why the sound cannot be changed
        cameraLine = Turn(6, R.string.loxy_record_camera) { camera(it) }
        touchesLine = Turn(7, R.string.loxy_record_touches) { touches(it) }
        soundClosed.setText(R.string.screen_record_record_audio_during_recording_warning)
        (warning.layoutParams as LayoutParams).topMargin = dp(6f)
    }

    fun show(choices: LoxyRecordChoices) {
        val old = now
        now = choices
        if (old?.targets != choices.targets && choices.targets.isNotEmpty()) {
            bar.setOgeler(*choices.targets.map { it.name }.toTypedArray())
        }
        bar.present(choices.targets.size > 1)
        bar.setSecili(choices.chosen)
        app.present(choices.oneApp)
        app.say(
            LoxyLine(
                context.getString(R.string.screen_record_single_app_hint),
                choices.app,
                on = true,
                end = ParcaSatir.Aksesuar.OK,
            )
        )
        deviceLine.show(choices.deviceSound, choices.soundOpen)
        microphoneLine.show(choices.microphone, choices.soundOpen)
        soundClosed.present(!choices.soundOpen)
        cameraLine.show(choices.camera)
        touchesLine.show(choices.touches)
        warning.text = choices.warning
        warning.present(true)
        ready()
    }

    private fun wants(i: Int) {
        val choices = now ?: return
        val why = choices.targets.getOrNull(i)?.why
        if (why == null) {
            choose(i)
        } else {
            bar.setSecili(choices.chosen)
            answer.say(why)
        }
    }

    /** One line with a switch. */
    private inner class Turn(at: Int, name: Int, turned: (Boolean) -> Unit) {
        private val name = context.getString(name)
        private val line = row().also { addView(it, at, LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        private val turn = LoxyLineSwitch(line).also { it.turned = turned }

        fun show(on: Boolean?, open: Boolean = true) {
            (line as View).present(on != null)
            if (on == null) return
            line.say(LoxyLine(name, enabled = open))
            turn.enabled = open
            turn.on = on
        }
    }
}
