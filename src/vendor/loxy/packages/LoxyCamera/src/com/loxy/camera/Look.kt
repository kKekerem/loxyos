/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.util.Size
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * How a video is developed (item 351.4). The camera delivers its picture as plain as it can (the sRGB curve, no drawn
 * edges, a little darker so that bright places keep their drawing); everything that makes it look finished happens here:
 * light, the soft end of the highlights, contrast, colour with skin left alone, and a little sharpness.
 *
 * @param contrast 0 to 1, an S around the middle
 * @param colour how much more colour the dull places get; negative takes some away
 * @param warmth share by which red rises and blue falls
 * @param sharp share of the fine detail that is added again
 */
enum class Look(val key: String, val contrast: Float, val colour: Float, val warmth: Float, val sharp: Float) {
    NATURAL("dogal", 0.10f, 0.08f, 0.012f, 0.28f),
    VIVID("canli", 0.22f, 0.24f, 0.010f, 0.32f),
    WARM("sicak", 0.12f, 0.10f, 0.055f, 0.26f),
    CINEMA("sinema", 0.30f, -0.10f, 0.025f, 0.12f),
    /** As the camera itself makes it. */
    OFF("kapali", 0f, 0f, 0f, 0f);

    /** Its name on the screen. */
    val title: Int
        get() =
            when (this) {
                NATURAL -> R.string.look_natural
                VIVID -> R.string.look_vivid
                WARM -> R.string.look_warm
                CINEMA -> R.string.look_cinema
                OFF -> R.string.look_off
            }

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: NATURAL
    }
}

/** An EGL context that draws into surfaces of a video encoder or of the screen. Everything on one thread. */
internal class Gl {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val none: EGLSurface

    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "no EGL" }
        val want =
            intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
            )
        val found = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, want, 0, found, 0, 1, n, 0) && n[0] > 0) { "no EGL config" }
        config = found[0]!!
        context =
            EGL14.eglCreateContext(
                display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no EGL context" }
        none = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        rest()
    }

    fun window(s: Surface): EGLSurface {
        val w = EGL14.eglCreateWindowSurface(display, config, s, intArrayOf(EGL14.EGL_NONE), 0)
        check(w != null && w != EGL14.EGL_NO_SURFACE) { "no EGL surface: " + EGL14.eglGetError() }
        return w
    }

    /** The context is there although nothing is drawn into: a texture can take its next picture. */
    fun rest() {
        EGL14.eglMakeCurrent(display, none, none, context)
    }

    fun into(w: EGLSurface) = EGL14.eglMakeCurrent(display, w, w, context)

    fun show(w: EGLSurface, nanos: Long): Boolean {
        EGLExt.eglPresentationTimeANDROID(display, w, nanos)
        return EGL14.eglSwapBuffers(display, w)
    }

    fun drop(w: EGLSurface) {
        rest()
        EGL14.eglDestroySurface(display, w)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, none)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
        EGL14.eglTerminate(display)
    }
}

/**
 * Draws a picture of the camera or of a video with a [Look]; live and afterwards are the same picture.
 *
 * @param flat a photo in an ordinary texture, with the map of its light beside it ([develop]); else the camera's ([draw])
 */
internal class LookPainter(flat: Boolean = false) {
    private val program: Int
    private val at: (String) -> Int
    private val corners =
        ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).position(0)
        }

    init {
        program = GLES20.glCreateProgram()
        val head = if (flat) "#define FLAT\n" else "#extension GL_OES_EGL_image_external : require\n"
        for ((kind, text) in listOf(GLES20.GL_VERTEX_SHADER to VERTEX, GLES20.GL_FRAGMENT_SHADER to head + FRAGMENT)) {
            val s = GLES20.glCreateShader(kind)
            GLES20.glShaderSource(s, text)
            GLES20.glCompileShader(s)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { GLES20.glGetShaderInfoLog(s) }
            GLES20.glAttachShader(program, s)
            GLES20.glDeleteShader(s)
        }
        GLES20.glLinkProgram(program)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { GLES20.glGetProgramInfoLog(program) }
        val known = HashMap<String, Int>()
        at = { n -> known.getOrPut(n) { GLES20.glGetUniformLocation(program, n) } }
    }

    fun texture(): Int {
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(OES, t[0])
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) {
            GLES20.glTexParameteri(OES, p, GLES20.GL_LINEAR)
        }
        for (p in intArrayOf(GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_TEXTURE_WRAP_T)) {
            GLES20.glTexParameteri(OES, p, GLES20.GL_CLAMP_TO_EDGE)
        }
        return t[0]
    }

    fun drop(texture: Int) = GLES20.glDeleteTextures(1, intArrayOf(texture), 0)

    /**
     * @param matrix where the picture lies in the texture
     * @param wide, high pixels of what is drawn into
     * @param sourceWide, sourceHigh pixels of the picture, for the step to its neighbours
     * @param stops how much darker than measured it was taken: that much light comes back here
     */
    fun draw(
        texture: Int, matrix: FloatArray, wide: Int, high: Int, sourceWide: Int, sourceHigh: Int, look: Look, stops: Float,
        fine: Float = 1f,
    ) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(OES, texture)
        paint(matrix, wide, high, sourceWide, sourceHigh, look, stops, fine)
    }

    /** A strip of a photo, [high] lines of its [whole], into the framebuffer that is bound. */
    fun develop(photo: Int, map: Int, light: LightMap, matrix: FloatArray, wide: Int, high: Int, whole: Int, look: Look) {
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, map)
        GLES20.glUniform1i(at("uMap"), 1)
        GLES20.glUniform2f(at("uTone"), light.lift, light.calm)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, photo)
        // the camera has drawn a photo's edges already: only a breath more
        paint(matrix, wide, high, wide, whole, look, 0f, PHOTO_FINE)
    }

    /** What [draw] shows in [shown], at most [SMALL] long, the upper line first. */
    fun small(texture: Int, matrix: FloatArray, shown: Size, source: Size, look: Look, stops: Float, fine: Float): Bitmap {
        val k = minOf(1f, SMALL / maxOf(shown.width, shown.height).toFloat())
        val w = maxOf(1, (shown.width * k).toInt())
        val h = maxOf(1, (shown.height * k).toInt())
        val t = IntArray(1)
        val f = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glGenFramebuffers(1, f, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, f[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[0], 0)
        // GL counts lines from below, a Bitmap from above
        val over = matrix.clone()
        for (i in 0..3) {
            over[12 + i] += over[4 + i]
            over[4 + i] = -over[4 + i]
        }
        draw(texture, over, w, h, source.width, source.height, look, stops, fine)
        val read = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, read)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glDeleteFramebuffers(1, f, 0)
        GLES20.glDeleteTextures(1, t, 0)
        read.position(0)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(read) }
    }

    private fun paint(
        matrix: FloatArray, wide: Int, high: Int, sourceWide: Int, sourceHigh: Int, look: Look, stops: Float, fine: Float,
    ) {
        GLES20.glViewport(0, 0, wide, high)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUniform1i(at("uPicture"), 0)
        GLES20.glUniformMatrix4fv(at("uMatrix"), 1, false, matrix, 0)
        GLES20.glUniform2f(at("uStep"), 1f / sourceWide, 1f / sourceHigh)
        GLES20.glUniform1f(at("uGain"), Math.pow(2.0, stops.toDouble()).toFloat())
        GLES20.glUniform4f(at("uLook"), look.contrast, look.colour, look.warmth, look.sharp * fine)
        GLES20.glUniform1f(at("uPlain"), if (look == Look.OFF) 1f else 0f)
        val p = GLES20.glGetAttribLocation(program, "aCorner")
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, corners)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(p)
    }

    fun release() = GLES20.glDeleteProgram(program)

    companion object {
        private const val OES = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        /** The share of a look's sharpness a photo gets. */
        const val PHOTO_FINE = 0.3f
        /** The long side of a picture that is only looked at. */
        private const val SMALL = 896

        private const val VERTEX =
            """
            attribute vec2 aCorner;
            uniform mat4 uMatrix;
            varying vec2 vAt;
            void main() {
                gl_Position = vec4(aCorner, 0.0, 1.0);
                vAt = (uMatrix * vec4(aCorner * 0.5 + 0.5, 0.0, 1.0)).xy;
            }
            """

        private const val FRAGMENT =
            """
            precision highp float;
            varying vec2 vAt;
            #ifdef FLAT
            uniform sampler2D uPicture;
            uniform sampler2D uMap;
            uniform vec2 uTone;
            #else
            uniform samplerExternalOES uPicture;
            #endif
            uniform vec2 uStep;
            uniform float uGain;
            uniform vec4 uLook;
            uniform float uPlain;
            const vec3 LIGHT = vec3(0.2126, 0.7152, 0.0722);
            const float KNEE = 0.55;

            // light as the sensor saw it, and back to what a screen shows
            vec3 open(vec3 c) {
                return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(vec3(0.04045), c));
            }
            vec3 close(vec3 c) {
                return mix(c * 12.92, 1.055 * pow(max(c, vec3(1e-5)), vec3(1.0 / 2.4)) - 0.055, step(vec3(0.0031308), c));
            }

            // straight up to the knee, from there a bend that ends in white without an edge
            vec3 bend(vec3 x) {
                float most = max(uGain, 1.001);
                vec3 t = clamp((x - KNEE) / (most - KNEE), 0.0, 1.0);
                vec3 s = KNEE + (1.0 - KNEE) * (1.0 - pow(1.0 - t, vec3((most - KNEE) / (1.0 - KNEE))));
                return mix(x, s, step(vec3(KNEE), x));
            }

            void main() {
                vec3 c = texture2D(uPicture, vAt).rgb;
                if (uPlain > 0.5) {
                    gl_FragColor = vec4(c, 1.0);
                    return;
                }
                // fine detail, less where it is only the noise of the dark
                vec3 round = 0.25 * (texture2D(uPicture, vAt + vec2(uStep.x, 0.0)).rgb + texture2D(uPicture, vAt - vec2(uStep.x, 0.0)).rgb
                    + texture2D(uPicture, vAt + vec2(0.0, uStep.y)).rgb + texture2D(uPicture, vAt - vec2(0.0, uStep.y)).rgb);
                float fine = clamp(dot(c - round, LIGHT), -0.06, 0.06) * uLook.w * smoothstep(0.04, 0.22, dot(c, LIGHT));

                vec3 l = open(c) * uGain * vec3(1.0 + uLook.z, 1.0, 1.0 - uLook.z);
                float peak = max(max(l.r, l.g), max(l.b, 1e-4));
                // together the hue stays, apart a lamp turns white: a little of both
                l = mix(l * (bend(vec3(peak)).r / peak), bend(l), 0.4);
                vec3 e = clamp(close(l), 0.0, 1.0);
                #ifdef FLAT
                // place by place: light into the shade, drawing back into the brightest; what shines inside the shade stays
                float m = texture2D(uMap, vAt).r;
                float d = 1.0 - m;
                vec3 up = e * (1.0 + uTone.x * d * d * d);
                float top = max(max(e.r, e.g), e.b);
                e = mix(up, e, smoothstep(0.55, 0.95, top));
                e *= 1.0 - uTone.y * m * m * d * (1.0 - smoothstep(0.85, 1.0, top)); // white stays white
                #endif
                e = mix(e, e * e * (3.0 - 2.0 * e), uLook.x) + fine;

                float y = dot(e, LIGHT);
                vec3 hue = e - y;
                float full = max(max(e.r, e.g), e.b) - min(min(e.r, e.g), e.b);
                vec2 tone = vec2(hue.b / 1.8556, hue.r / 1.5748);
                vec2 off = (tone - vec2(-0.085, 0.105)) / vec2(0.075, 0.07);
                float skin = exp(-dot(off, off));
                float more = uLook.y * (uLook.y > 0.0 ? 1.0 - smoothstep(0.1, 0.8, full) : 1.0);
                e = y + hue * (1.0 + more * (1.0 - 0.75 * skin));

                // half a step of grain so that a clear sky has no bands
                float grain = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
                e = clamp(e + grain / 255.0, 0.0, 1.0);
                #ifdef FLAT
                gl_FragColor = vec4(e.bgr, 1.0); // read back as the numbers a Bitmap takes
                #else
                gl_FragColor = vec4(e, 1.0);
                #endif
            }
            """
    }
}
