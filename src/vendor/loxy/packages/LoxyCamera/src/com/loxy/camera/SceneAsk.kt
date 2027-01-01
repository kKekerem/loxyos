/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream

/**
 * "Öneri": Loxy AI looks at the viewfinder and says which look and which distance suit the scene (item 351.6). It is there
 * only while Loxy AI has a key, asks before the first picture goes out, and sends one only when it is touched.
 */
internal class SceneAsk(context: Context) {
    private val app = context.applicationContext
    private val store = app.getSharedPreferences("oneri", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("loxy-scene", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val work = Handler(thread.looper)

    /** Who answers; null while there is no key. Known from the last time until Loxy AI has said it again. */
    var company by mutableStateOf(store.getString(COMPANY, null))
        private set

    /** A question is on its way. */
    var busy by mutableStateOf(false)
        private set

    fun look() {
        work.post {
            val who = call("ready", null)?.getString("company")
            store.edit().putString(COMPANY, who).apply()
            main.post { company = who }
        }
    }

    fun ask(activity: Activity, controller: CameraController) {
        val who = company ?: return
        if (busy) return
        if (store.getString(AGREED, null) == who) {
            send(activity, controller)
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(app.getString(R.string.scene_question, who))
            .setMessage(app.getString(R.string.scene_question_text, who))
            .setNegativeButton(R.string.lab_stop, null)
            .setPositiveButton(R.string.scene_send) { _, _ ->
                store.edit().putString(AGREED, who).apply()
                send(activity, controller)
            }
            .show()
    }

    private fun send(activity: Activity, controller: CameraController) {
        busy = true
        // without a picture within a moment the camera stands still: nothing to ask about
        val late = Runnable { busy = false }
        main.postDelayed(late, 2000)
        controller.glance { b ->
            work.post {
                val jpeg = ByteArrayOutputStream()
                b.compress(Bitmap.CompressFormat.JPEG, 80, jpeg)
                b.recycle()
                main.removeCallbacks(late)
                val a = call("scene", Bundle().apply { putByteArray("picture", jpeg.toByteArray()) })
                main.post {
                    busy = false
                    if (!activity.isFinishing && !activity.isDestroyed) answer(activity, controller, a)
                }
            }
        }
    }

    private fun answer(activity: Activity, controller: CameraController, a: Bundle?) {
        val fault = if (a == null) app.getString(R.string.scene_none) else a.getString("fault")
        if (fault != null) {
            Toast.makeText(activity, fault, Toast.LENGTH_LONG).show()
            return
        }
        val name = a!!.getString("scene").orEmpty()
        val advice = a.getString("advice").orEmpty()
        val look = Look.entries.firstOrNull { it != Look.OFF && it.name.equals(a.getString("look"), true) }
        val near = a.getInt("zoom") == 2 && controller.maxZoom >= 2f
        val box = AlertDialog.Builder(activity).setTitle(name.ifEmpty { app.getString(R.string.scene) })
        if (name.isEmpty() || look == null) {
            box.setMessage(advice.ifEmpty { app.getString(R.string.scene_none) }).setPositiveButton(R.string.close, null).show()
            return
        }
        val what = app.getString(if (near) R.string.scene_look_near else R.string.scene_look, app.getString(look.title))
        box.setMessage(if (advice.isEmpty()) what else advice + "\n\n" + what)
            .setNegativeButton(R.string.close, null)
            .setPositiveButton(R.string.scene_apply) { _, _ ->
                controller.wear(look)
                controller.zoomTo(if (near) 2f else 1f)
            }
            .show()
    }

    private fun call(method: String, extras: Bundle?): Bundle? =
        try {
            app.contentResolver.call(AT, method, null, extras)
        } catch (e: RuntimeException) {
            Log.w("LoxyCamera", "Loxy AI is not there", e)
            null
        }

    fun release() {
        thread.quitSafely()
    }

    private companion object {
        val AT: Uri = Uri.parse("content://com.loxy.ai.scene")
        const val COMPANY = "sirket"
        const val AGREED = "onay"
    }
}
