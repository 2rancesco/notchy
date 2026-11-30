package com.notchy.app

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.media.MediaActionSound
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import com.notchy.app.island.IslandContent
import com.notchy.app.island.IslandStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * Quick shot: takes one photo with the main (rear) camera and saves it in Pictures/Notchy.
 *
 * The camera only works for an app that is in the foreground, so the island starts this
 * invisible (translucent) screen right when the countdown ends. It warms the camera up for a
 * moment (so exposure and focus settle), shoots, saves and closes itself.
 */
class QuickShotActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewTexture: SurfaceTexture? = null
    private var previewSurface: Surface? = null
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            return
        }
        proceed()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_CAMERA) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            proceed()
        } else {
            report(R.string.quickshot_denied)
            finish()
        }
    }

    private fun proceed() {
        if (intent.getBooleanExtra(EXTRA_PERMISSION_ONLY, false)) {
            // Just asked for the permission: the user taps Quick shot again to take the photo.
            report(R.string.quickshot_allowed)
            finish()
            return
        }
        capture()
    }

    // --- Capture -----------------------------------------------------------------------------

    private fun capture() {
        val manager = getSystemService(CameraManager::class.java)
        val id = mainCameraId(manager)
        if (id == null) {
            fail()
            return
        }
        val characteristics = manager.getCameraCharacteristics(id)
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        if (map == null) {
            fail()
            return
        }
        // Largest JPEG up to about 16 MP: sharp, but quick to save.
        val jpegSizes = map.getOutputSizes(ImageFormat.JPEG).orEmpty()
        val maxPixels = Tweaks.f("qs_max_mp").toLong() * 1_000_000L
        val jpegSize = jpegSizes.filter { it.area() <= maxPixels }.maxByOrNull { it.area() }
            ?: jpegSizes.minByOrNull { it.area() }
        // A small, always-supported preview size (never shown): only there to let the camera settle.
        val previewSize = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
            .minByOrNull { abs(it.area() - 640L * 480L) }
        if (jpegSize == null || previewSize == null) {
            fail()
            return
        }

        val imageReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 1)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val bytes = try {
                val buffer = image.planes[0].buffer
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            } finally {
                image.close()
            }
            if (save(bytes)) {
                if (Tweaks.b("qs_sound")) MediaActionSound().play(MediaActionSound.SHUTTER_CLICK)
                report(R.string.quickshot_saved)
                finishAndRelease()
            } else {
                fail()
            }
        }, handler)

        val texture = SurfaceTexture(0).apply { setDefaultBufferSize(previewSize.width, previewSize.height) }
        previewTexture = texture
        val surface = Surface(texture)
        previewSurface = surface

        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    startSession(device, characteristics, surface, imageReader)
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    fail()
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    fail()
                }
            }, handler)
        } catch (_: Exception) {
            fail()
        }
    }

    /** The rear camera with the biggest sensor output: on phones with several, that is the main one. */
    private fun mainCameraId(manager: CameraManager): String? =
        manager.cameraIdList
            .filter { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == wantedFacing() }
            .maxByOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?.getOutputSizes(ImageFormat.JPEG)?.maxOfOrNull { it.area() } ?: 0L
            }

    private fun wantedFacing() =
        if (Tweaks.b("qs_front")) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK

    @Suppress("DEPRECATION")
    private fun startSession(device: CameraDevice, characteristics: CameraCharacteristics, preview: Surface, jpeg: ImageReader) {
        try {
            device.createCaptureSession(listOf(preview, jpeg.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    session = configured
                    try {
                        val previewRequest = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(preview)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        }.build()
                        configured.setRepeatingRequest(previewRequest, null, handler)
                        handler.postDelayed({ shoot(device, configured, characteristics, jpeg) }, Tweaks.f("qs_warmup").toLong())
                    } catch (_: Exception) {
                        fail()
                    }
                }

                override fun onConfigureFailed(configured: CameraCaptureSession) = fail()
            }, handler)
        } catch (_: Exception) {
            fail()
        }
    }

    private fun shoot(device: CameraDevice, configured: CameraCaptureSession, characteristics: CameraCharacteristics, jpeg: ImageReader) {
        if (finished) return
        try {
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(jpeg.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.JPEG_QUALITY, Tweaks.f("qs_quality").toInt().coerceIn(1, 100).toByte())
                set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation(characteristics))
            }.build()
            configured.capture(request, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) = fail()
                override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) = Unit
            }, handler)
        } catch (_: Exception) {
            fail()
        }
    }

    /** Rotation that makes the photo upright for how the phone is held right now. */
    private fun jpegOrientation(characteristics: CameraCharacteristics): Int {
        val sensor = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val device = when (display?.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val front = characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        return if (front) (sensor + device) % 360 else (sensor - device + 360) % 360
    }

    // --- Saving ------------------------------------------------------------------------------

    /** Writes the JPEG to Pictures/Notchy. Needs no storage permission on Android 10+. */
    private fun save(bytes: ByteArray): Boolean = runCatching {
        val name = "Notchy_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folderName())
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        contentResolver.update(uri, values, null, null)
    }.isSuccess

    /** The Pictures sub-folder from Customize; only letters, digits, spaces, _ and -. */
    private fun folderName(): String =
        Tweaks.s("qs_folder").replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Notchy" }

    // --- Wrap-up -----------------------------------------------------------------------------

    private fun report(message: Int) {
        IslandStore.showStatus(IslandContent.Status(IslandContent.Status.Kind.CAMERA, getString(message)))
    }

    private fun fail() {
        if (finished) return
        report(R.string.quickshot_failed)
        finishAndRelease()
    }

    private fun finishAndRelease() {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        runCatching { session?.close() }
        runCatching { camera?.close() }
        runCatching { reader?.close() }
        runCatching { previewSurface?.release() }
        runCatching { previewTexture?.release() }
        session = null
        camera = null
        reader = null
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        if (!finished) {
            finished = true
            handler.removeCallbacksAndMessages(null)
            runCatching { session?.close() }
            runCatching { camera?.close() }
            runCatching { reader?.close() }
        }
        super.onDestroy()
    }

    private fun Size.area(): Long = width.toLong() * height.toLong()

    companion object {
        const val EXTRA_PERMISSION_ONLY = "permission_only"
        private const val REQUEST_CAMERA = 1
        private const val MAX_PIXELS = 16_000_000L

        /** How long the camera runs before the shot, so exposure and focus can settle. */
        private const val WARM_UP_MS = 900L
    }
}
