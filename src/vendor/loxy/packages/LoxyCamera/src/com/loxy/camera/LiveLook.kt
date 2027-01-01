/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import java.util.concurrent.Executor

/**
 * The look while filming: viewfinder and file get the same picture, drawn once for each. For a photo only the viewfinder
 * has it, [PhotoLab] gives it to the file.
 */
internal class LiveLook(val work: LiveLookWork, film: Boolean) :
    CameraEffect(
        if (film) PREVIEW or VIDEO_CAPTURE else PREVIEW, work.executor, work, { Log.w("LoxyCamera", "The look failed", it) })

internal class LiveLookWork : SurfaceProcessor {
    private val thread = HandlerThread("loxy-look", Process.THREAD_PRIORITY_VIDEO).apply { start() }
    private val handler = Handler(thread.looper)
    val executor = Executor { handler.post(it) }

    /** Any thread; the next frame has it. */
    @Volatile var look = Look.NATURAL
    @Volatile var stops = 0f
    /** The share of the look's sharpness: less where the camera has drawn the edges itself. */
    @Volatile var fine = 1f

    private var gl: Gl? = null
    private var painter: LookPainter? = null
    private val outputs = LinkedHashMap<SurfaceOutput, EGLSurface>()
    private var inputs = 0
    private var current: SurfaceTexture? = null
    private var over = false
    private var asked: ((Bitmap) -> Unit)? = null
    private val from = FloatArray(16)
    private val to = FloatArray(16)

    private fun painter(): LookPainter {
        if (gl == null) gl = Gl()
        return painter ?: LookPainter().also { painter = it }
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (over) {
            request.willNotProvideSurface()
            return
        }
        val p = painter()
        gl!!.rest()
        val texture = p.texture()
        val size = request.resolution
        val picture = SurfaceTexture(texture)
        picture.setDefaultBufferSize(size.width, size.height)
        val surface = Surface(picture)
        picture.setOnFrameAvailableListener({ frame(it, texture, size) }, handler)
        inputs++
        current = picture
        request.provideSurface(surface, executor) {
            picture.setOnFrameAvailableListener(null)
            if (current === picture) current = null
            surface.release()
            gl?.rest()
            picture.release()
            painter?.drop(texture)
            inputs--
            end()
        }
    }

    override fun onOutputSurface(output: SurfaceOutput) {
        if (over) {
            output.close()
            return
        }
        painter()
        val surface =
            output.getSurface(executor) {
                outputs.remove(output)?.let { gl?.drop(it) }
                output.close()
                end()
            }
        outputs[output] = gl!!.window(surface)
    }

    private fun frame(picture: SurfaceTexture, texture: Int, size: Size) {
        val g = gl ?: return
        val p = painter ?: return
        g.rest()
        picture.updateTexImage()
        if (picture !== current) return // the last frame of a camera that is already gone
        picture.getTransformMatrix(from)
        for ((output, window) in outputs) {
            output.updateTransformMatrix(to, from)
            if (!g.into(window)) continue
            p.draw(texture, to, output.size.width, output.size.height, size.width, size.height, look, stops, fine)
            val wants = asked
            if (wants != null && output.targets and CameraEffect.PREVIEW != 0) {
                asked = null
                wants(p.small(texture, to, output.size, size, look, stops, fine))
            }
            g.show(window, picture.timestamp)
        }
    }

    /** The viewfinder's next picture, small; [then] on the look's thread. */
    fun glance(then: (Bitmap) -> Unit) {
        handler.post { asked = then }
    }

    /** After the camera is unbound: goes when the last surface is given back. */
    fun release() {
        handler.post {
            over = true
            end()
        }
    }

    private fun end() {
        if (!over || inputs > 0 || outputs.isNotEmpty()) return
        painter?.release()
        painter = null
        gl?.release()
        gl = null
        thread.quitSafely()
    }
}
