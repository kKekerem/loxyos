/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.notification

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.AsyncTask
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import androidx.core.view.isVisible
import com.android.internal.loxy.LoxyQuiet
import com.android.systemui.loxy.qs.LoxyLine
import com.android.systemui.loxy.qs.LoxyLineSwitch
import com.android.systemui.loxy.qs.LoxyTilePage
import com.android.systemui.res.R
import com.loxy.common.LoxyColors
import com.loxy.parca.ParcaDugme
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSegment
import com.loxy.parca.ParcaSembol
import com.loxy.parca.ParcaYazi
import java.util.Date
import java.util.function.IntConsumer

/**
 * 403.15: what a long press on a notification opens, on the glass of its card: who sends it, how it comes (with a sound,
 * silently, a person first), an hour of quiet, and the way out. One page for the app's notifications, the chats and the
 * live ones; the classes that hold it ([com.android.systemui.statusbar.notification.row.NotificationInfo] …) know what
 * to do with the answers. There is nothing to confirm: what is chosen counts when the page closes, the quiet at once.
 */
class LoxyNotifPage(context: Context, attrs: AttributeSet?) : LoxyTilePage(context) {
    private val head = line()
    private val gear =
        ParcaDugme(context)
            .tur(ParcaDugme.Tur.DAIRE)
            .boy(ParcaDugme.Boy.KUCUK)
            .sembol(ParcaSembol.AYARLAR)
            .aciklama(context.getString(R.string.notification_more_settings))
            .camda(true)
    private val ways = ParcaSegment(context)
    private val says = note()
    private val quiet = line()
    private val quietSwitch = LoxyLineSwitch(quiet)
    private val off = line()
    private val done = button(context.getString(R.string.inline_done_button), -1)

    /** The last way is always the silent one. */
    private var count = 0
    private var can = false

    init {
        head.ozel(gear)
        addView(
            ways,
            indexOfChild(says),
            LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                // the part keeps room around its well for the piece that swells
                marginStart = dp(SIDE - WELL)
                marginEnd = dp(SIDE - WELL)
            },
        )
        ParcaYazi.uygula(says, ParcaYazi.Stil.DIPNOT)
        says.setPaddingRelative(dp(SIDE), 0, dp(SIDE), dp(6f))
        ways.isVisible = false
        quiet.isVisible = false
        off.isVisible = false
        buttons(done)
        ready()
    }

    /** [face]: the picture of a person instead of an app's icon. [settings]: null = there is no page for it. */
    fun head(icon: Drawable?, face: Boolean, name: CharSequence, more: CharSequence?, settings: OnClickListener?) {
        if (face) head.avatar(icon?.let(::round), name.toString()) else head.uygulamaSimgesi(icon)
        head.baslik(name.toString()).alt(more?.toString()?.takeIf { it.isNotBlank() && it != name.toString() })
        gear.setOnClickListener(settings)
        gear.isVisible = settings != null
    }

    /** How it may come: [names] and what each of them means; [now] is the present one. */
    fun ways(names: Array<String>, means: Array<String>, now: Int, chosen: IntConsumer) {
        count = names.size
        ways.setDinleyici(null)
        ways.setOgeler(*names)
        ways.secili = now
        ways.isVisible = true
        says.text = means[now]
        says.isVisible = true
        silent(now == count - 1)
        ways.setDinleyici { _, i, user ->
            if (user) {
                says.text = means[i]
                silent(i == count - 1)
                chosen.accept(i)
            }
        }
    }

    /** Why there is nothing to choose. */
    fun fixed(why: String) {
        ways.isVisible = false
        says.text = why
        says.isVisible = true
    }

    /** An hour without a sound for all notifications of [pkg]. */
    fun quiet(pkg: String, user: Int, possible: Boolean) {
        can = possible
        quiet.isVisible = possible
        if (!possible) return
        show(LoxyQuiet.until(context, pkg, user))
        quietSwitch.turned = { on ->
            val until = if (on) System.currentTimeMillis() + LoxyQuiet.HOUR_MS else 0L
            show(until)
            val app = context.applicationContext
            AsyncTask.SERIAL_EXECUTOR.execute { LoxyQuiet.set(app, pkg, user, until) }
        }
    }

    private fun show(until: Long) {
        val time = if (until > 0) DateFormat.getTimeFormat(context).format(Date(until)) else null
        quiet.say(
            LoxyLine(
                context.getString(R.string.loxy_quiet_hour),
                time?.let { context.getString(R.string.loxy_quiet_until, it) },
                symbol = ParcaSembol.ZIL_KAPALI,
                color = LoxyColors.INDIGO,
                on = until > 0,
                enabled = quiet.isEnabled,
            )
        )
        quietSwitch.on = until > 0
    }

    /** What makes no sound anyway needs no hour of quiet. */
    private fun silent(now: Boolean) {
        if (quietSwitch.enabled == !now) return
        quietSwitch.enabled = !now
        (quiet.tag as? LoxyLine)?.let { quiet.say(it.copy(enabled = !now)) }
    }

    /** The way out: [text] in red; null = not possible here. */
    fun off(text: String?, tap: OnClickListener?) {
        off.isVisible = text != null && tap != null
        if (text == null) return
        off.say(LoxyLine(text, symbol = ParcaSembol.KAPAT))
        off.yikici(true)
        off.setOnClickListener(tap)
    }

    fun done(tap: OnClickListener, delegate: View.AccessibilityDelegate?) {
        done.setOnClickListener(tap)
        done.accessibilityDelegate = delegate
    }

    /** A person's picture without the shape the launcher gives it: the line cuts it round itself. */
    private fun round(icon: Drawable): Bitmap {
        val px = dp(FACE)
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (icon is AdaptiveIconDrawable) {
            val more = Math.round(px * AdaptiveIconDrawable.getExtraInsetFraction())
            listOfNotNull(icon.background, icon.foreground).forEach {
                it.setBounds(-more, -more, px + more, px + more)
                it.draw(c)
            }
        } else {
            icon.setBounds(0, 0, px, px)
            icon.draw(c)
        }
        return out
    }

    private companion object {
        /** The side of a line of the page and the room [ParcaSegment] keeps, dp. */
        const val SIDE = 22f
        const val WELL = 15f
        const val FACE = 48f
    }
}
