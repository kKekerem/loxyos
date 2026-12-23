package com.cove.bridge.ui

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cove.bridge.R
import com.cove.bridge.near.NearOut
import com.cove.bridge.near.NearText
import com.loxy.common.LoxyDesign

/** The system's colours, from the shared tokens. What lies under them is the sheet's glass. */
internal class Ink(c: Context) {
    val text = Color(LoxyDesign.textPrimary(c))
    val soft = Color(LoxyDesign.textSecondary(c))
    val accent = Color(LoxyDesign.accent(c))
    val onAccent = if (accent.luminance() > 0.6f) Color.Black else Color.White
    val ground = Color(LoxyDesign.bg(c))
    val card = Color(LoxyDesign.card(c))
    val plate = text.copy(alpha = 0.09f)
}

@Composable
internal fun rememberInk(): Ink {
    val c = LocalContext.current
    val mode = c.resources.configuration.uiMode
    return remember(c, mode) { Ink(c) }
}

/** A phone or a computer: a circle with its ring, its name, and how it stands with it. */
@Composable
internal fun Device(ink: Ink, name: String, icon: ImageVector, out: NearOut?, dim: Boolean, onTap: () -> Unit) {
    val born = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { born.animateTo(1f, spring(0.6f, 420f)) }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.9f else 1f, spring(0.55f, 900f), label = "press")
    val light by animateFloatAsState(if (dim) 0.35f else 1f, spring(1f, 300f), label = "dim")
    Column(
        Modifier.width(92.dp).graphicsLayer { alpha = light * ((born.value - 0.4f) / 0.6f).coerceIn(0f, 1f) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(76.dp).graphicsLayer { scaleX = born.value * press; scaleY = scaleX }, Alignment.Center) {
            Ring(ink, out, Modifier.fillMaxSize())
            val step = out?.step
            Box(
                Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(if (step == NearOut.Step.DONE) ink.accent else ink.plate)
                    .clickable(touch, null, enabled = !dim, role = Role.Button, onClick = onTap),
                Alignment.Center
            ) {
                val sign = when (step) {
                    NearOut.Step.DONE -> Icons.Rounded.Check
                    NearOut.Step.FAILED -> Icons.Rounded.PriorityHigh
                    else -> icon
                }
                Swap(sign) { Icon(it, null, Modifier.size(30.dp), tint = if (step == NearOut.Step.DONE) ink.onAccent else ink.text) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, color = ink.text, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Swap(out?.step) { s ->
            val said = when (s) {
                NearOut.Step.CONNECTING -> R.string.near_step_connecting
                NearOut.Step.ASKING -> R.string.near_step_asking
                NearOut.Step.SENDING -> R.string.near_step_sending
                NearOut.Step.DONE -> R.string.near_step_done
                NearOut.Step.FAILED -> R.string.near_step_failed
                null -> null
            }
            Text(
                said?.let { stringResource(it) }.orEmpty(), color = if (s == NearOut.Step.DONE) ink.accent else ink.soft,
                fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center
            )
        }
    }
}

/** While the other one is waited for, a short piece of the ring steps round; then it fills with the files. */
@Composable
private fun Ring(ink: Ink, out: NearOut?, modifier: Modifier) {
    val waits = out?.step == NearOut.Step.CONNECTING || out?.step == NearOut.Step.ASKING || (out?.step == NearOut.Step.SENDING && out.total <= 0)
    val turn = remember { Animatable(0f) }
    LaunchedEffect(waits) {
        while (waits) turn.animateTo(turn.value + 120f, spring(0.72f, 70f, 0.5f))
        turn.animateTo(Math.round(turn.value / 360f) * 360f, spring(1f, 200f))
    }
    val there by animateFloatAsState(if (out == null || out.step == NearOut.Step.FAILED) 0f else 1f, spring(1f, 260f), label = "ring")
    val part by animateFloatAsState(if (waits) 0.16f else out?.part ?: 0f, spring(1f, 130f), label = "part")
    Canvas(modifier.alpha(there)) {
        val w = 3.dp.toPx()
        val box = Size(size.width - w, size.height - w)
        val at = Offset(w / 2, w / 2)
        drawArc(ink.text.copy(alpha = 0.12f), 0f, 360f, false, at, box, style = Stroke(w))
        drawArc(ink.accent, -90f + turn.value, 360f * part, false, at, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** One thing springs in where another goes. */
@Composable
internal fun <T> Swap(state: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        state, modifier,
        transitionSpec = {
            (scaleIn(spring(0.62f, 600f), 0.6f) + fadeIn(spring(1f, 700f))) togetherWith (scaleOut(spring(1f, 700f), 0.6f) + fadeOut(spring(1f, 900f)))
        },
        contentAlignment = Alignment.Center, label = "swap"
    ) { content(it) }
}

/** Nobody is near yet: this phone calls. */
@Composable
internal fun Calling(ink: Ink, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.Smartphone) {
    val waves = remember { List(2) { Animatable(0f) } }
    waves.forEachIndexed { i, w ->
        LaunchedEffect(w) {
            kotlinx.coroutines.delay(i * 900L)
            while (true) {
                w.snapTo(0f)
                w.animateTo(1f, spring(1f, 9f, 0.02f))
            }
        }
    }
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.size(150.dp)) {
            for (w in waves) {
                val r = 32.dp.toPx() + (size.minDimension / 2 - 32.dp.toPx()) * w.value
                drawCircle(ink.accent.copy(alpha = 0.5f * (1f - w.value)), r, style = Stroke(1.5.dp.toPx()))
            }
        }
        Box(Modifier.size(64.dp).background(ink.plate, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(30.dp), tint = ink.text)
        }
    }
}

/** The number that has to be the same on both screens. */
@Composable
internal fun Code(ink: Ink, code: String, modifier: Modifier = Modifier) {
    Text(
        NearText.code(code), modifier, color = ink.text,
        style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, fontFeatureSettings = "tnum", textAlign = TextAlign.Center)
    )
}

@Composable
internal fun Say(ink: Ink, title: String, more: String? = null, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = ink.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (more != null) {
            Spacer(Modifier.height(3.dp))
            Text(more, color = ink.soft, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun RememberRow(ink: Ink, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.near_remember), color = ink.text, fontSize = 15.sp)
            Text(stringResource(R.string.near_remember_more), color = ink.soft, fontSize = 12.sp, lineHeight = 16.sp)
        }
        LoxyCoveSwitch(on, onChange)
    }
}
