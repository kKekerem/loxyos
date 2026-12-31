/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import android.content.Context
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.android.systemui.privacy.PrivacyType
import com.android.systemui.res.R
import com.loxy.common.LoxyColors
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSembol

/**
 * 372: what the sign of the camera, the microphone or the location at the top of the screen opens: who uses it, or was
 * the last to. A tap on the line opens what the app may use; "Kapat" at its end closes the app that is using it now.
 */
class LoxyPrivacyPage(context: Context, dashboard: () -> Unit) : LoxyTilePage(context) {
    class Use(
        val type: PrivacyType,
        /** "Kamera" */
        val name: String,
        /** "WhatsApp tarafından kullanılıyor" */
        val usage: String,
        val now: Boolean,
        /** Whom "Kapat" closes: all of their lines say so. */
        val app: String,
        /** null = a call; there is nothing to open. */
        val open: (() -> Unit)?,
        val openSays: String,
        /** null = it cannot be closed from here. */
        val close: (() -> Unit)?,
        /** "WhatsApp kapatıldı" */
        val closed: String,
    )

    /** The lines stand under it; it takes no room itself. */
    private val top = View(context).also { addView(it, LayoutParams(0, 0)) }
    private val lines = Lines(top)
    private val gone = HashSet<String>()

    init {
        val more = button(context.getString(R.string.privacy_dialog_more_button), ParcaSembol.GECMIS)
        more.setOnClickListener { dashboard() }
        buttons(more)
    }

    fun show(uses: List<Use>) {
        lines.show(uses.withIndex().toList(), { (i, use) -> "$i ${use.app}" }) { (_, use), row ->
            val closed = use.now && use.app in gone
            row.say(
                LoxyLine(
                    use.name,
                    if (closed) use.closed else use.usage,
                    symbol = symbol(use.type),
                    color = color(use.type),
                    on = use.now && !closed,
                )
            )
            val close = use.close.takeIf { !closed }
            when {
                close != null -> row.ozel(closer { close(); gone += use.app; show(uses) })
                use.open != null && !closed -> row.ozel(null).aksesuar(ParcaSatir.Aksesuar.OK)
                else -> row.ozel(null).aksesuar(ParcaSatir.Aksesuar.YOK)
            }
            val open = use.open.takeIf { !closed }
            row.setOnClickListener(open?.let { { _: View -> it() } })
            row.isClickable = open != null
            if (open != null) ViewCompat.replaceAccessibilityAction(row, AccessibilityActionCompat.ACTION_CLICK, use.openSays, null)
        }
        ready()
    }

    private fun closer(tap: () -> Unit): ParcaDugme =
        ParcaDugme(context)
            .tur(ParcaDugme.Tur.IKINCIL)
            .boy(ParcaDugme.Boy.KUCUK)
            .yazi(context.getString(com.android.internal.R.string.close_button_text))
            .aciklama(context.getString(R.string.privacy_dialog_close_app_button))
            .camda(true)
            .also { it.setOnClickListener { tap() } }

    private companion object {
        fun symbol(type: PrivacyType) =
            when (type) {
                PrivacyType.TYPE_CAMERA -> ParcaSembol.KAMERA
                PrivacyType.TYPE_MICROPHONE -> ParcaSembol.MIKROFON
                PrivacyType.TYPE_LOCATION -> ParcaSembol.KONUM
                else -> ParcaSembol.YANSITMA
            }

        fun color(type: PrivacyType): IntArray =
            when (type) {
                PrivacyType.TYPE_CAMERA -> LoxyColors.GREEN
                PrivacyType.TYPE_MICROPHONE -> LoxyColors.ORANGE
                PrivacyType.TYPE_LOCATION -> LoxyColors.BLUE
                else -> LoxyColors.RED
            }
    }
}
