/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.graphics.RectF
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxySquircle
import com.loxy.drawing.lock.LockPiece
import com.loxy.parca.ParcaSembol
import java.util.Locale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.loxy.common.LoxyColors

// Building blocks of the lock screen / AOD editor: Madde 24 springs, G2 squircle shapes
// (Madde 19) and the few controls the editor needs, all on the AMOLED black editor theme.

/** Madde 24 baseline spring (damping 0.85, stiffness 900): every move in the editor. */
internal fun <T> loxySpring(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 900f)

/** Press feedback (LoxySprings.PRESS). */
internal fun <T> loxyPressSpring(): SpringSpec<T> = spring(dampingRatio = 0.88f, stiffness = 2800f)

/** A Compose shape from [LoxySquircle]: superellipse corners, straight edges. */
internal class SquircleShape(
    private val radius: Dp,
    private val exponent: Float = LoxySquircle.N_CARD,
    private val corners: Int = LoxySquircle.CORNER_ALL,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val path = android.graphics.Path()
        val r = with(density) { radius.toPx() }
        LoxySquircle.addRect(path, RectF(0f, 0f, size.width, size.height), r, exponent, corners)
        return Outline.Generic(path.asComposePath())
    }
}

internal val PillShape: Shape = SquircleShape(999.dp, LoxySquircle.N_TILE)
internal val CardShape: Shape = SquircleShape(LoxyDesign.RADIUS_S.dp)
internal val SheetShape: Shape =
    SquircleShape(LoxyDesign.RADIUS_XL.dp, LoxySquircle.N_CARD, LoxySquircle.CORNER_TOP)

internal val TextDim = Color(0x99FFFFFF)
internal val TextSoft = Color(0xB3FFFFFF)
internal val ControlFill = Color(0x1FFFFFFF)
internal val SheetColor = Color(LoxyColors.VEIL_DARK)

/** AMOLED black with the user's accent (decisions 23 Oct); the editor is always dark. */
@Composable
internal fun LoxyEditorTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val accent = remember(context) { Color(LoxyDesign.accent(context)) }
    val scheme = remember(accent) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent,
            onSecondary = Color.White,
            secondaryContainer = Color(LoxyColors.RAISED_DARK),
            onSecondaryContainer = Color.White,
            background = Color.Black,
            onBackground = Color.White,
            surface = SheetColor,
            onSurface = Color.White,
            surfaceVariant = Color(LoxyColors.RAISED_DARK),
            onSurfaceVariant = TextSoft,
            outline = Color(0x52FFFFFF),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Spring swell while pressed, instead of a ripple. */
@Composable
internal fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        // Stüdyo's parts swell when pressed and spring back past their size ("biraz daha fazla genişlesin sonra geri
        // sönsün"): +8.5 % on the button press spring (k 700, ζ 0.56), the same as the system button
        targetValue = if (pressed) 1.085f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 700f),
        label = "press",
    )
    return scale
}

/** clickable() without the ripple (its fade is time based). */
@Composable
internal fun Modifier.tap(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClick: () -> Unit,
): Modifier = this.clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = null,
    enabled = enabled,
    role = role,
    onClick = onClick,
)

/** item 263 (17 Dec): LoxyPill is THE system button (LoxySystemButton), no longer a drawn Row. */
@Composable
internal fun LoxyPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    LoxySystemButton(text, modifier, icon = icon, primary = primary, enabled = enabled, onClick = onClick)
}

/** A round icon button: THE system button as a glass circle of [boxSize]; [description] is read by TalkBack. */
@Composable
internal fun LoxyRoundIcon(
    icon: Int,
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    boxSize: Dp = 44.dp,
    onClick: () -> Unit,
) {
    LoxySystemButton(
        "",
        modifier.size(boxSize),
        icon = icon,
        enabled = enabled,
        circle = true,
        description = description,
        onClick = onClick,
    )
}

/**
 * Two or three segments (§4 "Kilit ekranı | AOD"): THE system segmented control (LoxySegment — the approved Stüdyo
 * segment v7: glass well, a travelling glass piece that swells and stretches on springs) inside an AndroidView, so
 * Compose screens use the same control as the rest of the system (item 263). [segmentWidth] sizes each segment; the
 * view adds its own room around the well for the swell. The editor is dark: labels come from a dark theme.
 */
@Composable
internal fun LoxySegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    segmentWidth: Dp = 96.dp,
) {
    val latest by rememberUpdatedState(onSelect)
    AndroidView(
        factory = { ctx ->
            com.android.internal.loxy.LoxySegment(
                android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
            ).apply {
                setItems(*options.toTypedArray<CharSequence>())
                setSelectedIndex(selectedIndex, false)
                setOnSelectedListener { _, i -> latest(i) }
                tag = options
            }
        },
        update = { v ->
            if (v.tag != options) {
                v.setItems(*options.toTypedArray<CharSequence>())
                v.tag = options
            }
            if (v.selectedIndex != selectedIndex) v.setSelectedIndex(selectedIndex, true)
        },
        // segments + the well's 3 dp inset + 15 dp swell room on each side; 36 dp well + 9 dp room above and below
        modifier = modifier.width(segmentWidth * options.size + 36.dp).height(54.dp),
    )
}

/**
 * One choice out of a few, as a scrolling row of system buttons: the chosen one has the accent inside its glass.
 */
@Composable
internal fun <T> LoxyChips(
    options: List<Pair<String, T>>,
    selected: T?,
    onSelect: (T) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for ((label, value) in options) {
            LoxySystemButton(
                label,
                primary = value == selected,
                onClick = { onSelect(value) },
            )
        }
    }
}

/** A titled slider that snaps to [step]; [onDone] ends the drag (one undo step). */
@Composable
internal fun LoxySliderRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int = 1,
    valueText: String = value.toString(),
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = LoxyDesign.TYPE_ROW.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = TextSoft, fontSize = LoxyDesign.TYPE_ROW_SUMMARY.sp)
        }
        // THE system slider (LoxySeekBar, approved Stüdyo slider v3) on the step grid
        val steps = ((max - min) / step).coerceAtLeast(1)
        val latestChange by rememberUpdatedState(onChange)
        val latestDone by rememberUpdatedState(onDone)
        AndroidView(
            factory = { ctx ->
                android.widget.SeekBar( // parca: sistemin kaydırıcısı LoxySeekBar
                    android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
                ).apply {
                    this.min = 0
                    this.max = steps
                    progress = ((value.coerceIn(min, max) - min) / step)
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: android.widget.SeekBar, p: Int, fromUser: Boolean) {
                            if (fromUser) latestChange((min + p * step).coerceIn(min, max))
                        }
                        override fun onStartTrackingTouch(sb: android.widget.SeekBar) {}
                        override fun onStopTrackingTouch(sb: android.widget.SeekBar) = latestDone()
                    })
                }
            },
            update = { sb ->
                if (sb.max != steps) sb.max = steps
                val p = (value.coerceIn(min, max) - min) / step
                if (sb.progress != p) sb.progress = p
                sb.isEnabled = enabled
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun LoxySwitchRow(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .tap(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = LoxyDesign.TYPE_ROW.sp)
            if (summary != null) Text(summary, color = TextDim, fontSize = LoxyDesign.TYPE_ROW_SUMMARY.sp)
        }
        Spacer(Modifier.width(12.dp))
        // THE system switch (LoxySwitch, approved Stüdyo switch v3); the row takes the tap
        AndroidView(
            factory = { ctx ->
                android.widget.Switch(
                    android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
                ).apply {
                    isClickable = false
                    isFocusable = false
                    background = null
                    isChecked = checked
                }
            },
            update = { sw ->
                if (sw.isChecked != checked) sw.isChecked = checked
                sw.isEnabled = enabled
            },
        )
    }
}

@Composable
internal fun LoxySectionLabel(text: String) {
    Text(
        text,
        color = TextDim,
        fontSize = LoxyDesign.TYPE_ROW_SUMMARY.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** A sentence under a choice: what it does that cannot be seen. */
@Composable
internal fun LoxyNote(text: String) {
    Text(
        text,
        color = TextDim,
        fontSize = LoxyDesign.TYPE_ROW_SUMMARY.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
internal fun LoxySheetHeader(
    title: String,
    subtitle: String?,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = LoxyDesign.TYPE_ROW.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, color = TextDim, fontSize = LoxyDesign.TYPE_ROW_SUMMARY.sp)
        }
        actions()
        Spacer(Modifier.width(6.dp))
        LoxyRoundIcon(ParcaSembol.KAPAT, "Kapat", boxSize = 40.dp, onClick = onClose)
    }
}

// ---------------------------------------------------------------------- names and values

internal fun typeName(type: String): String = when (type) {
    LoxyCanvasLayout.CLOCK -> "Saat"
    LoxyCanvasLayout.DATE -> "Tarih"
    LoxyCanvasLayout.LED -> "Matris"
    LoxyCanvasLayout.PIECE -> "Parça"
    LoxyCanvasLayout.NOTIFICATIONS -> "Bildirim alanı"
    LoxyCanvasLayout.SHORTCUT -> "Kısayol"
    LoxyCanvasLayout.WIDGET -> "Widget"
    LoxyCanvasLayout.BATTERY -> "Pil ve şarj"
    LoxyCanvasLayout.MEDIA -> "Medya"
    LoxyCanvasLayout.WEATHER -> "Hava durumu"
    LoxyCanvasLayout.TEXT -> "Yazı"
    else -> type
}

/** What [e] is called: a small piece by what it says. */
internal fun elementName(e: LoxyCanvasLayout.Element): String =
    if (e.type == LoxyCanvasLayout.PIECE) LockPiece.name(e.props.optString(LoxyCanvasLayout.WHAT, LockPiece.BATTERY))
    else typeName(e.type)

internal fun typeIcon(type: String): Int = when (type) {
    LoxyCanvasLayout.CLOCK -> ParcaSembol.SAAT
    LoxyCanvasLayout.DATE -> ParcaSembol.TAKVIM
    LoxyCanvasLayout.LED -> ParcaSembol.MATRIS
    LoxyCanvasLayout.PIECE -> ParcaSembol.HEDEF
    LoxyCanvasLayout.NOTIFICATIONS -> ParcaSembol.ZIL
    LoxyCanvasLayout.SHORTCUT -> ParcaSembol.EL
    LoxyCanvasLayout.WIDGET -> ParcaSembol.YAPBOZ
    LoxyCanvasLayout.TEXT -> ParcaSembol.YAZI_TIPI
    LoxyCanvasLayout.BATTERY -> ParcaSembol.PIL
    else -> ParcaSembol.IZGARA
}

internal fun hex(color: Int): String =
    String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

/** The packed colour of "#RRGGBB"; white for anything else. */
internal fun parseHex(value: String): Int = try {
    android.graphics.Color.parseColor(value)
} catch (e: IllegalArgumentException) {
    android.graphics.Color.WHITE
}

/**
 * A colour in one row (Stüdyo's ParcaRenkSatiri): the phone's own choice when there is one ([automatic], stored as ""),
 * the system's colours, and the ring that opens the whole picker below. [value] is "" or "#RRGGBB".
 */
@Composable
internal fun LoxyColorRow(value: String, automatic: String? = null, onChange: (value: String, settled: Boolean) -> Unit) {
    val latest by rememberUpdatedState(onChange)
    val room = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.roundToPx() }
    AndroidView(
        factory = { ctx ->
            com.loxy.parca.ParcaRenkSatiri(ctx).koyu(true).pay(room).apply {
                if (automatic != null) {
                    roller(listOf(com.loxy.parca.ParcaRenkPaneli.Rol("", automatic, automatic, android.graphics.Color.WHITE)))
                }
                dinleyici { v, _, settled -> latest(v, settled) }
            }
        },
        update = { it.deger(value, if (value.isEmpty()) android.graphics.Color.WHITE else parseHex(value)) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * THE system button in Compose (item 263, user 16 Dec: "artık tüm her şey bizim butonlarımızla olacak"): LoxyButton —
 * a capsule of the system's liquid glass (a circle with [circle]), the accent inside the glass for [primary], the spring
 * press of Stüdyo's button — in an AndroidView. An [icon] of ParcaSembol (in the label colour) is a character of the
 * label, so it stays centred with the text. The editors are dark: the button takes its label colours from a dark theme.
 */
@Composable
internal fun LoxySystemButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    circle: Boolean = false,
    description: String? = null,
    onClick: () -> Unit,
) {
    val latest by rememberUpdatedState(onClick)
    val density = androidx.compose.ui.platform.LocalDensity.current
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            com.android.internal.loxy.LoxyButton(
                android.view.ContextThemeWrapper(ctx, android.R.style.Theme_DeviceDefault)
            ).apply {
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, LoxyDesign.TYPE_BUTTON_SMALL)
                setOnClickListener { latest() }
            }
        },
        update = { b ->
            b.setKind(
                if (primary) com.android.internal.loxy.LoxyButton.KIND_PRIMARY
                else com.android.internal.loxy.LoxyButton.KIND_GLASS
            )
            b.setCircle(circle)
            val glyph = icon?.let {
                val px = with(density) { (if (circle) 22.dp else 18.dp).roundToPx() }
                ParcaSembol.of(it).optik().apply {
                    setTint(b.currentTextColor)
                    setBounds(0, 0, px, px)
                }
            }
            if (glyph != null) {
                val label = android.text.SpannableStringBuilder("\uFFFC")
                label.setSpan(
                    android.text.style.ImageSpan(glyph, android.text.style.ImageSpan.ALIGN_CENTER),
                    0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                if (text.isNotEmpty()) label.append("\u2002").append(text)
                b.text = label
            } else {
                b.text = text
            }
            b.contentDescription = description ?: text.ifEmpty { null }
            b.isEnabled = enabled
        },
    )
}

/** A symbol of the system's own set ([ParcaSembol]) beside a text; [description] null = the text says it already. */
@Composable
internal fun LoxySymbol(id: Int, tint: Color = Color.White, modifier: Modifier = Modifier, description: String? = null) {
    val symbol = remember(id) { ParcaSembol.of(id).optik() }
    Spacer(
        modifier
            .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description })
            .drawBehind {
                symbol.setTint(tint.toArgb())
                symbol.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                drawIntoCanvas { symbol.draw(it.nativeCanvas) }
            }
    )
}
