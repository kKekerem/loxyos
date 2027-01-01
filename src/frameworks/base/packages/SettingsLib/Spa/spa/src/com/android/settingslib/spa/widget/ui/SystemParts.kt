/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.spa.widget.ui

import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.PathShape
import android.text.TextUtils
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.PopupMenu
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Loxy (417.7): THE system button instead of Material's. This library is built against the public SDK, so it asks for
 * Android's plain button, which the framework makes the system's (com.android.internal.loxy.LoxyButton#apply).
 *
 * @param primary the one that goes on: the accent colour
 * @param description what TalkBack says instead of [text]
 */
@Composable
fun SystemButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    description: String? = null,
) {
    val click by rememberUpdatedState(onClick)
    AndroidView(
        factory = { ctx ->
            val style =
                if (primary) android.R.style.Widget_Material_Button_Colored
                else android.R.style.Widget_Material_Button
            android.widget.Button(ctx, null, 0, style).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setOnClickListener { click() }
            }
        },
        update = { b ->
            if (b.text.toString() != text) b.text = text
            b.contentDescription = description
            b.isEnabled = enabled
        },
        modifier = modifier.heightIn(min = 54.dp),
    )
}

/**
 * Loxy (417.7): one of several names. The system's button says the chosen one, a tap opens the system's menu
 * (android.widget.PopupMenu, drawn by com.android.internal.loxy.LoxyMenu) with its mark beside it.
 */
@Composable
internal fun SystemPicker(
    texts: List<String>,
    selected: Int,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pick by rememberUpdatedState(onPick)
    AndroidView(
        factory = { ctx ->
            android.widget.Button(ctx, null, 0, android.R.style.Widget_Material_Button).apply {
                val density = resources.displayMetrics.density
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                compoundDrawablePadding = (6 * density).toInt()
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, chevron(density), null)
                accessibilityDelegate =
                    object : View.AccessibilityDelegate() {
                        override fun onInitializeAccessibilityNodeInfo(
                            host: View,
                            info: AccessibilityNodeInfo,
                        ) {
                            super.onInitializeAccessibilityNodeInfo(host, info)
                            info.className = android.widget.Spinner::class.java.name
                        }
                    }
            }
        },
        update = { b ->
            val text = texts.getOrElse(selected) { "" }
            if (b.text.toString() != text) b.text = text
            b.compoundDrawableTintList = b.textColors
            b.setOnClickListener {
                PopupMenu(b.context, b).apply {
                    // checked first: once the group is exclusive, setting "not checked" checks too
                    texts.forEachIndexed { i, name ->
                        menu.add(0, i, i, name).isChecked = i == selected
                    }
                    menu.setGroupCheckable(0, true, true)
                    setOnMenuItemClickListener {
                        pick(it.itemId)
                        true
                    }
                    show()
                }
            }
        },
        modifier = modifier.heightIn(min = 54.dp),
    )
}

/** A small angle that points down, 10 × 6 dp, in the button's own colour. */
private fun chevron(density: Float): Drawable {
    val path =
        Path().apply {
            moveTo(1f, 1f)
            lineTo(5f, 5f)
            lineTo(9f, 1f)
        }
    return ShapeDrawable(PathShape(path, 10f, 6f)).apply {
        intrinsicWidth = (10 * density).toInt()
        intrinsicHeight = (6 * density).toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * density
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }
}

/** Loxy (273): THE system radio; it only shows [selected], the row takes the tap and speaks for it. */
@Composable
internal fun SystemRadio(selected: Boolean, enabled: Boolean = true) {
    AndroidView(
        factory = { ctx ->
            android.widget.RadioButton(ctx).apply {
                background = null
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                isChecked = selected
            }
        },
        update = { rb ->
            if (rb.isChecked != selected) rb.isChecked = selected
            rb.isEnabled = enabled
        },
    )
}

/** Loxy (417.7): THE system's sign of waiting. */
@Composable
internal fun SystemWaiting(modifier: Modifier = Modifier) {
    AndroidView(factory = { ctx -> android.widget.ProgressBar(ctx) }, modifier = modifier)
}
