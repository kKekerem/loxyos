package com.loxy.camera

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.animation.AlphaAnimation
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.OutputStream
import java.util.Collections

class LoxyCameraActivity : AppCompatActivity() {

    private lateinit var vibrator: Vibrator
    private lateinit var textureView: TextureView
    private lateinit var shutterFlashOverlay: View
    private lateinit var btnGallery: ImageView
    private lateinit var btnShutter: View
    private lateinit var btnFlip: TextView
    private lateinit var btnFlash: TextView
    private lateinit var btnTimer: TextView
    private lateinit var btnRatio: TextView
    private lateinit var btnHdr: TextView

    private lateinit var cameraManager: CameraManager
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var isFrontFacing = false
    private var currentCameraId = "0"
    private var flashModeIndex = 0 // 0: Auto, 1: On, 2: Off
    private var timerModeIndex = 0 // 0: Off, 1: 3s, 2: 10s
    private var currentZoom = 1.0f

    private var latestMediaUri: Uri? = null

    companion object {
        private const val REQ_CAMERA_PERMS = 201
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_loxy_camera)

        vibrator = getSystemService(Vibrator::class.java)
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager

        textureView = findViewById(R.id.camera_texture_view)
        shutterFlashOverlay = findViewById(R.id.shutter_flash_overlay)
        btnGallery = findViewById(R.id.btn_gallery)
        btnShutter = findViewById(R.id.btn_shutter)
        btnFlip = findViewById(R.id.btn_flip)
        btnFlash = findViewById(R.id.btn_flash)
        btnTimer = findViewById(R.id.btn_timer)
        btnRatio = findViewById(R.id.btn_ratio)
        btnHdr = findViewById(R.id.btn_hdr)

        initControls()
        checkPermissions()
    }

    private fun initControls() {
        // Shutter Button
        btnShutter.setOnClickListener {
            hapticClick()
            performShutterFlash()
            takePicture()
        }

        // Gallery Thumbnail Click
        btnGallery.setOnClickListener {
            hapticClick()
            openGallery()
        }

        // Camera Flip (Rear / Front)
        btnFlip.setOnClickListener {
            hapticClick()
            flipCamera()
        }

        // Flash toggle
        btnFlash.setOnClickListener {
            hapticTick()
            flashModeIndex = (flashModeIndex + 1) % 3
            when (flashModeIndex) {
                0 -> btnFlash.text = getString(R.string.flash_auto)
                1 -> btnFlash.text = getString(R.string.flash_on)
                2 -> btnFlash.text = getString(R.string.flash_off)
            }
            applyFlashToPreview()
        }

        // Timer toggle
        btnTimer.setOnClickListener {
            hapticTick()
            timerModeIndex = (timerModeIndex + 1) % 3
            when (timerModeIndex) {
                0 -> btnTimer.text = getString(R.string.timer_off)
                1 -> btnTimer.text = getString(R.string.timer_3s)
                2 -> btnTimer.text = getString(R.string.timer_10s)
            }
        }

        // Zoom Controls
        val lens06 = findViewById<TextView>(R.id.lens_06)
        val lens10 = findViewById<TextView>(R.id.lens_10)
        val lens30 = findViewById<TextView>(R.id.lens_30)
        val lens50 = findViewById<TextView>(R.id.lens_50)
        val lenses = listOf(lens06, lens10, lens30, lens50)

        fun selectLens(tv: TextView, zoom: Float) {
            hapticTick()
            lenses.forEach {
                it.setTextColor(getColor(R.color.camera_text_secondary))
                it.setTypeface(null, Typeface.NORMAL)
            }
            tv.setTextColor(getColor(R.color.camera_accent))
            tv.setTypeface(null, Typeface.BOLD)
            currentZoom = zoom
            applyZoomToPreview()
        }

        lens06.setOnClickListener { selectLens(lens06, 0.6f) }
        lens10.setOnClickListener { selectLens(lens10, 1.0f) }
        lens30.setOnClickListener { selectLens(lens30, 3.0f) }
        lens50.setOnClickListener { selectLens(lens50, 5.0f) }

        // Mode Carousel
        val modes = listOf(
            findViewById<TextView>(R.id.mode_pro),
            findViewById<TextView>(R.id.mode_night),
            findViewById<TextView>(R.id.mode_photo),
            findViewById<TextView>(R.id.mode_video),
            findViewById<TextView>(R.id.mode_portrait),
            findViewById<TextView>(R.id.mode_50mp)
        )

        modes.forEach { modeView ->
            modeView.setOnClickListener {
                hapticTick()
                modes.forEach {
                    it.setTextColor(getColor(R.color.camera_text_secondary))
                    it.setTypeface(null, Typeface.NORMAL)
                }
                modeView.setTextColor(getColor(R.color.camera_accent))
                modeView.setTypeface(null, Typeface.BOLD)
            }
        }
    }

    private fun checkPermissions() {
        val permissions = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
            permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_CAMERA_PERMS)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA_PERMS) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (textureView.isAvailable) {
                    openCamera()
                }
                loadLatestMediaStoreThumbnail()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        if (textureView.isAvailable) {
            openCamera()
        } else {
            textureView.surfaceTextureListener = surfaceTextureListener
        }
        loadLatestMediaStoreThumbnail()
    }

    override fun onPause() {
        closeCamera()
        stopBackgroundThread()
        super.onPause()
    }

    private val surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            openCamera()
        }
        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
    }

    private fun openCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        try {
            findCameraId()
            val characteristics = cameraManager.getCameraCharacteristics(currentCameraId)
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG)
            val largestSize = jpegSizes?.maxByOrNull { it.width * it.height } ?: Size(1920, 1080)

            imageReader = ImageReader.newInstance(largestSize.width, largestSize.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener(onImageAvailableListener, backgroundHandler)
            }

            cameraManager.openCamera(currentCameraId, cameraStateCallback, backgroundHandler)
        } catch (e: Exception) {
            // Camera open exception
        }
    }

    private fun findCameraId() {
        val targetFacing = if (isFrontFacing) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }

        for (id in cameraManager.cameraIdList) {
            val chars = cameraManager.getCameraCharacteristics(id)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == targetFacing) {
                currentCameraId = id
                return
            }
        }
        // Fallback to first available
        if (cameraManager.cameraIdList.isNotEmpty()) {
            currentCameraId = cameraManager.cameraIdList[0]
        }
    }

    private val cameraStateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            cameraDevice = camera
            createCameraPreviewSession()
        }

        override fun onDisconnected(camera: CameraDevice) {
            camera.close()
            cameraDevice = null
        }

        override fun onError(camera: CameraDevice, error: Int) {
            camera.close()
            cameraDevice = null
        }
    }

    private fun createCameraPreviewSession() {
        try {
            val texture = textureView.surfaceTexture ?: return
            texture.setDefaultBufferSize(1920, 1080)
            val previewSurface = Surface(texture)

            previewRequestBuilder = cameraDevice?.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)?.apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }

            val surfaces = mutableListOf<Surface>(previewSurface)
            imageReader?.surface?.let { surfaces.add(it) }

            cameraDevice?.createCaptureSession(
                surfaces,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        applyFlashToPreview()
                        applyZoomToPreview()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Toast.makeText(this@LoxyCameraActivity, "Kamera başlatılamadı", Toast.LENGTH_SHORT).show()
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            // Error creating preview session
        }
    }

    private fun applyFlashToPreview() {
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return

        when (flashModeIndex) {
            0 -> builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)
            1 -> {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
            2 -> {
                builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                builder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
            }
        }

        try {
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            // Session error
        }
    }

    private fun applyZoomToPreview() {
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, currentZoom)
        } else {
            val chars = cameraManager.getCameraCharacteristics(currentCameraId)
            val activeRect = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (activeRect != null) {
                val cropWidth = (activeRect.width() / currentZoom).toInt()
                val cropHeight = (activeRect.height() / currentZoom).toInt()
                val cropX = (activeRect.width() - cropWidth) / 2
                val cropY = (activeRect.height() - cropHeight) / 2
                val cropRect = Rect(cropX, cropY, cropX + cropWidth, cropY + cropHeight)
                builder.set(CaptureRequest.SCALER_CROP_REGION, cropRect)
            }
        }

        try {
            session.setRepeatingRequest(builder.build(), null, backgroundHandler)
        } catch (e: Exception) {
            // Session error
        }
    }

    private fun takePicture() {
        val device = cameraDevice ?: return
        val reader = imageReader ?: return
        val session = captureSession ?: return

        try {
            val captureBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)

                when (flashModeIndex) {
                    0 -> set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH)
                    1 -> {
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_SINGLE)
                    }
                    2 -> {
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    set(CaptureRequest.CONTROL_ZOOM_RATIO, currentZoom)
                }
            }

            session.capture(
                captureBuilder.build(),
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                        super.onCaptureCompleted(session, request, result)
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Fotoğraf çekilemedi: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private val onImageAvailableListener = ImageReader.OnImageAvailableListener { reader ->
        val image = reader.acquireLatestImage() ?: return@OnImageAvailableListener
        val planes = image.planes
        val buffer = planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        image.close()

        saveImageToMediaStore(bytes)
    }

    private fun saveImageToMediaStore(bytes: ByteArray) {
        val fileName = "LOXY_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/Camera")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        var uri: Uri? = null
        try {
            uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { output: OutputStream ->
                    output.write(bytes)
                    output.flush()
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    contentResolver.update(uri, values, null, null)
                }

                latestMediaUri = uri

                // Generate thumbnail from byte array
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                val thumbBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)

                runOnUiThread {
                    if (thumbBitmap != null) {
                        btnGallery.setImageBitmap(thumbBitmap)
                    }
                    Toast.makeText(this, getString(R.string.photo_saved), Toast.LENGTH_SHORT).show()
                }
            }
        } catch (e: Exception) {
            runOnUiThread {
                Toast.makeText(this, "Kayıt hatası: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadLatestMediaStoreThumbnail() {
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED)
        try {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    latestMediaUri = uri

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        try {
                            val thumb = contentResolver.loadThumbnail(uri, Size(120, 120), null)
                            btnGallery.setImageBitmap(thumb)
                            return
                        } catch (e: Exception) {
                            // Fallback
                        }
                    }

                    // Fallback decoding
                    contentResolver.openInputStream(uri)?.use { stream ->
                        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
                        val bmp = BitmapFactory.decodeStream(stream, null, opts)
                        if (bmp != null) {
                            btnGallery.setImageBitmap(bmp)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // Permission or empty
        }
    }

    private fun openGallery() {
        if (latestMediaUri != null) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(latestMediaUri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(intent)
                return
            } catch (e: Exception) {
                // Fallback
            }
        }

        // General gallery intent fallback
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                type = "image/*"
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.no_photos_yet), Toast.LENGTH_SHORT).show()
        }
    }

    private fun flipCamera() {
        isFrontFacing = !isFrontFacing
        closeCamera()
        openCamera()
    }

    private fun performShutterFlash() {
        shutterFlashOverlay.visibility = View.VISIBLE
        val anim = AlphaAnimation(0.75f, 0f).apply {
            duration = 180
            fillAfter = false
        }
        shutterFlashOverlay.startAnimation(anim)
        shutterFlashOverlay.postDelayed({
            shutterFlashOverlay.visibility = View.GONE
        }, 180)
    }

    private fun closeCamera() {
        try {
            captureSession?.close()
            captureSession = null
            cameraDevice?.close()
            cameraDevice = null
            imageReader?.close()
            imageReader = null
        } catch (e: Exception) {
            // Ignore on close
        }
    }

    private fun startBackgroundThread() {
        backgroundThread = HandlerThread("LoxyCameraBackground").also { it.start() }
        backgroundHandler = Handler(backgroundThread?.looper ?: return)
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join()
            backgroundThread = null
            backgroundHandler = null
        } catch (e: InterruptedException) {
            // Ignore
        }
    }

    private fun hapticClick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        }
    }

    private fun hapticTick() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        }
    }
}
