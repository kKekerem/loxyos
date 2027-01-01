/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settingslib.spa

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import com.android.settingslib.spa.framework.common.LogCategory
import com.android.settingslib.spa.framework.common.SpaEnvironmentFactory
import com.android.settingslib.spa.framework.theme.SettingsTheme
import com.android.settingslib.spa.widget.dialog.AlertDialogButton

/** What an alert says, and its one or two buttons. */
data class SpaAlert(
    val title: CharSequence?,
    val message: CharSequence?,
    val confirmButton: AlertDialogButton,
    val dismissButton: AlertDialogButton? = null,
)

/**
 * Dialog activity when the dialog window type need to be override.
 *
 * Please use [SpaBaseDialogActivity] for all other use cases.
 */
abstract class SpaDialogWindowTypeActivity : ComponentActivity() {
    private val spaEnvironment get() = SpaEnvironmentFactory.instance
    private var dialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        spaEnvironment.logger.message(TAG, "onCreate", category = LogCategory.FRAMEWORK)
        if (isFinishing) return

        dialog = (alert()?.let(::platformAlert) ?: AlertDialogWithType(this)).apply { show() }
    }

    override fun finish() {
        dialog?.dismiss()
        super.finish()
    }

    abstract fun getDialogWindowType(): Int?

    /**
     * Loxy (417.4): a window that only asks or tells something is the phone's own alert. Null: [Content] is shown, for
     * windows that hold more than words.
     */
    protected open fun alert(): SpaAlert? = null

    @Composable
    open fun Content() {}

    private fun platformAlert(alert: SpaAlert): Dialog {
        val builder =
            android.app.AlertDialog.Builder(this)
                .setTitle(alert.title)
                .setMessage(alert.message)
                .setPositiveButton(alert.confirmButton.text) { _, _ -> alert.confirmButton.onClick() }
                .setOnDismissListener { finish() }
        alert.dismissButton?.let { button ->
            builder.setNegativeButton(button.text) { _, _ -> button.onClick() }
        }
        return builder.create().apply {
            getDialogWindowType()?.let { window?.setType(it) }
            // a link inside the words can be pressed
            if (alert.message is Spanned) {
                setOnShowListener {
                    findViewById<TextView>(android.R.id.message)?.movementMethod =
                        LinkMovementMethod.getInstance()
                }
            }
        }
    }

    inner class AlertDialogWithType(context: Context) :
        AlertDialog(context, R.style.Theme_SpaLib_Dialog) {

        init {
            setView(ComposeView(context).apply {
                setContent {
                    SettingsTheme {
                        this@SpaDialogWindowTypeActivity.Content()
                    }
                }
            })
            setOnDismissListener { finish() }
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            getDialogWindowType()?.let { window?.setType(it) }
            super.onCreate(savedInstanceState)
        }
    }

    companion object {
        private const val TAG = "SpaBaseDialogActivity"
    }
}
