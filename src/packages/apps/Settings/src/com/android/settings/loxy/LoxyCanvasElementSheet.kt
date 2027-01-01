/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loxy.common.LoxyCanvasLayout
import com.loxy.common.LoxyCanvasRenderer
import com.loxy.common.LoxyClockFace
import com.loxy.common.LoxyDesign
import com.loxy.common.LoxyNumerals
import com.loxy.drawing.lock.LockParts
import com.loxy.drawing.lock.LockPiece
import com.loxy.drawing.matrix.DotFaces
import com.loxy.parca.ParcaSembol
import com.loxy.common.LoxyLedFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Settings sheet of the selected element (§7): the type's own rows, then the rows every
// element has (fine offset, alignment, opacity). Every change is stored at once.

private val TIME_ZONES = listOf(
    "Yerel" to "",
    "İstanbul" to "Europe/Istanbul",
    "Londra" to "Europe/London",
    "Berlin" to "Europe/Berlin",
    "Dubai" to "Asia/Dubai",
    "Tokyo" to "Asia/Tokyo",
    "New York" to "America/New_York",
    "Los Angeles" to "America/Los_Angeles",
)

private val DATE_FORMATS = listOf("d MMMM EEEE", "EEEE, d MMMM", "EEE d", "dd.MM.yyyy")

internal val NOTIF_MODES = listOf(
    "Liste" to "list",
    "Yığın" to "stack",
    "Yalnız sayı" to "count",
    "Yalnız simgeler" to "icons",
)

private val LED_SHAPES = listOf("Yuvarlak" to "round", "Yumuşak köşeli" to "squircle")

private val ALIGNMENTS = listOf("Başa" to "start", "Ortaya" to "center", "Sona" to "end")

/** props.hour24: absent = the system setting. */
private val HOUR_MODES = listOf("Sistem" to "", "24 saat" to "24", "12 saat" to "12")

private val LED_SCALES = listOf(
    "LED sayısı sabit" to LoxyCanvasRenderer.SCALE_LED_GROWS,
    "LED boyutu sabit" to LoxyCanvasRenderer.SCALE_COUNT_GROWS,
)

private val LED_LOOPS = listOf("Döngü" to "loop", "Bir kez" to LoxyCanvasRenderer.LOOP_ONCE)

private val LED_BLOOMS = listOf("Kapalı" to "off", "Hafif" to "soft")

private const val FROM_WALLPAPER = "wallpaper"

private val WIDGET_BACKGROUNDS = listOf("Cam" to "glass", "Yok" to "none")

private val PIECE_GROUNDS = listOf("Cam" to LockParts.GLASS, "Yok" to LockParts.NONE)

private val MATRIX_FACES = listOf(
    "Kapsül" to LoxyCanvasLayout.CAPSULE, "Yuvarlak" to LoxyCanvasLayout.ROUND, "Kendi çizimim" to LoxyCanvasLayout.OWN,
)

private val MATRIX_GROUNDS = listOf("Koyu" to LockParts.DARK, "Cam" to LockParts.GLASS, "Yok" to LockParts.NONE)

private val EVENT_WHEN = mapOf(
    DotFaces.CHARGE to "Şarj takılınca yüzde",
    DotFaces.NOTICE to "Yeni bildirim gelince kaç tane beklediği",
    DotFaces.MUSIC to "Yeni şarkı başlayınca süresi",
    DotFaces.WEATHER to "Ekran kapanınca bir kez. Yaklaşık konumla open-meteo.com'dan okunur",
)

@Composable
internal fun LoxyElementSheet(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    maxHeight: Dp,
    onDraw: (String) -> Unit,
    onCrop: (String) -> Unit,
    onPickWidget: (String) -> Unit,
    onClose: () -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val subtitle = "Sütun ${e.col + 1}, satır ${e.row + 1} · ${e.w} × ${e.h} kare"
    Column(Modifier.fillMaxWidth()) {
        LoxySheetHeader(elementName(e), subtitle, onClose)
        key(e.id) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                when (e.type) {
                    LoxyCanvasLayout.CLOCK -> ClockRows(model, e)
                    LoxyCanvasLayout.DATE -> DateRows(model, e)
                    LoxyCanvasLayout.LED -> MatrixRows(model, e, onDraw, onCrop)
                    LoxyCanvasLayout.PIECE -> PieceRows(model, e)
                    LoxyCanvasLayout.NOTIFICATIONS -> NotificationRows(model, e)
                    LoxyCanvasLayout.SHORTCUT -> ShortcutRows(model, e)
                    LoxyCanvasLayout.WIDGET -> WidgetRows(model, e, onPickWidget)
                    LoxyCanvasLayout.TEXT -> TextRows(model, e)
                    LoxyCanvasLayout.BATTERY -> BatteryRows(model, e)
                }
                CommonRows(model, e)
            }
        }
    }
}

/** Clock (LOXY_SAAT_TASARIMI.md): the props LoxyClockFace.Style.fromProps reads. */
@Composable
private fun ClockRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    val style = LoxyClockFace.Style.fromProps(p)
    // Item 311: ten designs; item 312: glass is a switch of its own, whatever the design is.
    LoxySectionLabel("Stil")
    LoxyChips(LoxyNumerals.DESIGNS.map { it.name to it.id }, style.design.id, { chosen ->
        model.editElement(id) { LoxyClockFace.Style.choose(it.props, LoxyNumerals.design(chosen)) }
    })
    LoxySwitchRow("Cam", "Rakamlar aynı kalır, cama dönüşür", style.glass) { on ->
        // a document from before the designs gets its design written with the first change
        model.editElement(id) {
            if (!it.props.has("design")) LoxyClockFace.Style.choose(it.props, style.design)
            it.props.put("cam", on)
        }
    }
    if (style.glass) {
        LoxyChips(listOf("Şeffaf" to 1, "Hafif" to 2, "Yoğun" to 3), style.kind, { model.setProp(id, "glassKind", it) })
    }
    val number = { key: String, v: Int ->
        model.editElement(id, key) {
            if (!it.props.has("design")) LoxyClockFace.Style.choose(it.props, style.design)
            it.props.put(key, v)
        }
    }
    LoxySliderRow(
        "Boyut", style.size, LoxyClockFace.Style.MIN_SIZE, LoxyClockFace.Style.MAX_SIZE, 1, valueText = "%${style.size}",
        onChange = { number("size", it) },
        onDone = { model.endGesture() },
    )
    LoxySliderRow(
        "Kalınlık", style.weight, 100, 1000, 10,
        onChange = { number("weight", it) },
        onDone = { model.endGesture() },
    )
    if (style.design.widens) {
        LoxySliderRow(
            "Genişlik", style.width, 25, 151, 1,
            onChange = { number("width", it) },
            onDone = { model.endGesture() },
        )
        LoxySliderRow(
            "Yükseklik", style.figureHeight, 560, 788, 4,
            onChange = { number("figureHeight", it) },
            onDone = { model.endGesture() },
        )
    }
    LoxySectionLabel("Renk")
    LoxyColorRow(if (style.color == 0) "" else hex(style.color), "Duvar kağıdından") { v, settled ->
        model.setProp(id, "color", if (v.isEmpty()) 0 else parseHex(v), coalesce = true)
        if (settled) model.endGesture()
    }
    LoxySectionLabel("Saat biçimi")
    val hour = if (!p.has("hour24")) "" else if (p.optBoolean("hour24", true)) "24" else "12"
    LoxyChips(HOUR_MODES, hour, { model.setHour24(id, it) })
    if (model.canvas == LoxyCanvasLayout.LOCK) {
        LoxySwitchRow("Saniye", "Yalnız kilit ekranında", p.optBoolean("seconds", false)) {
            model.setProp(id, "seconds", it)
        }
    }
    LoxySectionLabel("Saat dilimi")
    LoxyChips(TIME_ZONES, p.optString("tz", ""), { model.setProp(id, "tz", it) })
    LoxySwitchRow(
        "Derinlik", "Saat, fotoğraftaki nesnelerin arkasına geçer",
        p.optBoolean("depth", true),
    ) { model.setClockDepth(id, it) }
}

@Composable
private fun DateRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    val now = Date()
    val formats = DATE_FORMATS.map { f -> SimpleDateFormat(f, Locale.getDefault()).format(now) to f }
    LoxySectionLabel("Biçim")
    LoxyChips(formats, p.optString("format", DATE_FORMATS[0]), { model.setProp(id, "format", it) })
    InkRows(model, e)
}

/** Colour and weight of what is written: the date, a text, the battery's power. */
@Composable
private fun InkRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    LoxySectionLabel("Renk")
    LoxyColorRow(e.props.optString("color", "#FFFFFF").uppercase()) { v, settled ->
        model.setProp(e.id, "color", v, coalesce = true)
        if (settled) model.endGesture()
    }
    LoxySliderRow(
        "Kalınlık", e.props.optInt("weight", 500), 100, 900, 100,
        onChange = { model.setProp(e.id, "weight", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
}

private const val TEXT_MAX = 120
private const val TEXT_LINES = 4

@Composable
private fun TextRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    val stored = e.props.optString("text", "")
    // The field's own text: the document follows it on every letter, and it follows an undo.
    var typed by remember(e.id) { mutableStateOf(stored) }
    LaunchedEffect(stored) { if (stored != typed) typed = stored }
    val accent = MaterialTheme.colorScheme.primary
    BasicTextField(
        value = typed,
        onValueChange = { v ->
            val next = v.lines().take(TEXT_LINES).joinToString("\n").take(TEXT_MAX)
            if (next != typed) {
                typed = next
                model.setProp(e.id, "text", next, coalesce = true)
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        textStyle = TextStyle(color = Color.White, fontSize = com.loxy.common.LoxyDesign.TYPE_ROW.sp),
        cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorationBox = { field ->
            Box(Modifier.background(ControlFill, CardShape).padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (typed.isEmpty()) Text("Kilit ekranında yazsın", color = TextDim, fontSize = com.loxy.common.LoxyDesign.TYPE_ROW.sp)
                field()
            }
        },
    )
    InkRows(model, e)
}

@Composable
private fun BatteryRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    LoxySwitchRow("Şarj gücü", "Şarj olurken ölçülen güç, watt", e.props.optBoolean("watts", true)) {
        model.setProp(e.id, "watts", it)
    }
    InkRows(model, e)
}

/** Item 399: what a small piece says, and on what. */
@Composable
private fun PieceRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val what = e.props.optString(LoxyCanvasLayout.WHAT, LockPiece.BATTERY)
    LoxySectionLabel("Ne göstersin")
    PieceStrip(what) { model.setPiece(e.id, it) }
    if (what == LockPiece.WEATHER) {
        LoxyNote("Hava open-meteo.com'dan okunur; konumun yaklaşık 10 km'ye yuvarlanarak gönderilir.")
    }
    if (model.canvas == LoxyCanvasLayout.LOCK) {
        LoxySectionLabel("Zemin")
        LoxyChips(PIECE_GROUNDS, e.props.optString(LockParts.GROUND, LockParts.GLASS), { model.setProp(e.id, LockParts.GROUND, it) })
    }
    PartColor(model, e)
}

/** Every piece as it looks now, side by side; the chosen one has the ring. */
@Composable
private fun PieceStrip(chosen: String, onChoose: (String) -> Unit) {
    val facts = rememberLockFacts()
    val none = remember { ClockBackdrop(null, false, null) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((what, name) in LockPiece.ALL) {
            val on = what == chosen
            val source = remember { MutableInteractionSource() }
            val scale = pressScale(source)
            Column(
                Modifier
                    .width(if (LockPiece.wide(what)) 132.dp else 78.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clickable(source, null, role = Role.RadioButton) { onChoose(what) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .background(Color(0x14FFFFFF), CardShape)
                        .border(if (on) 2.dp else 0.5.dp, if (on) MaterialTheme.colorScheme.primary else Color(0x1FFFFFFF), CardShape)
                        .padding(8.dp),
                ) {
                    TypeSample(pieceKind(what), none, null, Modifier.fillMaxSize(), facts)
                }
                Text(
                    name,
                    color = if (on) Color.White else TextSoft,
                    fontSize = LoxyDesign.TYPE_LABEL.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PartColor(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    LoxySectionLabel("Renk")
    LoxyColorRow(e.props.optString("color", "").uppercase(), "Duvar kağıdına göre") { v, settled ->
        model.setProp(e.id, "color", v, coalesce = true)
        if (settled) model.endGesture()
    }
}

/** Item 399: the matrix that shows the time and what happens, or one the user draws light by light. */
@Composable
private fun MatrixRows(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    onDraw: (String) -> Unit,
    onCrop: (String) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val live = LoxyCanvasLayout.live(e)
    LoxySectionLabel("Tür")
    val face = if (!live) LoxyCanvasLayout.OWN else e.props.optString(LoxyCanvasLayout.FACE, LoxyCanvasLayout.CAPSULE)
    LoxyChips(MATRIX_FACES, face, { model.setProp(id, LoxyCanvasLayout.FACE, it) })
    if (!live) {
        LedRows(model, e, onDraw, onCrop)
        return
    }
    if (model.canvas == LoxyCanvasLayout.LOCK) {
        LoxySectionLabel("Zemin")
        LoxyChips(MATRIX_GROUNDS, e.props.optString(LockParts.GROUND, LockParts.DARK), { model.setProp(id, LockParts.GROUND, it) })
    }
    val lights = e.props.optInt(LockParts.LIGHTS, LockParts.LIGHTS_DEFAULT).coerceIn(LockParts.LIGHTS_MIN, LockParts.LIGHTS_MAX)
    LoxySliderRow(
        "Işık sıklığı", lights, LockParts.LIGHTS_MIN, LockParts.LIGHTS_MAX, 1, valueText = "Karede $lights",
        onChange = { model.setProp(id, LockParts.LIGHTS, it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    PartColor(model, e)
    LoxySectionLabel("Saatin yerine kısa süre gelsin")
    val hidden = e.props.optString(LockParts.HIDDEN, "").split(',')
    for ((event, name) in DotFaces.EVENTS) {
        LoxySwitchRow(name, EVENT_WHEN.getValue(event), event !in hidden) { model.setFace(id, event, it) }
    }
}

@Composable
private fun LedRows(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    onDraw: (String) -> Unit,
    onCrop: (String) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val p = e.props
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LoxyPill("Çiz", icon = ParcaSembol.FIRCA, primary = true) { onDraw(id) }
        LoxyPill("Kırp", icon = ParcaSembol.KIRP) { onCrop(id) }
    }
    val cols = ledCols(e)
    val rows = ledRows(e)
    val scale = p.optString("scale", LoxyCanvasRenderer.SCALE_LED_GROWS)
    LoxySectionLabel("Ölçek")
    LoxyChips(LED_SCALES, scale, { model.setLedScale(id, it) })
    if (scale == LoxyCanvasRenderer.SCALE_COUNT_GROWS) {
        // LED size fixed: the count follows the element's cells.
        val per = p.optInt(LoxyCanvasEditorModel.PER_CELL, LoxyCanvasRenderer.LEDS_PER_CELL)
            .coerceIn(1, LoxyCanvasRenderer.MAX_LEDS_PER_CELL)
        LoxySliderRow(
            "Kare başına LED", per, 1, LoxyCanvasRenderer.MAX_LEDS_PER_CELL, 1,
            valueText = "$per · $cols × $rows",
            onChange = { model.setLedPerCell(id, it) },
            onDone = { model.endGesture() },
        )
    } else {
        LoxySliderRow(
            "Sütun", cols, LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE, 1,
            valueText = "$cols LED",
            onChange = { model.setLedSize(id, it, rows) },
            onDone = { model.endGesture() },
        )
        LoxySliderRow(
            "Satır", rows, LoxyLedFrames.MIN_SIZE, LoxyLedFrames.MAX_SIZE, 1,
            valueText = "$rows LED",
            onChange = { model.setLedSize(id, cols, it) },
            onDone = { model.endGesture() },
        )
    }
    LoxySectionLabel("LED şekli")
    LoxyChips(LED_SHAPES, p.optString("shape", "round"), { model.setProp(id, "shape", it) })
    LoxySectionLabel("Renk")
    val color = p.optString("color", "#FFFFFF").uppercase()
    val fromWallpaper = p.optString(LoxyCanvasEditorModel.COLOR_FROM, "") == FROM_WALLPAPER
    LoxyColorRow(if (fromWallpaper) "" else color, "Duvar kağıdından") { v, settled ->
        if (v.isEmpty()) model.setLedWallpaperColor(id) else model.setLedColor(id, v)
        if (settled) model.endGesture()
    }
    LoxySwitchRow("Sönük LED'ler", "Kapalı LED'ler hafifçe görünür",
        p.optDouble("ghost", 0.04) > 0.0) {
        model.setProp(id, "ghost", if (it) 0.04 else 0.0)
    }
    val fps = p.optInt("fps", 4).coerceIn(1, 12)
    LoxySliderRow(
        "Hız", fps, 1, 12, 1, valueText = "$fps kare/sn",
        onChange = { model.setProp(id, "fps", it, coalesce = true) },
        onDone = { model.endGesture() },
    )
    LoxySectionLabel("Oynatma")
    LoxyChips(LED_LOOPS, p.optString("loop", "loop"), { model.setProp(id, "loop", it) })
    LoxySectionLabel("Parıltı")
    LoxyChips(LED_BLOOMS, p.optString("bloom", "off"), { model.setProp(id, "bloom", it) })
    LoxySwitchRow("Elektrik dalgalanması", "Ara sıra gidip gelen eski LED sönmeleri",
        p.optBoolean("flicker", true)) {
        model.setProp(id, "flicker", it)
    }
}

/** App widget (§7): which provider and the background; SystemUI hosts the widget itself. */
@Composable
private fun WidgetRows(
    model: LoxyCanvasEditorModel,
    e: LoxyCanvasLayout.Element,
    onPick: (String) -> Unit,
) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val context = LocalContext.current
    val id = e.id
    val provider = e.props.optString(LoxyCanvasEditorModel.PROVIDER, "")
    val look = remember(provider) {
        if (provider.isEmpty()) null else loadWidgetLook(context, provider)
    }
    LoxySectionLabel("Widget")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawableIcon(look?.icon, Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Text(look?.label ?: "Seçilmedi", color = Color.White, fontSize = com.loxy.common.LoxyDesign.TYPE_ROW.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        LoxyPill(if (provider.isEmpty()) "Seç" else "Değiştir") { onPick(id) }
    }
    LoxySectionLabel("Arka plan")
    LoxyChips(WIDGET_BACKGROUNDS, e.props.optString("background", "glass"),
        { model.setProp(id, "background", it) })
}

@Composable
private fun NotificationRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val context = LocalContext.current
    val id = e.id
    LoxySectionLabel("Görünüm")
    LoxyChips(NOTIF_MODES, e.props.optString("mode", "list"), { model.setNotifMode(id, it) })
    // Sensitive content is Android's own setting: a link only (one place for each setting).
    LoxyPill(
        "Hassas içerik: Android ayarı",
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        icon = ParcaSembol.ZIL,
    ) { openLockScreenSettings(context) }
}

private fun openLockScreenSettings(context: Context) {
    try {
        context.startActivity(Intent("android.settings.LOCK_SCREEN_SETTINGS"))
    } catch (e: ActivityNotFoundException) {
        // Nothing to open on this build.
    }
}

@Composable
private fun ShortcutRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    val action = e.props.optString("action", "flashlight").let { if (it == "silent") "mute" else it }
    val target = e.props.optString("target", "")
    ActionGrid(model, action, target, none = false) { model.setProp(id, "action", it) }
    if (action == LoxyLockButtons.APP_ACTION) AppPicker(target) { model.setProp(id, "target", it) }
}

/** One of the two bottom buttons of the lock screen (SystemUI keeps the choice, [LoxyLockButtons]). */
@Composable
internal fun LoxyLockButtonSheet(model: LoxyCanvasEditorModel, slot: String, maxHeight: Dp, onClose: () -> Unit) {
    val buttons = model.buttons
    val now = buttons.of(slot)
    // "Uygulama" is chosen with its first app; until then its list is only open.
    var choosing by remember(slot) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        LoxySheetHeader(if (slot == LoxyLockButtons.START) "Sol alt düğme" else "Sağ alt düğme",
            "Basılı tutunca çalışır", onClose)
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
            val app = now == LoxyLockButtons.APP || choosing
            ActionGrid(model, if (app) LoxyLockButtons.APP_ACTION else now, buttons.app(slot), none = true) { id ->
                choosing = id == LoxyLockButtons.APP_ACTION
                if (!choosing) buttons.choose(slot, id)
            }
            if (app) AppPicker(buttons.app(slot)) { buttons.chooseApp(slot, it) }
        }
    }
}

private const val GRID = 4

/** What a button can do: its picture on the button and its name; "" is no button ([none]). */
@Composable
private fun ActionGrid(
    model: LoxyCanvasEditorModel,
    chosen: String,
    target: String,
    none: Boolean,
    onPick: (String) -> Unit,
) {
    val context = LocalContext.current
    val actions = model.buttons.actions
    val cells = ArrayList<LoxyLockButtons.Action>()
    if (none) cells.add(LoxyLockButtons.Action("", "Yok", null, null, null))
    cells.addAll(actions)
    cells.add(LoxyLockButtons.Action(LoxyLockButtons.APP_ACTION, "Uygulama",
        model.buttons.icon(LoxyLockButtons.APP_ACTION, target), null, null))
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (row in cells.chunked(GRID)) {
            Row(Modifier.fillMaxWidth()) {
                for (a in row) {
                    ActionCell(a, a.id == chosen, Modifier.weight(1f)) {
                        val off = a.off
                        if (off == null) {
                            onPick(a.id)
                        } else {
                            // Android says why it cannot be used and where that is changed
                            if (off.isNotEmpty()) model.say(off)
                            a.fix?.let { runCatching { context.startActivity(it) } }
                        }
                    }
                }
                repeat(GRID - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ActionCell(a: LoxyLockButtons.Action, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val source = remember { MutableInteractionSource() }
    val scale = pressScale(source)
    Column(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (a.off == null) 1f else 0.4f
            }
            .selectable(on, interactionSource = source, indication = null, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .border(2.dp, if (on) accent else Color.Transparent, CircleShape)
                .padding(4.dp)
                .background(ControlFill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val icon = a.icon
            when {
                icon != null -> {
                    // as large as on the button: its share of 48 dp
                    val own = LocalDensity.current.run { icon.intrinsicWidth.toDp() }
                    DrawableIcon(icon, Modifier.size(own.coerceIn(20.dp, 40.dp)))
                }
                a.id.isEmpty() -> LoxySymbol(ParcaSembol.KAPAT_DAIRE, TextSoft, Modifier.size(24.dp))
                else -> LoxySymbol(ParcaSembol.IZGARA, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(a.name, color = if (on) accent else Color.White, fontSize = com.loxy.common.LoxyDesign.TYPE_LABEL.sp, lineHeight = 16.sp, maxLines = 2,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

private class AppEntry(val label: String, val component: String, val icon: Drawable?)

private fun loadLaunchableApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val out = ArrayList<AppEntry>()
    for (ri in pm.queryIntentActivities(intent, 0)) {
        val ai = ri.activityInfo ?: continue
        out.add(AppEntry(ri.loadLabel(pm).toString(),
            ComponentName(ai.packageName, ai.name).flattenToShortString(), ri.loadIcon(pm)))
    }
    val collator = Collator.getInstance()
    out.sortWith(Comparator { a, b -> collator.compare(a.label, b.label) })
    return out
}

@Composable
private fun AppPicker(target: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val apps by produceState<List<AppEntry>>(emptyList(), context) {
        value = withContext(Dispatchers.IO) { loadLaunchableApps(context) }
    }
    LoxySectionLabel("Uygulama")
    for (app in apps) {
        val on = app.component == target
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .background(if (on) accent.copy(alpha = 0.18f) else Color.Transparent, CardShape)
                .tap { onPick(app.component) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DrawableIcon(app.icon, Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Text(app.label, color = if (on) accent else Color.White, fontSize = com.loxy.common.LoxyDesign.TYPE_ROW.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (on) LoxySymbol(ParcaSembol.ONAY, accent, Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun DrawableIcon(d: Drawable?, modifier: Modifier) {
    Canvas(modifier) {
        if (d != null) {
            drawIntoCanvas { c ->
                d.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                d.draw(c.nativeCanvas)
            }
        }
    }
}

@Composable
private fun CommonRows(model: LoxyCanvasEditorModel, e: LoxyCanvasLayout.Element) {
    @Suppress("UNUSED_VARIABLE")
    val revision = model.revision
    val id = e.id
    if (model.canShowOnBoth(e.type)) {
        // §7 "Gösterim": the canvases are separate documents, so this copies or moves the
        // element (a linked copy for "İkisi").
        val options = ArrayList<Pair<String, String>>()
        options.add("Kilit ekranı" to LoxyCanvasLayout.LOCK)
        if (model.canvas != LoxyCanvasLayout.LOCK || model.canRemove(e)) {
            options.add("AOD" to LoxyCanvasLayout.AOD)
        }
        options.add("İkisi" to LoxyCanvasEditorModel.BOTH)
        LoxySectionLabel("Gösterim")
        LoxyChips(options, model.shownOn(id), { model.showOn(id, it) })
    }
    LoxySectionLabel("Konum ince ayarı")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LoxyRoundIcon(ParcaSembol.GERI, "Sola", boxSize = 40.dp) {
            model.nudge(id, -0.1f, 0f)
        }
        LoxyRoundIcon(ParcaSembol.YUKARI, "Yukarı", boxSize = 40.dp) {
            model.nudge(id, 0f, -0.1f)
        }
        LoxyRoundIcon(ParcaSembol.ASAGI, "Aşağı", boxSize = 40.dp) {
            model.nudge(id, 0f, 0.1f)
        }
        LoxyRoundIcon(ParcaSembol.SAG, "Sağa", boxSize = 40.dp) {
            model.nudge(id, 0.1f, 0f)
        }
        Spacer(Modifier.weight(1f))
        Text(
            String.format(Locale.getDefault(), "x %+.1f   y %+.1f", e.nudgeX, e.nudgeY),
            color = TextSoft,
            fontSize = com.loxy.common.LoxyDesign.TYPE_ROW_SUMMARY.sp,
        )
    }
    LoxySectionLabel("Hizalama")
    LoxyChips(ALIGNMENTS, e.align ?: "center", { a -> model.editElement(id) { it.align = a } })
    val alpha = (e.alpha * 100f).roundToInt()
    LoxySliderRow(
        "Saydamlık", alpha, 10, 100, 5, valueText = "%$alpha",
        onChange = { v -> model.editElement(id, "alpha") { it.alpha = v / 100f } },
        onDone = { model.endGesture() },
    )
    Spacer(Modifier.size(8.dp))
}
