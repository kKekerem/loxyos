package com.android.systemui.loxy.media

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription.Companion.loadContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.asImageBitmap
import com.android.systemui.media.remedia.shared.model.MediaCardActionButtonLayout
import com.android.systemui.media.remedia.shared.model.MediaSessionState
import com.android.systemui.media.remedia.ui.viewmodel.MediaCardViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaNavigationViewModel
import com.android.systemui.media.remedia.ui.viewmodel.MediaSecondaryActionViewModel
import com.android.systemui.res.R
import com.loxy.parca.ParcaOynatici
import com.loxy.parca.ParcaOynatici.Tus
import com.loxy.parca.ParcaSembol

/**
 * Loxy 372: the inside of the media card of the shade and the lock screen is Stüdyo's player ([ParcaOynatici], as a card): one
 * drawing that follows the card's height, so that the short card grows into the tall one without anything being swapped.
 * The glass under it is the card's own; a tap or a long press beside the buttons goes on to the card.
 */
@Composable
fun LoxyMediaPlayer(card: MediaCardViewModel, expandable: Expandable, ink: Color, modifier: Modifier = Modifier) {
    val player = remember { Player() }
    AndroidView(
        factory = { player.make(it) },
        // what is read here is followed here: the position goes on without the card being composed again
        update = { player.show(card, expandable, ink) },
        modifier = modifier,
    )
}

/** The artwork alone, for a card that peeks in from the side. */
@Composable
fun LoxyMediaCover(art: Icon?, modifier: Modifier = Modifier) {
    val picture = remember(art) { (art as? Icon.Loaded)?.asImageBitmap() } ?: return
    Image(picture, null, modifier, contentScale = ContentScale.Crop)
}

private class Player {
    private lateinit var context: Context
    private lateinit var view: ParcaOynatici
    private var card: MediaCardViewModel? = null
    private var expandable: Expandable? = null

    /** What the buttons show now; they are made again only when that is something else. */
    private var signs: List<Any?>? = null
    private var art: Icon? = null
    private var position = -1L
    private var state: MediaSessionState? = null

    /** A seek may be refused (a touch in the pocket): then the bar goes back to where the music really is. */
    private val check = Runnable {
        position = -1L
        place()
    }

    fun make(context: Context): ParcaOynatici {
        this.context = context
        view = ParcaOynatici(context).bicim(ParcaOynatici.Bicim.KART).dinleyici(
            object : ParcaOynatici.Dinleyici {
                override fun kaydiriliyor(ms: Long) {
                    bar()?.let { it.onScrubChange?.invoke(it.part(ms)) }
                }

                override fun konumSecildi(ms: Long) {
                    val bar = bar() ?: return
                    bar.onScrubChange?.invoke(bar.part(ms))
                    bar.onScrubFinished?.invoke(Offset.Zero, true)
                    view.removeCallbacks(check)
                    view.postDelayed(check, SEEK_SEEN_MS)
                }

                override fun kaydirmaBirakildi() {
                    bar()?.onScrubFinished?.invoke(Offset.Zero, false)
                }
            }
        )
        return view
    }

    fun show(card: MediaCardViewModel, expandable: Expandable, ink: Color) {
        this.card = card
        this.expandable = expandable
        view.koyu(ink.luminance() > 0.5f).murekkep(ink.toArgb())
        view.parca(card.title, card.subtitle).isaretli(card.isExplicit)
        val art = card.background
        if (art != this.art || signs == null) {
            this.art = art
            view.kapak((art as? Icon.Loaded)?.drawable?.let { (it as? BitmapDrawable)?.bitmap ?: it.toBitmap() })
        }
        buttons(card)
        place()
    }

    private fun bar() = card?.navigation as? MediaNavigationViewModel.Showing

    private fun MediaNavigationViewModel.Showing.part(ms: Long) =
        if (durationMs > 0) (ms.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    private fun place() {
        val bar = bar()
        val now = card?.playPauseAction?.state
        view.sure(bar?.durationMs ?: 0L).kaydirilabilir(bar?.onScrubChange != null)
        if (bar != null && (bar.positionMs != position || now != state)) {
            position = bar.positionMs
            view.konum(position, SystemClock.elapsedRealtime(), if (now == MediaSessionState.Playing) 1f else 0f)
        }
        state = now
        view.caliyor(now != null && now != MediaSessionState.Paused)
    }

    // ---------------------------------------------------------------------------------------------------- the buttons

    /** What a button shows; what it does is asked of the card at the moment of the touch. */
    private data class Sign(val says: String, val icon: Icon?, val works: Boolean)

    private fun sign(action: MediaSecondaryActionViewModel?): Sign? =
        (action as? MediaSecondaryActionViewModel.Action)?.let {
            Sign(it.icon.contentDescription.loadContentDescription(context).orEmpty(), it.icon, it.onClick != null)
        }

    private fun MediaSecondaryActionViewModel?.run() {
        (this as? MediaSecondaryActionViewModel.Action)?.onClick?.invoke()
    }

    private fun buttons(card: MediaCardViewModel) {
        val playable = card.actionButtonLayout == MediaCardActionButtonLayout.WithPlayPause
        val left = if (playable) sign(card.navigation.left) else null
        val right = if (playable) sign(card.navigation.right) else null
        val play = card.playPauseAction?.takeIf { playable }?.let {
            Sign(it.icon?.contentDescription.loadContentDescription(context).orEmpty(), null, it.onClick != null)
        }
        val more = card.additionalActions.map { sign(it) }.take(MOST)
        val out = card.outputSwitcherChip
        val offer = card.deviceSuggestionChip
        val now = listOf(playable, left, right, play, more, out.icon, out.text?.toString(), offer?.text?.toString(), offer?.isConnecting)
        if (now == signs) return
        signs = now

        val middle = mutableListOf<Tus>()
        var first: Tus? = null
        var last: Tus? = null
        if (playable) {
            left?.let { middle += tus(it) { this.card?.navigation?.left.run() } }
            play?.let { s ->
                middle += Tus.oynat(s.says, Runnable { this.card?.playPauseAction?.onClick?.invoke() }.takeIf { s.works })
            }
            right?.let { middle += tus(it) { this.card?.navigation?.right.run() } }
            // what else the player offers (a heart, fifteen seconds back) stands at the ends of the row
            if (more.size > 1) first = extra(more, 0)
            last = extra(more, if (more.size > 1) 1 else 0)
            for (i in 2 until more.size) extra(more, i)?.let { middle += it }
        } else {
            more.indices.forEach { i -> extra(more, i)?.let { middle += it } }
        }
        val says = listOfNotNull(out.defaultDescription, out.text).joinToString(": ")
        val sign = (out.icon as? Icon.Loaded)?.drawable
        val open = Runnable { this.card?.outputSwitcherChipButton.run() }
        view.tuslar(middle, first, last, if (sign != null) Tus.simge(says, sign, open) else Tus.sembol(says, ParcaSembol.HOPARLOR_2, open))
        view.oneri(
            offer?.let { if (it.isConnecting) context.getString(R.string.quick_settings_connecting) else it.text?.toString() },
        ) {
            expandable?.let { from -> this.card?.deviceSuggestionChip?.onClick?.invoke(from) }
        }
    }

    private fun extra(all: List<Sign?>, i: Int): Tus? =
        all.getOrNull(i)?.let { tus(it) { card?.additionalActions?.getOrNull(i).run() } }

    /** Back and forward are the system's own words: they get the family's symbols; everything else is the player's own. */
    private fun tus(sign: Sign, act: () -> Unit): Tus {
        val run = Runnable { act() }.takeIf { sign.works }
        val symbol =
            when (sign.says) {
                context.getString(R.string.controls_media_button_prev) -> ParcaSembol.GERI_SAR
                context.getString(R.string.controls_media_button_next) -> ParcaSembol.ILERI
                else -> null
            }
        if (symbol != null) return Tus.sembol(sign.says, symbol, run)
        val picture =
            when (val icon = sign.icon) {
                is Icon.Loaded -> icon.drawable.constantState?.newDrawable(context.resources) ?: icon.drawable
                is Icon.Resource -> context.getDrawable(icon.resId)
                null -> null
            }
        return Tus.simge(sign.says, picture, run)
    }

    private companion object {
        const val MOST = 5
        const val SEEK_SEEN_MS = 1000L
    }
}
