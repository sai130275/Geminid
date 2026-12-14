package com.sai.geminid.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread

/** Sends independent still capture requests. No frame stacking or synthetic long exposure is used. */
class CameraExposureProbe(context: Context) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val targetsNs = listOf(100_000_000L, 500_000_000L, 1_000_000_000L, 2_000_000_000L, 5_000_000_000L, 10_000_000_000L)

    @SuppressLint("MissingPermission")
    fun run(cameraId: String, callback: (List<ExposureProbeResult>) -> Unit) {
        val characteristics = manager.getCameraCharacteristics(cameraId)
        val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
        val requestKeys = characteristics.availableCaptureRequestKeys.map { it.name }.toSet()
        val range = characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val isoRange = characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val canManual = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capabilities &&
            "android.sensor.exposureTime" in requestKeys && "android.sensor.sensitivity" in requestKeys
        val results = targetsNs.map { target ->
            when {
                !canManual -> ExposureProbeResult(target, "SKIPPED", detail = "MANUAL_SENSOR or exposure/sensitivity request keys unavailable")
                range == null || isoRange == null -> ExposureProbeResult(target, "SKIPPED", detail = "Sensor exposure or ISO range unavailable")
                target !in range -> ExposureProbeResult(target, "SKIPPED", detail = "Outside advertised SENSOR_INFO_EXPOSURE_TIME_RANGE ${range.lower}..${range.upper} ns")
                else -> ExposureProbeResult(target, "PENDING")
            }
        }.toMutableList()
        val runnable = results.indices.filter { results[it].status == "PENDING" }
        if (runnable.isEmpty()) { callback(results); return }

        val thread = HandlerThread("GeminidExposureProbe").apply { start() }
        val handler = Handler(thread.looper)
        val imageReader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ reader -> reader.acquireLatestImage()?.close() }, handler)
        }
        var device: CameraDevice? = null
        var session: CameraCaptureSession? = null
        var finished = false
        fun finish() {
            if (finished) return
            finished = true
            runCatching { session?.close() }
            runCatching { device?.close() }
            runCatching { imageReader.close() }
            thread.quitSafely()
            callback(results)
        }
        fun submitNext(position: Int) {
            if (position >= runnable.size) { finish(); return }
            val index = runnable[position]
            val target = targetsNs[index]
            val camera = device ?: run { results[index] = results[index].copy(status = "FAILED", detail = "Camera closed"); finish(); return }
            val activeSession = session ?: run { results[index] = results[index].copy(status = "FAILED", detail = "Capture session unavailable"); finish(); return }
            try {
                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(imageReader.surface)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_OFF)
                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    set(CaptureRequest.SENSOR_EXPOSURE_TIME, target)
                    set(CaptureRequest.SENSOR_SENSITIVITY, isoRange!!.lower.coerceAtLeast(100).coerceAtMost(isoRange.upper))
                    if ("android.sensor.frameDuration" in requestKeys) set(CaptureRequest.SENSOR_FRAME_DURATION, target)
                    if ("android.lens.opticalStabilizationMode" in requestKeys) set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadataCompat.OIS_OFF)
                }.build()
                activeSession.capture(request, object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: TotalCaptureResult) {
                        val actualExposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                        val actualIso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                        results[index] = if (actualExposure != null && actualIso != null) {
                            ExposureProbeResult(target, "CAPTURED", actualExposure, actualIso)
                        } else ExposureProbeResult(target, "RESULT_MISSING", actualExposure, actualIso, "Capture completed without one or both sensor result values")
                        submitNext(position + 1)
                    }
                    override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: CaptureFailure) {
                        results[index] = ExposureProbeResult(target, "FAILED", detail = "Camera2 capture failure reason ${failure.reason}")
                        submitNext(position + 1)
                    }
                }, handler)
            } catch (e: Exception) {
                results[index] = ExposureProbeResult(target, "FAILED", detail = "${e.javaClass.simpleName}: ${e.message}")
                submitNext(position + 1)
            }
        }

        manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
            override fun onOpened(opened: CameraDevice) {
                device = opened
                opened.createCaptureSession(listOf(imageReader.surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(configured: CameraCaptureSession) { session = configured; submitNext(0) }
                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        runnable.forEach { i -> results[i] = results[i].copy(status = "FAILED", detail = "Could not configure single-frame capture session") }
                        finish()
                    }
                }, handler)
            }
            override fun onDisconnected(disconnected: CameraDevice) {
                disconnected.close()
                runnable.forEach { i -> if (results[i].status == "PENDING") results[i] = results[i].copy(status = "FAILED", detail = "Camera disconnected") }
                finish()
            }
            override fun onError(failed: CameraDevice, error: Int) {
                failed.close()
                runnable.forEach { i -> if (results[i].status == "PENDING") results[i] = results[i].copy(status = "FAILED", detail = "Camera open error $error") }
                finish()
            }
        }, handler)
    }

    private object CameraMetadataCompat { const val OIS_OFF = 0 }
}
