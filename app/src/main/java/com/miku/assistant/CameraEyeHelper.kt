package com.miku.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import androidx.core.content.ContextCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object CameraEyeHelper {

    fun captureSingleFrameBase64(context: Context, useFront: Boolean = false): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val targetFacing = if (useFront) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val camId = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == targetFacing
        } ?: manager.cameraIdList.firstOrNull() ?: return null

        val thread = HandlerThread("MikuCam").apply { start() }
        val bgHandler = Handler(thread.looper)
        val latch = CountDownLatch(1)
        var resultB64: String? = null
        var reader: ImageReader? = null
        var camera: CameraDevice? = null

        try {
            reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    resultB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                } finally {
                    img.close()
                    latch.countDown()
                }
            }, bgHandler)

            manager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(dev: CameraDevice) {
                    camera = dev
                    try {
                        val surface = reader!!.surface
                        @Suppress("DEPRECATION")
                        dev.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: CameraCaptureSession) {
                                try {
                                    val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                        addTarget(surface)
                                        set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                    }
                                    session.capture(req.build(), null, bgHandler)
                                } catch (_: Exception) {
                                    latch.countDown()
                                }
                            }
                            override fun onConfigureFailed(session: CameraCaptureSession) {
                                latch.countDown()
                            }
                        }, bgHandler)
                    } catch (_: Exception) {
                        latch.countDown()
                    }
                }
                override fun onDisconnected(dev: CameraDevice) { dev.close(); latch.countDown() }
                override fun onError(dev: CameraDevice, error: Int) { dev.close(); latch.countDown() }
            }, bgHandler)

            latch.await(3500, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        } finally {
            try { camera?.close() } catch (_: Exception) {}
            try { reader?.close() } catch (_: Exception) {}
            thread.quitSafely()
        }
        return resultB64
    }
}
