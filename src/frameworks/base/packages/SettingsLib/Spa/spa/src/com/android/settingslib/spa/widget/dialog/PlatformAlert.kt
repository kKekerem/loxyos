/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.settingslib.spa.widget.dialog

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

/**
 * Loxy (417.4): a question asked from Compose is THE alert of the phone, [AlertDialog], and not a card Compose draws
 * that only looks like one: the same glass and edge, the same title and capsules, red where something is deleted, the
 * same spring. Only what the caller has to say ([text]) is composed, in the alert's own measures.
 *
 * The caller decides when it is gone, as with Compose's own: a button only calls its [AlertDialogButton.onClick], and
 * leaving the composition closes the window. [onDismissRequest] is for the back gesture and a tap beside it.
 */
@Composable
internal fun PlatformAlert(
    onDismissRequest: () -> Unit,
    confirmButton: AlertDialogButton?,
    dismissButton: AlertDialogButton?,
    title: String?,
    text: @Composable (() -> Unit)?,
) {
    val context = LocalContext.current
    val host = LocalView.current
    val composition = rememberCompositionContext()
    val currentDismiss by rememberUpdatedState(onDismissRequest)
    val currentConfirm by rememberUpdatedState(confirmButton)
    val currentCancel by rememberUpdatedState(dismissButton)
    val currentText by rememberUpdatedState(text)

    val dialog =
        remember(context, confirmButton != null, dismissButton != null, text != null) {
            val words =
                if (text == null) null
                else
                    ComposeView(context).apply {
                        setViewTreeLifecycleOwner(host.findViewTreeLifecycleOwner())
                        setViewTreeSavedStateRegistryOwner(host.findViewTreeSavedStateRegistryOwner())
                        setParentCompositionContext(composition)
                        setContent { AlertText { currentText?.invoke() } }
                    }
            buildAlert(
                context = context,
                title = title,
                confirm = confirmButton?.text,
                cancel = dismissButton?.text,
                view = words,
                onConfirm = { currentConfirm?.onClick?.invoke() },
                onCancel = { currentCancel?.onClick?.invoke() },
                onDismissRequest = { currentDismiss() },
            )
        }

    DisposableEffect(dialog) {
        dialog.show()
        onDispose { dialog.dismiss() }
    }

    SideEffect {
        dialog.setTitle(title)
        dialog.follow(DialogInterface.BUTTON_POSITIVE, confirmButton)
        dialog.follow(DialogInterface.BUTTON_NEGATIVE, dismissButton)
    }
}

/** The phone's own alert while something is being done: what it is, and the wait mark. It stays until the work ends. */
@Composable
fun SettingsProgressAlert(title: String) {
    val context = LocalContext.current
    val parts =
        remember(context) {
            val px = { dp: Int -> (dp * context.resources.displayMetrics.density).roundToInt() }
            val words =
                TextView(context).apply {
                    setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium)
                    setPaddingRelative(px(16), 0, 0, 0)
                }
            val row =
                LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(20), px(24), px(20), px(24))
                    addView(ProgressBar(context), LinearLayout.LayoutParams(px(28), px(28)))
                    addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                }
            val dialog = AlertDialog.Builder(context).setView(row).setCancelable(false).create()
            dialog to words
        }
    DisposableEffect(parts) {
        parts.first.show()
        onDispose { parts.first.dismiss() }
    }
    SideEffect { if (parts.second.text.toString() != title) parts.second.text = title }
}

/** An alert whose buttons do not close it by themselves. */
private fun buildAlert(
    context: Context,
    title: String?,
    confirm: String?,
    cancel: String?,
    view: View?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onDismissRequest: () -> Unit,
): AlertDialog {
    val dialog =
        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(view)
            .apply {
                if (confirm != null) setPositiveButton(confirm, null)
                if (cancel != null) setNegativeButton(cancel, null)
            }
            .setOnCancelListener { onDismissRequest() }
            .create()
    dialog.setOnShowListener {
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener { onConfirm() }
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE)?.setOnClickListener { onCancel() }
    }
    return dialog
}

private fun AlertDialog.follow(which: Int, button: AlertDialogButton?) {
    val view = getButton(which) ?: return
    if (button == null) return
    if (view.text.toString() != button.text) view.text = button.text
    view.isEnabled = button.enabled
}

/** What is said in an alert: 15 sp in the second ink, as far in as the title. */
@Composable
private fun AlertText(text: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant,
        LocalTextStyle provides
            MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
    ) {
        Box(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
        ) {
            text()
        }
    }
}
