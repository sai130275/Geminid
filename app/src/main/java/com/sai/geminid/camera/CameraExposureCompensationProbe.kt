package com.sai.geminid.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread

/** Probes auto-exposure compensation separately from manual shutter control. */
class CameraExposureCompensationProbe(context: Context) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    @SuppressLint("MissingPermission")
    fun run(cameraId: String, callback: (List<ExposureCompensationProbeResult>) -> Unit) {
        val c = manager.getCameraCharacteristics(cameraId)
        val range = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val available = c.availableCaptureRequestKeys.any { it.name == "android.control.aeExposureCompensation" }
        if (range == null || !available) {
            callback(listOf(ExposureCompensationProbeResult(0, null, "SKIPPED", detail = "AE compensation range or request key unavailable")))
            return
        }
        val steps = listOf(0, range.lower, range.upper).distinct()
        val results = steps.map { ExposureCompensationProbeResult(it, null, "PENDING") }.toMutableList()
        val thread = HandlerThread("GeminidEvProbe").apply { start() }
        val handler = Handler(thread.looper)
        val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, handler)
        }
        var device: CameraDevice? = null
        var session: CameraCaptureSession? = null
        var completed = false
        fun finish() {
            if (completed) return
            completed = true
            runCatching { session?.close() }; runCatching { device?.close() }; runCatching { reader.close() }
            thread.quitSafely()
            callback(results)
        }
        fun capture(index: Int) {
            if (index >= steps.size) { finish(); return }
            val step = steps[index]
            var frameCount = 0
            var settled = false
            try {
                val request = device!!.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, step)
                }.build()
                session!!.setRepeatingRequest(request, object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
                        frameCount++
                        if (settled) return
                        val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                        if (aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                            aeState == CaptureResult.CONTROL_AE_STATE_LOCKED || frameCount >= 45) {
                            runCatching { s.stopRepeating() }
                            settled = true
                            val stateName = when (aeState) {
                                CaptureResult.CONTROL_AE_STATE_CONVERGED -> "CONVERGED"
                                CaptureResult.CONTROL_AE_STATE_LOCKED -> "LOCKED"
                                CaptureResult.CONTROL_AE_STATE_SEARCHING -> "SEARCHING"
                                CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED -> "FLASH_REQUIRED"
                                CaptureResult.CONTROL_AE_STATE_INACTIVE -> "INACTIVE"
                                else -> "UNKNOWN"
                            }
                            results[index] = ExposureCompensationProbeResult(
                                step,
                                result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION),
                                "CAPTURED",
                                result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                                result.get(CaptureResult.SENSOR_SENSITIVITY),
                                stateName,
                                if (frameCount >= 45 && aeState != CaptureResult.CONTROL_AE_STATE_CONVERGED && aeState != CaptureResult.CONTROL_AE_STATE_LOCKED)
                                    "Recorded after 45 AE frames without a converged/locked state" else null
                            )
                            capture(index + 1)
                        }
                    }
                    override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) {
                        if (settled) return
                        settled = true
                        results[index] = results[index].copy(status = "FAILED", detail = "Camera2 capture failure reason ${failure.reason}")
                        runCatching { s.stopRepeating() }
                        capture(index + 1)
                    }
                }, handler)
            } catch (e: Exception) {
                results[index] = results[index].copy(status = "FAILED", detail = "${e.javaClass.simpleName}: ${e.message}")
                capture(index + 1)
            }
        }
        manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(opened: CameraDevice) {
                device = opened
                opened.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(configured: CameraCaptureSession) { session = configured; capture(0) }
                    override fun onConfigureFailed(s: CameraCaptureSession) { results.indices.forEach { results[it] = results[it].copy(status = "FAILED", detail = "Capture session configuration failed") }; finish() }
                }, handler)
            }
            override fun onDisconnected(disconnected: CameraDevice) { disconnected.close(); results.indices.forEach { results[it] = results[it].copy(status = "FAILED", detail = "Camera disconnected") }; finish() }
            override fun onError(failed: CameraDevice, error: Int) { failed.close(); results.indices.forEach { results[it] = results[it].copy(status = "FAILED", detail = "Camera open error $error") }; finish() }
        }, handler)
    }
}
