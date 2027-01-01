/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * What a video still needs after it was filmed (items 392, 351.4).
 *
 * @param lines 1080 or 2160: how large it becomes
 * @param rate pictures a second of the finished video
 * @param every 2: only every second picture is taken (60 out of 120)
 */
data class Develop(val lines: Int, val rate: Int, val look: Look, val every: Int)

/**
 * Develops fast videos after they were filmed: while 60 or 120 pictures a second come in nothing may stand between the
 * camera and the file, and no encoder of this phone keeps up with 4K at that rate. Here it takes the time it needs. The
 * video as it was filmed is only removed when the new one was read back and is as long as it, and the user wants that.
 */
class VideoLab : Service() {
    private val work = Executors.newSingleThreadExecutor { Thread(it, "loxy-lab") }
    private val notes by lazy { getSystemService(NotificationManager::class.java) }
    @Volatile private var stop = false
    private var waiting = 0

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == STOP) {
            stop = true
            return START_NOT_STICKY
        }
        notes.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.lab_channel), NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTE, note(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        val uri = intent?.data
        if (uri == null) {
            if (waiting == 0) stopSelf()
            return START_NOT_STICKY
        }
        stop = false
        waiting++
        val d = Develop(intent.getIntExtra("lines", 1080), intent.getIntExtra("rate", 30), Look.of(intent.getStringExtra("look")), intent.getIntExtra("every", 1))
        val keep = intent.getBooleanExtra("keep", true)
        work.execute {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "loxy:lab")
            awake.acquire(TimeUnit.HOURS.toMillis(2))
            try {
                if (!stop) run(uri, d, keep)
            } catch (e: Exception) {
                Log.w(TAG, "The video stays as it was filmed", e)
                if (!stop) notes.notify(FAILED, plain(getString(R.string.lab_failed), getString(R.string.lab_failed_text)))
            } finally {
                awake.release()
            }
            mainExecutor.execute { if (--waiting == 0) stopSelf() }
        }
        return START_REDELIVER_INTENT
    }

    override fun onTimeout(startId: Int, type: Int) {
        stop = true
        stopSelf()
    }

    override fun onDestroy() {
        stop = true
        work.shutdown()
        super.onDestroy()
    }

    private fun plain(title: String, text: String): Notification =
        Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_launcher_glyph).setContentTitle(title).setContentText(text)
            .setAutoCancel(true).build()

    private fun note(percent: Int): Notification {
        val end = PendingIntent.getService(this, 0, Intent(this, VideoLab::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_launcher_glyph)
            .setContentTitle(getString(R.string.lab_title)).setContentText(getString(R.string.lab_text, percent))
            .setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.lab_stop), end).build()).build()
    }

    private fun run(uri: Uri, d: Develop, keep: Boolean) {
        val name =
            contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) to it.getString(1) else null } ?: throw IOException("the video is gone")
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name.first.substringBeforeLast('.') + (if (d.lines > 1080) "_4K" else "_") + d.rate + ".mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, name.second)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val made = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("no place for the video")
        try {
            develop(uri, made, d)
            val before = length(uri)
            val after = length(made)
            if (after <= 0 || abs(after - before) > 250_000) throw IOException("the new video is $after long, not $before")
            contentResolver.update(made, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            contentResolver.delete(made, null, null)
            throw e
        }
        if (!keep) contentResolver.delete(uri, null, null)
    }

    /** How long the pictures of a video go on, in microseconds, read from its last one. */
    private fun length(uri: Uri): Long {
        val x = MediaExtractor()
        try {
            x.setDataSource(this, uri, null)
            x.selectTrack(track(x, "video/"))
            x.seekTo(Long.MAX_VALUE, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var last = -1L
            while (x.sampleTime >= 0) {
                last = maxOf(last, x.sampleTime)
                if (!x.advance()) break
            }
            return last
        } finally {
            x.release()
        }
    }

    private fun track(x: MediaExtractor, kind: String) =
        (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true } ?: -1

    private fun develop(from: Uri, to: Uri, d: Develop) {
        val pictures = MediaExtractor()
        val sounds = MediaExtractor()
        val frames = HandlerThread("loxy-lab-frames").apply { start() }
        val arrived = Semaphore(0)
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var gl: Gl? = null
        var screen: SurfaceTexture? = null
        var screenSurface: Surface? = null
        var inlet: Surface? = null
        val file = contentResolver.openFileDescriptor(to, "rw") ?: throw IOException("no file")
        try {
            pictures.setDataSource(this, from, null)
            sounds.setDataSource(this, from, null)
            val pt = track(pictures, "video/")
            if (pt < 0) throw IOException("no pictures")
            pictures.selectTrack(pt)
            val st = track(sounds, "audio/")
            if (st >= 0) sounds.selectTrack(st)
            val source = pictures.getTrackFormat(pt)
            val w = source.getInteger(MediaFormat.KEY_WIDTH)
            val h = source.getInteger(MediaFormat.KEY_HEIGHT)
            val long = source.getLong(MediaFormat.KEY_DURATION, 0L)
            val grow = if (d.lines > 1080) d.lines.toFloat() / minOf(w, h) else 1f
            val wide = Math.round(w * grow) / 2 * 2
            val high = Math.round(h * grow) / 2 * 2

            val format = MediaFormat.createVideoFormat(if (grow > 1f) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC, wide, high)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            // about a tenth of a bit for each point, more would only make the file larger
            format.setInteger(MediaFormat.KEY_BIT_RATE, (wide.toLong() * high * d.rate / (if (grow > 1f) 14 else 7)).coerceAtMost(100_000_000L).toInt())
            format.setInteger(MediaFormat.KEY_FRAME_RATE, d.rate)
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            format.setInteger(MediaFormat.KEY_PRIORITY, 1)
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            val enc =
                if (grow > 1f) MediaCodec.createByCodecName((CameraAbility.encoder() ?: throw IOException("no encoder for 4K")).name)
                else MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder = enc
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inlet = enc.createInputSurface()
            enc.start()

            val g = Gl()
            gl = g
            val window = g.window(inlet)
            val painter = LookPainter()
            val texture = painter.texture()
            val s = SurfaceTexture(texture)
            screen = s
            s.setOnFrameAvailableListener({ arrived.release() }, Handler(frames.looper))
            screenSurface = Surface(s)
            val dec = MediaCodec.createDecoderByType(source.getString(MediaFormat.KEY_MIME)!!)
            decoder = dec
            dec.configure(source, screenSurface, null, 0)
            dec.start()

            val mux = MediaMuxer(file.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            // the way the phone was held is a note in the file; the pictures themselves lie as the sensor does
            mux.setOrientationHint(source.getInteger(MediaFormat.KEY_ROTATION, 0))
            val soundOut = if (st >= 0) mux.addTrack(sounds.getTrackFormat(st)) else -1
            val sound = ByteBuffer.allocateDirect(256 * 1024)
            val info = MediaCodec.BufferInfo()
            val power = getSystemService(PowerManager::class.java)
            val matrix = FloatArray(16)
            var pictureOut = -1
            var allIn = false
            var done = false
            var seen = 0
            var drawn = 0
            var written = 0
            var percent = -1

            fun soundUntil(time: Long) {
                if (soundOut < 0) return
                while (sounds.sampleTime in 0..time) {
                    val n = sounds.readSampleData(sound, 0)
                    if (n < 0) return
                    val i = MediaCodec.BufferInfo()
                    i.set(0, n, sounds.sampleTime, if (sounds.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    mux.writeSampleData(soundOut, sound, i)
                    sounds.advance()
                }
            }

            fun drain(wait: Long) {
                while (true) {
                    val o = enc.dequeueOutputBuffer(info, wait)
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) return
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        pictureOut = mux.addTrack(enc.outputFormat)
                        mux.start()
                        continue
                    }
                    if (o < 0) continue
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        soundUntil(info.presentationTimeUs)
                        mux.writeSampleData(pictureOut, enc.getOutputBuffer(o)!!, info)
                        written++
                    }
                    enc.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        done = true
                        return
                    }
                }
            }

            val got = MediaCodec.BufferInfo()
            var ended = false
            while (!done) {
                if (stop) throw IOException("stopped")
                // a hot phone is not for this: the video waits until it has cooled down
                while (!stop && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) Thread.sleep(2000)
                if (!allIn) {
                    val i = dec.dequeueInputBuffer(0)
                    if (i >= 0) {
                        val n = pictures.readSampleData(dec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            allIn = true
                        } else {
                            dec.queueInputBuffer(i, 0, n, pictures.sampleTime, 0)
                            pictures.advance()
                        }
                    }
                }
                drain(if (ended) 10_000 else 0)
                if (ended) continue
                val o = dec.dequeueOutputBuffer(got, 5_000)
                if (o < 0) continue
                val take = got.size > 0 && seen++ % d.every == 0
                dec.releaseOutputBuffer(o, take)
                if (take) {
                    if (!arrived.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("a picture did not arrive")
                    g.rest()
                    s.updateTexImage()
                    s.getTransformMatrix(matrix)
                    g.into(window)
                    painter.draw(texture, matrix, wide, high, w, h, d.look, 0f)
                    if (!g.show(window, got.presentationTimeUs * 1000)) throw IOException("the encoder takes nothing")
                    drawn++
                    val p = if (long > 0) (got.presentationTimeUs * 100 / long).toInt().coerceIn(0, 99) else 0
                    if (p != percent) {
                        percent = p
                        notes.notify(NOTE, note(p))
                    }
                }
                if (got.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    enc.signalEndOfInputStream()
                    ended = true
                }
            }
            soundUntil(Long.MAX_VALUE)
            if (drawn == 0 || written != drawn) throw IOException("$written of $drawn pictures were written")
            mux.stop()
        } finally {
            quietly { decoder?.stop() }
            quietly { encoder?.stop() }
            decoder?.release()
            encoder?.release()
            quietly { muxer?.release() }
            screenSurface?.release()
            screen?.release()
            quietly { gl?.release() }
            inlet?.release()
            frames.quitSafely()
            pictures.release()
            sounds.release()
            file.close()
        }
    }

    private inline fun quietly(what: () -> Unit) {
        try {
            what()
        } catch (e: RuntimeException) {
            Log.d(TAG, "While closing", e)
        }
    }

    companion object {
        private const val TAG = "LoxyCamera"
        private const val CHANNEL = "isleme"
        private const val STOP = "com.loxy.camera.STOP"
        private const val NOTE = 1
        private const val FAILED = 2

        fun add(context: Context, video: Uri, d: Develop, keep: Boolean) {
            context.startForegroundService(
                Intent(context, VideoLab::class.java).setData(video).putExtra("lines", d.lines).putExtra("rate", d.rate)
                    .putExtra("look", d.look.key).putExtra("every", d.every).putExtra("keep", keep))
        }
    }
}
