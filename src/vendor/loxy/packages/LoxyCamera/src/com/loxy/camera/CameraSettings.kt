/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.camera

import android.app.Activity
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Bundle
import android.util.Log
import android.util.Range
import android.util.Size
import com.loxy.parca.ParcaBolum
import com.loxy.parca.ParcaSatir
import com.loxy.parca.ParcaSayfa
import com.loxy.parca.ParcaSegment

/** What the user chose for the camera (item 392). */
class CameraSettings(context: Context) {
    private val store = context.getSharedPreferences("kamera", Context.MODE_PRIVATE)

    /** Lines of a video: 1080 or 2160. */
    var lines: Int
        get() = store.getInt("satir", 1080)
        set(v) = store.edit().putInt("satir", v).apply()

    /** Pictures a second: 30, 60 or 120. */
    var rate: Int
        get() = store.getInt("kare", 30)
        set(v) = store.edit().putInt("kare", v).apply()

    var look: Look
        get() = Look.of(store.getString("gorunum", null))
        set(v) = store.edit().putString("gorunum", v.key).apply()

    /** The rate never falls in the dark; off: the camera may take longer for each picture. */
    var steady: Boolean
        get() = store.getBoolean("sabit", true)
        set(v) = store.edit().putBoolean("sabit", v).apply()

    var calm: Boolean
        get() = store.getBoolean("sarsinti", true)
        set(v) = store.edit().putBoolean("sarsinti", v).apply()

    var grid: Boolean
        get() = store.getBoolean("izgara", false)
        set(v) = store.edit().putBoolean("izgara", v).apply()

    /** What was taken last: the camera opens with it (item 403.97). */
    var video: Boolean
        get() = store.getBoolean("son_video", false)
        set(v) = store.edit().putBoolean("son_video", v).apply()

    /** Bytes a second of video took the last time, by what is filmed; 0 before the first one (item 403.96). */
    fun pace(format: String): Long = store.getLong("hiz_$format", 0L)

    fun setPace(format: String, bytes: Long) = store.edit().putLong("hiz_$format", bytes).apply()

    /** The video as it was filmed stays beside the developed one. */
    var keep: Boolean
        get() = store.getBoolean("ilk_hali", true)
        set(v) = store.edit().putBoolean("ilk_hali", v).apply()
}

/** What the main camera and the encoder of this phone can really do. */
class CameraAbility private constructor(val rates: List<Int>, val uhd: Boolean) {
    /** Asked only when it matters: the list of encoders takes longer than opening the camera may. */
    val uhdLater by lazy { encoder() != null }

    /** Filmed at [rate] and enlarged afterwards; at 30 the camera films 4K itself when it can. */
    fun later(lines: Int, rate: Int) = rate > 30 || lines > 1080 && !uhd

    companion object {
        private val HD = Size(1920, 1080)
        private val UHD = Size(3840, 2160)
        @Volatile private var known: CameraAbility? = null

        fun of(context: Context): CameraAbility = known ?: read(context).also { known = it }

        private fun read(context: Context): CameraAbility {
            val rates = sortedSetOf(30)
            var uhd = false
            try {
                val m = context.getSystemService(CameraManager::class.java)
                val back =
                    m.cameraIdList.firstOrNull {
                        m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                    }
                val map = back?.let { m.getCameraCharacteristics(it).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) }
                if (map != null) {
                    uhd = map.getOutputSizes(MediaRecorder::class.java).orEmpty().contains(UHD)
                    if (map.highSpeedVideoSizes.orEmpty().contains(HD)) {
                        val fast = map.getHighSpeedVideoFpsRangesFor(HD).filter { it.lower == it.upper }.map { it.upper }
                        for (r in intArrayOf(60, 120)) {
                            // every second picture of 120 is 60
                            if (r in fast || r == 60 && 120 in fast) rates.add(r)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("LoxyCamera", "The camera does not say what it can do", e)
            }
            return CameraAbility(rates.toList(), uhd)
        }

        /** The phone's own encoder that takes 4K, whatever time it needs for it. */
        fun encoder(): MediaCodecInfo? =
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { c ->
                c.isEncoder && c.isHardwareAccelerated && MediaFormat.MIMETYPE_VIDEO_HEVC in c.supportedTypes &&
                    c.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities?.isSizeSupported(UHD.width, UHD.height) == true
            }

        fun only(rate: Int) = Range(rate, rate)
    }
}

/** Kamera > Ayarlar. */
class CameraSettingsActivity : Activity() {
    private lateinit var settings: CameraSettings
    private lateinit var able: CameraAbility
    private lateinit var page: ParcaSayfa
    private lateinit var video: ParcaBolum

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        settings = CameraSettings(this)
        able = CameraAbility.of(this)
        page = ParcaSayfa(this, getString(R.string.settings))
        video = page.bolum(getString(R.string.mode_video))
        if (able.uhd || able.uhdLater) {
            choice(video, R.string.set_size, listOf("1080p", "4K"), if (settings.lines > 1080) 1 else 0) {
                settings.lines = if (it == 1) 2160 else 1080
                explain()
            }
        }
        if (able.rates.size > 1) {
            choice(video, R.string.set_rate, able.rates.map { "$it" }, able.rates.indexOf(settings.rate).coerceAtLeast(0)) {
                settings.rate = able.rates[it]
                explain()
            }
        }
        val looks = Look.entries
        val names = intArrayOf(R.string.look_natural, R.string.look_vivid, R.string.look_warm, R.string.look_cinema, R.string.look_off)
        val look = page.bolum(getString(R.string.set_look))
        for (i in looks.indices) look.satir(getString(names[i]))
        look.tekSecim(looks.indexOf(settings.look)) { _, i -> settings.look = looks[i] }
        look.dipnot(getString(R.string.set_look_note))

        val more = page.bolum(getString(R.string.set_motion))
        switch(more, R.string.set_steady, R.string.set_steady_note, settings.steady) { settings.steady = it }
        switch(more, R.string.set_calm, R.string.set_calm_note, settings.calm) { settings.calm = it }

        val rest = page.bolum(null)
        switch(rest, R.string.set_grid, R.string.set_grid_note, settings.grid) { settings.grid = it }
        if (able.rates.size > 1 || able.uhdLater) {
            switch(rest, R.string.set_keep, R.string.set_keep_note, settings.keep) { settings.keep = it }
        }
        explain()
        page.goster()
    }

    /** What the chosen size and rate mean on this phone, said before the first video and not after it. */
    private fun explain() {
        val rate = settings.rate.takeIf { it in able.rates } ?: 30
        video.dipnot(
            when {
                rate == 30 && !able.later(settings.lines, rate) -> null
                settings.lines > 1080 -> getString(R.string.set_later_uhd, rate)
                else -> getString(R.string.set_later, rate)
            }
        )
    }

    private fun choice(b: ParcaBolum, name: Int, words: List<String>, chosen: Int, then: (Int) -> Unit) {
        val s = ParcaSegment(this)
        s.setKoyu(page.koyu)
        s.setOgeler(*words.toTypedArray())
        s.setSecili(chosen)
        s.setDinleyici { _, i, user -> if (user) then(i) }
        b.satir(getString(name)).ozel(s)
    }

    private fun switch(b: ParcaBolum, name: Int, note: Int, on: Boolean, then: (Boolean) -> Unit) {
        val r = b.satir(getString(name)).alt(getString(note)).aksesuar(ParcaSatir.Aksesuar.ANAHTAR)
        r.anahtar().setChecked(on, false)
        r.anahtar().setDinleyici { _, x -> then(x) }
    }
}
