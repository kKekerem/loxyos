/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.qs

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.compose.modifiers.skipToLookaheadSize
import com.loxy.common.LoxyDesign
import com.loxy.kit.RoundIcon
import com.loxy.kit.rememberInk
import com.loxy.parca.ParcaSembol

/**
 * A [LoxyTilePage] inside the panel. A page grows and shrinks by itself; Compose is told, so that the glass around it
 * follows on its spring. [settled] false: its first content is still on the way.
 */
@Composable
fun <P : LoxyTilePage> LoxyTilePageView(
    make: (Context) -> P,
    modifier: Modifier = Modifier,
    settled: Boolean = true,
    update: (P) -> Unit = {},
    gone: (P) -> Unit = {},
) {
    val pageHeight = remember { mutableIntStateOf(0) }
    val grown = remember {
        View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> pageHeight.intValue = view.height }
    }
    AndroidView(
        modifier =
            modifier
                .fillMaxWidth()
                .then(
                    if (settled) {
                        Modifier.skipToLookaheadSize().layout { measurable, constraints ->
                            // read here, a new height of the view measures it again
                            if (isLookingAhead) pageHeight.intValue
                            measurable.measure(constraints).run { layout(width, height) { place(IntOffset.Zero) } }
                        }
                    } else {
                        Modifier
                    }
                ),
        factory = { context -> make(context).also { it.addOnLayoutChangeListener(grown) } },
        update = update,
        onRelease = {
            it.removeOnLayoutChangeListener(grown)
            gone(it)
        },
    )
}

/** The head of a page: a round button at each side of its name. [closes]: the page is a window, not a part of the panel. */
@Composable
fun LoxyPageHead(
    title: String,
    closes: Boolean,
    backSays: String,
    settingsSays: String,
    onBack: () -> Unit,
    onSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val ink = rememberInk()
    Box(modifier.fillMaxWidth().padding(start = 16.dp, top = 20.dp, end = 16.dp, bottom = 10.dp)) {
        RoundIcon(ink, if (closes) ParcaSembol.KAPAT else ParcaSembol.GERI, backSays, onTap = onBack)
        Text(
            title,
            Modifier.align(Alignment.Center).padding(horizontal = 56.dp).semantics { heading() },
            color = ink.text,
            fontSize = LoxyDesign.TYPE_BAR_TITLE.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onSettings != null) {
            Box(Modifier.align(Alignment.CenterEnd)) {
                RoundIcon(ink, ParcaSembol.AYARLAR, settingsSays, onTap = onSettings)
            }
        }
    }
}
