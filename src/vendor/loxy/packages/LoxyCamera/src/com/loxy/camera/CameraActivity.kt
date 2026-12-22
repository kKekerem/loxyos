/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */

package com.loxy.camera

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

/**
 * Loxy Kamera. The screen is Compose with Material 3 components (segmented buttons, filter chips,
 * icon buttons) on the system's dynamic colours (black, white and the accent on Loxy); the
 * camera is CameraX ([CameraController]).
 */
open class CameraActivity : ComponentActivity() {
    /** Over the lock screen: no gallery, nothing of the user's media is shown. */
    protected open val secure = false

    private lateinit var controller: CameraController
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Item 319 (23 Dec 2026): a camera that was opened by accident on the lock screen ran for more than an hour on the
     * charger and heated the battery to 50 °C. Untouched for [IDLE_MS] the camera turns off and the screen may go dark;
     * the one of the lock screen closes. A recording is never cut short.
     */
    private val idle = Runnable { rest() }

    private fun rest() {
        when {
            controller.recording -> watch()
            secure -> finish()
            controller.sleep() -> window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else -> watch()
        }
    }

    private fun watch() {
        handler.removeCallbacks(idle)
        handler.postDelayed(idle, IDLE_MS)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller.wake()
        watch()
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        controller.wake()
        watch()
    }

    override fun onPause() {
        handler.removeCallbacks(idle)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setDecorFitsSystemWindows(false)
        controller = CameraController(this)
        setContent {
            LoxyCameraTheme {
                CameraScreen(
                    controller = controller,
                    secure = secure,
                    hasPermissions = ::hasPermissions,
                    requestPermissions = {
                        requestPermissions(PERMISSIONS, REQUEST_PERMISSIONS)
                    },
                    openMedia = { uri ->
                        startActivity(
                            Intent(Intent.ACTION_VIEW, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        )
                    },
                )
            }
        }
    }

    private fun hasPermissions(): Boolean =
        PERMISSIONS.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_PERMISSIONS) recreate()
    }

    companion object {
        val PERMISSIONS = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        private const val REQUEST_PERMISSIONS = 1
        private const val IDLE_MS = 120_000L
    }
}

/** The lock screen camera (STILL_IMAGE_CAMERA_SECURE). */
class SecureCameraActivity : CameraActivity() {
    override val secure = true
}
