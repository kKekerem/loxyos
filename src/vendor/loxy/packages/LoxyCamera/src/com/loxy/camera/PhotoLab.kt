/*
 * Copyright (C) 2027 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * How a photo is developed (item 351.6). The camera saves it first, finished as the maker makes it; then, place by place,
 * what lies in the shade gets light and what is too bright gets its drawing back, and the chosen [Look] goes over it.
 *
 * <p>The photo is never at risk: the new one is written beside it and checked, and only then takes its place. If the phone
 * goes off in that moment, the next start of the camera ends the move ([finish]).
 */
internal object PhotoLab {
    private const val TAG = "LoxyCamera"
    /** More pixels than this are left as they are: twice their size in memory is too much for a small phone. */
    private const val MOST = 26_000_000L
    private const val QUALITY = 95
    /** Lines drawn and read back at once. */
    private const val STRIP = 512

    private val handler by lazy { Handler(HandlerThread("loxy-photo", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper) }

    private fun waiting(context: Context) = File(context.filesDir, "foto").apply { mkdirs() }

    /** [then] on the worker, only when the photo changed. */
    fun add(context: Context, photo: Uri, look: Look, then: () -> Unit) {
        if (look == Look.OFF) return
        val app = context.applicationContext
        handler.post {
            try {
                val old = app.contentResolver.openInputStream(photo)?.use { it.readBytes() } ?: return@post
                val new = develop(old, look) ?: return@post
                val f = File(waiting(app), photo.lastPathSegment + ".jpg")
                f.outputStream().use {
                    it.write(new)
                    it.fd.sync()
                }
                move(app, f, photo)
                then()
            } catch (e: Exception) {
                Log.w(TAG, "The photo stays as it was taken", e)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "No room to develop the photo", e)
            }
        }
    }

    /** What an interrupted move left behind. */
    fun finish(context: Context) {
        val app = context.applicationContext
        handler.post {
            waiting(app).listFiles()?.forEach { f ->
                val id = f.nameWithoutExtension.toLongOrNull()
                try {
                    if (id != null && whole(f)) move(app, f, Uri.withAppendedPath(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "$id"))
                } catch (e: Exception) {
                    Log.w(TAG, "The photo of an earlier time is gone", e)
                }
                f.delete()
            }
        }
    }

    /** Written to its end: the last two bytes of a JPEG. */
    private fun whole(f: File): Boolean {
        val b = f.readBytes()
        return b.size > 1000 && b[b.size - 2] == 0xFF.toByte() && b[b.size - 1] == 0xD9.toByte()
    }

    private fun move(context: Context, from: File, to: Uri) {
        val out = context.contentResolver.openFileDescriptor(to, "rwt") ?: throw IOException("no file for $to")
        out.use { p ->
            java.io.FileOutputStream(p.fileDescriptor).use { o ->
                from.inputStream().use { it.copyTo(o) }
                o.fd.sync()
            }
        }
        from.delete()
    }

    // ------------------------------------------------------------------ the picture

    /** The developed JPEG with everything the camera wrote about the old one, or null when it stays. */
    private fun develop(jpeg: ByteArray, look: Look): ByteArray? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        val w = o.outWidth
        val h = o.outHeight
        if (w <= 0 || h <= 0 || w.toLong() * h > MOST) return null
        // as it lies in the file: which way is up stays written beside it
        val small =
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = (maxOf(w, h) / 220).coerceAtLeast(1) })
                ?: return null
        val light = LightMap.of(small)
        small.recycle()
        val picture = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inMutable = true }) ?: return null
        try {
            if (!paint(picture, light, look)) return null
            val out = ByteArrayOutputStream(jpeg.size + jpeg.size / 4)
            if (!picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) return null
            return withNotes(jpeg, out.toByteArray())
        } finally {
            picture.recycle()
        }
    }

    /** Draws [b] through the look into itself, strip by strip. */
    private fun paint(b: Bitmap, light: LightMap, look: Look): Boolean {
        val gl = Gl()
        var painter: LookPainter? = null
        try {
            val most = IntArray(1)
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, most, 0)
            if (maxOf(b.width, b.height) > most[0]) return false
            val p = LookPainter(flat = true).also { painter = it }
            val t = IntArray(3)
            GLES20.glGenTextures(3, t, 0)
            for (i in 0..2) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[i])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                when (i) {
                    0 -> GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
                    1 -> {
                        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
                        GLES20.glTexImage2D(
                            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, light.wide, light.high, 0, GLES20.GL_LUMINANCE,
                            GLES20.GL_UNSIGNED_BYTE, light.bytes())
                    }
                    else ->
                        GLES20.glTexImage2D(
                            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, b.width, STRIP, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                }
            }
            val f = IntArray(1)
            GLES20.glGenFramebuffers(1, f, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f[0])
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[2], 0)
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return false
            val read = ByteBuffer.allocateDirect(b.width * STRIP * 4).order(ByteOrder.nativeOrder())
            val line = IntArray(b.width * STRIP)
            val m = FloatArray(16)
            var y = 0
            while (y < b.height) {
                val n = min(STRIP, b.height - y)
                // the strip's own lines of the picture, the first one first
                m.fill(0f)
                m[0] = 1f
                m[5] = n.toFloat() / b.height
                m[10] = 1f
                m[13] = y.toFloat() / b.height
                m[15] = 1f
                p.develop(t[0], t[1], light, m, b.width, n, b.height, look)
                read.position(0)
                GLES20.glReadPixels(0, 0, b.width, n, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, read)
                if (GLES20.glGetError() != GLES20.GL_NO_ERROR) return false
                read.asIntBuffer().get(line, 0, b.width * n)
                b.setPixels(line, 0, b.width, 0, y, b.width, n)
                y += n
            }
            return true
        } finally {
            painter?.release()
            gl.release()
        }
    }

    /** The new picture with the old one's notes (time, place, lens, which way is up): the APP1 parts of the file. */
    private fun withNotes(old: ByteArray, new: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(new.size + 70_000)
        out.write(new, 0, 2)
        var i = 2
        while (i + 4 <= old.size && old[i] == 0xFF.toByte()) {
            val kind = old[i + 1].toInt() and 0xFF
            val n = ((old[i + 2].toInt() and 0xFF) shl 8 or (old[i + 3].toInt() and 0xFF)) + 2
            if (kind == 0xDA || i + n > old.size) break
            if (kind == 0xE1) out.write(old, i, n)
            i += n
        }
        out.write(new, 2, new.size - 2)
        return out.toByteArray()
    }
}

/**
 * How bright each place of a picture is, a few pixels for a whole wall or sky, without mixing across its edges: so the
 * shade under a tree gets light and the sky behind it does not.
 *
 * @param lift how much light the shade gets; [calm] how much the brightest places give up
 */
internal class LightMap private constructor(val wide: Int, val high: Int, private val value: FloatArray, val lift: Float, val calm: Float) {
    fun bytes(): ByteBuffer {
        val b = ByteBuffer.allocateDirect(value.size)
        for (v in value) b.put((v * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
        b.position(0)
        return b
    }

    companion object {
        private const val REACH = 5

        fun of(b: Bitmap): LightMap {
            val w = b.width
            val h = b.height
            val px = IntArray(w * h)
            b.getPixels(px, 0, w, 0, 0, w, h)
            var v = FloatArray(px.size) { i ->
                val c = px[i]
                (0.2126f * (c shr 16 and 255) + 0.7152f * (c shr 8 and 255) + 0.0722f * (c and 255)) / 255f
            }
            repeat(2) { v = smooth(v, w, h) }
            var dark = 0
            var bright = 0
            var sum = 0f
            for (x in v) {
                sum += x
                if (x < 0.20f) dark++
                if (x > 0.80f) bright++
            }
            val n = v.size.toFloat()
            // a night stays a night: only a picture that has light somewhere gets it into its shade
            val day = ((sum / n - 0.10f) / 0.22f).coerceIn(0f, 1f)
            val lift = (0.18f + 0.55f * min(1f, dark / n * 2.5f)) * day
            val calm = 0.15f + 0.45f * min(1f, bright / n * 3f)
            return LightMap(w, h, v, lift, calm)
        }

        /** The mean of the neighbours that are about as bright. */
        private fun smooth(v: FloatArray, w: Int, h: Int): FloatArray {
            val near = FloatArray(256) { i -> exp(-(i / 255f) * (i / 255f) / (2f * 0.11f * 0.11f)) }
            val out = FloatArray(v.size)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val m = v[y * w + x]
                    var s = 0f
                    var g = 0f
                    for (yy in maxOf(0, y - REACH)..min(h - 1, y + REACH)) {
                        for (xx in maxOf(0, x - REACH)..min(w - 1, x + REACH)) {
                            val o = v[yy * w + xx]
                            val k = near[(abs(o - m) * 255f).toInt().coerceAtMost(255)]
                            s += o * k
                            g += k
                        }
                    }
                    out[y * w + x] = s / g
                }
            }
            return out
        }
    }
}
