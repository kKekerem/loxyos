/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.loxy.notification

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.PersistableBundle
import android.os.UserHandle
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Button
import com.android.systemui.clipboardoverlay.ClipboardListener
import com.android.systemui.loxy.LoxyIslandBridge
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.res.R
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import com.loxy.common.LoxyKod
import com.loxy.parca.ParcaSembol

/**
 * "Kodu kopyala" on a notification that brings a one-time code (detail 54). One tap copies it, marked as a secret; the
 * card then goes back into the notch and the island says "Kopyalandı" (detail 49), in the panel the button says so.
 */
object LoxyCodeCopy {
    private const val TAG = "LoxyCodeCopy"
    private const val CODE = "com.loxy.code"
    private const val SAID_MS = 2_000L

    /** The button for the code in [n]; null when there is none, or when the app brought a button for it itself. */
    fun action(n: Notification): Notification.Action? {
        val code = find(n) ?: return null
        val brought =
            n.actions?.any { a ->
                val t = a?.title?.toString() ?: return@any false
                t.filter(Char::isLetterOrDigit).contains(code) || COPY.containsMatchIn(t)
            } ?: false
        if (brought) return null
        // the code as the title: another code is another button
        return Notification.Action.Builder(null, code, null)
            .setContextual(false)
            .addExtras(Bundle().apply { putString(CODE, code) })
            .build()
    }

    fun codeOf(action: Notification.Action): String? = action.extras?.getString(CODE)

    private val COPY = Regex("(?i)kopyala|\\bcopy\\b")

    private fun find(n: Notification): String? {
        // what lasts (a download, a call) and groups of messages bring no code
        if (n.isGroupSummary || n.flags and Notification.FLAG_ONGOING_EVENT != 0) return null
        val x = n.extras ?: return null
        val title = x.getCharSequence(Notification.EXTRA_TITLE)
        val last =
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                    x.getParcelableArray(Notification.EXTRA_MESSAGES)
                )
                .lastOrNull()
                ?.text
        return LoxyKod.bul(title, last ?: x.getCharSequence(Notification.EXTRA_TEXT))
            ?: LoxyKod.bul(title, x.getCharSequence(Notification.EXTRA_BIG_TEXT))
    }

    /** Makes [button] the one that copies [code]. */
    fun dress(button: Button, code: String, entry: NotificationEntry, starter: ActivityStarter, headsUp: HeadsUpManager) {
        show(button, false)
        button.setOnClickListener { v ->
            val copy = Runnable {
                if (!copy(v.context, code)) return@Runnable
                v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                if (entry.isRowPinned && LoxyIslandBridge.sayCopied()) {
                    headsUp.removeNotification(entry.key, /* releaseImmediately= */ true, "code copied")
                } else {
                    show(button, true)
                    button.postDelayed({ show(button, false) }, SAID_MS)
                }
            }
            // nothing can be copied while the phone is locked
            if (v.context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) {
                starter.executeRunnableDismissingKeyguard(copy, null, false, true, false)
            } else {
                copy.run()
            }
        }
    }

    private fun show(button: Button, copied: Boolean) {
        val res = button.resources
        val size = res.getDimensionPixelSize(R.dimen.notification_2025_smart_action_button_icon_size)
        val sign = ParcaSembol.of(if (copied) ParcaSembol.ONAY else ParcaSembol.KOPYALA)
        sign.setBounds(0, 0, size, size)
        sign.setTintList(button.textColors)
        button.setCompoundDrawablesRelative(sign, null, null, null)
        button.setText(if (copied) R.string.loxy_code_copied else R.string.loxy_code_copy)
        if (copied) {
            sign.oynat(button)
            button.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    }

    private fun copy(context: Context, code: String): Boolean =
        try {
            val clip = ClipData.newPlainText(context.getString(R.string.loxy_code_label), code)
            clip.description.extras =
                PersistableBundle().apply {
                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    // it is said here already
                    putBoolean(ClipboardListener.EXTRA_SUPPRESS_OVERLAY, true)
                }
            context
                .createContextAsUser(UserHandle.of(ActivityManager.getCurrentUser()), 0)
                .getSystemService(ClipboardManager::class.java)!!
                .setPrimaryClip(clip)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "The code could not be copied", e)
            false
        }
}
